package dev.devyman.rooms;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.util.BoundingBox;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class RoomManager {
    private static final Component TOO_MANY =
            Component.text("too many people", NamedTextColor.RED, TextDecoration.BOLD);

    private final RoomsPlugin plugin;
    private final File file;
    private final Map<String, Room> rooms = new LinkedHashMap<>();
    /** Rooms touching each chunk, so lookups don't scan every room. */
    private final Map<String, Map<Long, List<Room>>> byChunk = new HashMap<>();
    private final Map<UUID, Room> fights = new HashMap<>();
    /** Last seen position of each player riding something. */
    private final Map<UUID, Location> riders = new HashMap<>();
    /** Where each player last stood outside every room. */
    private final Map<UUID, Location> lastOutside = new HashMap<>();
    /** Players this plugin is teleporting right now. */
    private final java.util.Set<UUID> moving = new java.util.HashSet<>();

    public RoomManager(RoomsPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "rooms.yml");
    }

    public Collection<Room> all() {
        return rooms.values();
    }

    public Room get(String name) {
        return rooms.get(name.toLowerCase(java.util.Locale.ROOT));
    }

    public Room at(Location location) {
        World world = location.getWorld();
        return world == null ? null
                : find(world.getName(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    private Room find(String world, int x, int y, int z) {
        Map<Long, List<Room>> chunks = byChunk.get(world);
        if (chunks == null) {
            return null;
        }
        List<Room> nearby = chunks.get(chunkKey(x >> 4, z >> 4));
        if (nearby != null) {
            for (Room room : nearby) {
                if (room.contains(x, y, z)) {
                    return room;
                }
            }
        }
        return null;
    }

    private static long chunkKey(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }

    private void reindex() {
        byChunk.clear();
        for (Room room : rooms.values()) {
            Map<Long, List<Room>> chunks = byChunk.computeIfAbsent(room.world, w -> new HashMap<>());
            for (int x = room.minX >> 4; x <= room.maxX >> 4; x++) {
                for (int z = room.minZ >> 4; z <= room.maxZ >> 4; z++) {
                    chunks.computeIfAbsent(chunkKey(x, z), k -> new ArrayList<>()).add(room);
                }
            }
        }
    }

    /** Avoids creating a Location for every block event. */
    public Room at(Block block) {
        return find(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
    }

    public Room fightOf(UUID id) {
        return fights.get(id);
    }

    public boolean isMoving(UUID id) {
        return moving.contains(id);
    }

    public void add(Room room) {
        rooms.put(room.name, room);
        reindex();
        save();
    }

    public void remove(Room room) {
        stop(room);
        rooms.remove(room.name);
        reindex();
        save();
    }

    public void load() {
        rooms.clear();
        byChunk.clear();
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection section = yaml.getConfigurationSection("rooms");
        if (section == null) {
            return;
        }
        for (String name : section.getKeys(false)) {
            ConfigurationSection r = section.getConfigurationSection(name);
            if (r == null) {
                continue;
            }
            Preset preset = Preset.byId(r.getString("preset", ""));
            List<Integer> min = r.getIntegerList("min");
            List<Integer> max = r.getIntegerList("max");
            if (preset == null || min.size() != 3 || max.size() != 3) {
                plugin.getLogger().warning("Skipping broken room: " + name);
                continue;
            }
            rooms.put(name, new Room(name, r.getString("world", "world"), preset,
                    min.get(0), min.get(1), min.get(2), max.get(0), max.get(1), max.get(2)));
        }
        reindex();
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Room room : rooms.values()) {
            String path = "rooms." + room.name + ".";
            yaml.set(path + "world", room.world);
            yaml.set(path + "preset", room.preset.id);
            yaml.set(path + "min", List.of(room.minX, room.minY, room.minZ));
            yaml.set(path + "max", List.of(room.maxX, room.maxY, room.maxZ));
        }
        try {
            yaml.save(file);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save rooms.yml: " + e.getMessage());
        }
    }

    // ---- entering and leaving ----

    /** Called whenever a player's position changes. */
    public void track(Player player, Location to) {
        UUID id = player.getUniqueId();
        Room here = at(to);
        if (here == null) {
            lastOutside.put(id, to.clone());
        }
        boolean playing = canPlay(player);
        for (Room room : rooms.values()) {
            if (room.isLocked()) {
                continue;
            }
            if (!room.contains(to)) {
                room.mustExit.remove(id);
            }
            // 2v2 teams are picked by concrete colour, which tick() checks.
            if (room.preset.teamSize > 1) {
                continue;
            }
            if (playing && room.isFullyInside(to) && !room.mustExit.contains(id)) {
                if (room.waiting.add(id)) {
                    announceWaiting(room);
                }
                if (room.waiting.size() >= room.preset.players()) {
                    room.waiting.removeIf(other -> !other.equals(id) && !stillWaiting(room, other));
                }
                if (room.waiting.size() >= room.preset.players()) {
                    List<UUID> players = new ArrayList<>(room.waiting);
                    start(room, players.subList(0, 1), players.subList(1, 2));
                }
            } else {
                room.waiting.remove(id);
            }
        }
    }

    private static boolean canPlay(Player player) {
        return !player.isDead()
                && (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE);
    }

    private static boolean stillWaiting(Room room, UUID id) {
        Player player = Bukkit.getPlayer(id);
        return player != null && canPlay(player) && room.isFullyInside(player.getLocation());
    }

    /** Move a player to the last place they stood outside a room. */
    public void sendOutside(Player player) {
        Location target = lastOutside.get(player.getUniqueId());
        if (target == null || at(target) != null) {
            target = player.getWorld().getSpawnLocation();
        }
        teleport(player, target);
    }

    private void teleport(Player player, Location target) {
        moving.add(player.getUniqueId());
        try {
            player.leaveVehicle();
            player.teleport(target);
        } finally {
            moving.remove(player.getUniqueId());
        }
    }

    public void forget(UUID id) {
        lastOutside.remove(id);
        riders.remove(id);
        for (Room room : rooms.values()) {
            room.waiting.remove(id);
            room.mustExit.remove(id);
        }
    }

    private void announceWaiting(Room room) {
        Component text = Component.text(room.name + " (" + room.preset.id + "): "
                + room.waiting.size() + "/" + room.preset.players(), NamedTextColor.YELLOW);
        for (UUID id : room.waiting) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                player.sendActionBar(text);
            }
        }
    }

    // ---- every tick ----

    private static final class Pads {
        final List<Player> inside = new ArrayList<>();
        final List<UUID> red = new ArrayList<>(), blue = new ArrayList<>();
    }

    /** Checks riders, and starts a 2v2 once exactly two stand on red and two on blue. */
    public void tick() {
        if (rooms.isEmpty()) {
            return;
        }
        Map<Room, Pads> open = new LinkedHashMap<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.isInsideVehicle()) {
                checkRider(player);
            } else if (!riders.isEmpty()) {
                riders.remove(player.getUniqueId());
            }
            Location at = player.getLocation();
            Room room = at(at);
            if (room == null || room.isLocked() || room.preset.teamSize != 2 || !canPlay(player)
                    || !room.isFullyInside(at) || room.mustExit.contains(player.getUniqueId())) {
                continue;
            }
            Pads pads = open.computeIfAbsent(room, r -> new Pads());
            pads.inside.add(player);
            Material pad = padUnder(player);
            if (pad == Material.RED_CONCRETE) {
                pads.red.add(player.getUniqueId());
            } else if (pad == Material.BLUE_CONCRETE) {
                pads.blue.add(player.getUniqueId());
            }
        }
        open.forEach((room, pads) -> {
            if (pads.inside.size() > 4 || pads.red.size() > 2 || pads.blue.size() > 2) {
                pads.inside.forEach(player -> player.sendActionBar(TOO_MANY));
            } else if (pads.red.size() == 2 && pads.blue.size() == 2) {
                start(room, pads.red, pads.blue);
            }
        });
    }

    /** Riders do not reliably fire PlayerMoveEvent, so boats and horses are checked here. */
    private void checkRider(Player player) {
        UUID id = player.getUniqueId();
        Location now = player.getLocation();
        Location before = riders.getOrDefault(id, now);
        if (crosses(player, before, now)) {
            teleport(player, before);
            riders.remove(id);
        } else {
            riders.put(id, now);
            track(player, now);
        }
    }

    /** Whether going from one spot to another would break a locked room. */
    public boolean crosses(Player player, Location from, Location to) {
        Room own = fightOf(player.getUniqueId());
        if (player.getGameMode() == GameMode.SPECTATOR) {
            return own != null;
        }
        if (own != null) {
            return !own.contains(to);
        }
        Room target = at(to);
        // Someone already inside (should not happen) is always allowed to walk out.
        return target != null && target.isLocked() && !target.contains(from);
    }

    /** The block a player is standing on, or just above mid-jump. */
    private static Material padUnder(Player player) {
        Block block = player.getLocation().subtract(0, 0.05, 0).getBlock();
        if (block.isPassable()) {
            block = block.getRelative(BlockFace.DOWN);
        }
        return block.getType();
    }

    // ---- match flow ----

    private void start(Room room, List<UUID> first, List<UUID> second) {
        room.teamA.addAll(first);
        room.teamB.addAll(second);
        room.teamA.forEach(id -> fights.put(id, room));
        room.teamB.forEach(id -> fights.put(id, room));
        room.waiting.clear();
        room.state = Room.State.COUNTDOWN;

        // Anyone else touching the room (such as in the doorway) is moved out.
        World world = Bukkit.getWorld(room.world);
        for (Player player : world.getPlayers()) {
            if (room.contains(player.getLocation()) && !room.isFighter(player.getUniqueId())
                    && player.getGameMode() != GameMode.SPECTATOR) {
                sendOutside(player);
            }
        }
        seal(room, world);
        for (Player player : fighters(room)) {
            player.setFlying(false);
            player.setGliding(false);
        }
        countdown(room, Math.max(0, plugin.getConfig().getInt("countdown-seconds", 3)));
    }

    private void countdown(Room room, int seconds) {
        if (seconds == 0) {
            room.state = Room.State.FIGHTING;
            title(room, Component.text("Fight!", NamedTextColor.RED));
            return;
        }
        title(room, Component.text(seconds, NamedTextColor.YELLOW));
        room.countdown = Bukkit.getScheduler().runTaskLater(plugin, () -> countdown(room, seconds - 1), 20L);
    }

    /** A fighter died or disconnected. */
    public void eliminate(Room room, UUID id) {
        boolean wasA = room.teamA.remove(id);
        if (!wasA && !room.teamB.remove(id)) {
            return;
        }
        fights.remove(id);
        if (room.teamA.isEmpty() || room.teamB.isEmpty()) {
            List<UUID> winners = new ArrayList<>(room.teamA.isEmpty() ? room.teamB : room.teamA);
            for (Player player : fighters(room)) {
                player.showTitle(Title.title(Component.text("You win!", NamedTextColor.GREEN),
                        Component.text("The room is open", NamedTextColor.GRAY)));
            }
            stop(room);
            room.mustExit.addAll(winners);
        }
    }

    /** End any match, open the room and undo every block change. */
    public void stop(Room room) {
        room.state = Room.State.OPEN;
        if (room.countdown != null) {
            room.countdown.cancel();
            room.countdown = null;
        }
        room.teamA.forEach(fights::remove);
        room.teamB.forEach(fights::remove);
        room.mustExit.addAll(room.teamA);
        room.mustExit.addAll(room.teamB);
        room.teamA.clear();
        room.teamB.clear();
        room.waiting.clear();
        restore(room);
    }

    public void stopAll() {
        rooms.values().forEach(this::stop);
    }

    public List<Player> fighters(Room room) {
        List<Player> players = new ArrayList<>();
        for (List<UUID> team : List.of(room.teamA, room.teamB)) {
            for (UUID id : team) {
                Player player = Bukkit.getPlayer(id);
                if (player != null) {
                    players.add(player);
                }
            }
        }
        return players;
    }

    private void title(Room room, Component text) {
        for (Player player : fighters(room)) {
            player.showTitle(Title.title(text, Component.empty()));
        }
    }

    // ---- blocks ----

    /** Fill every opening in the four sides and the top of the selection. */
    private void seal(Room room, World world) {
        boolean duel = room.preset.teamSize == 1;
        Material fallback = duel ? Material.RED_STAINED_GLASS : Material.GLASS;
        Material material = Material.matchMaterial(plugin.getConfig()
                .getString(duel ? "seal-block-1v1" : "seal-block-2v2", fallback.name()));
        if (material == null || !material.isBlock()) {
            material = fallback;
        }
        for (int y = room.minY; y <= room.maxY; y++) {
            for (int x = room.minX; x <= room.maxX; x++) {
                // Below the top layer, only the two ends of an inner row are walls.
                boolean wholeRow = y == room.maxY || x == room.minX || x == room.maxX;
                int step = wholeRow ? 1 : room.maxZ - room.minZ;
                for (int z = room.minZ; z <= room.maxZ; z += step) {
                    close(room, world.getBlockAt(x, y, z), material);
                }
            }
        }
    }

    private void close(Room room, Block block, Material material) {
        // Signs, chests and the like are left alone so their contents survive.
        if (block.getType().isAir() || block.isPassable() && !(block.getState() instanceof TileState)) {
            room.remember(block);
            block.setType(material, false);
        }
    }

    private void restore(Room room) {
        World world = Bukkit.getWorld(room.world);
        if (world == null) {
            return;
        }
        List<Map.Entry<Block, BlockData>> entries = new ArrayList<>(room.changed.entrySet());
        for (int i = entries.size() - 1; i >= 0; i--) {
            entries.get(i).getKey().setBlockData(entries.get(i).getValue(), false);
        }
        room.changed.clear();
        room.built.clear();

        BoundingBox box = new BoundingBox(room.minX, room.minY, room.minZ,
                room.maxX + 1, room.maxY + 1, room.maxZ + 1);
        for (Entity entity : world.getNearbyEntities(box)) {
            if (entity instanceof Item || entity instanceof Projectile || entity instanceof TNTPrimed
                    || entity instanceof FallingBlock || entity instanceof EnderCrystal
                    || entity instanceof ExplosiveMinecart) {
                entity.remove();
            }
        }
    }
}
