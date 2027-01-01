package dev.devyman.rooms;

import io.papermc.paper.event.entity.EntityMoveEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;

import java.util.List;
import java.util.Locale;

/** Keeps fighters in, keeps everyone else out, and decides who wins. */
public final class PlayerListener implements Listener {
    private final RoomsPlugin plugin;
    private final RoomManager manager;

    public PlayerListener(RoomsPlugin plugin, RoomManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    /** Whether going from one spot to another would break a locked room. */
    private boolean crosses(Player player, Location from, Location to) {
        if (player.getGameMode() == GameMode.SPECTATOR) {
            return manager.fightOf(player.getUniqueId()) != null;
        }
        Room own = manager.fightOf(player.getUniqueId());
        if (own != null) {
            return !own.contains(to);
        }
        Room target = manager.at(to);
        // Someone already inside (should not happen) is always allowed to walk out.
        return target != null && target.isLocked() && !target.contains(from);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (crosses(player, event.getFrom(), event.getTo())) {
            event.setCancelled(true);
            return;
        }
        manager.track(player, event.getTo());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        if (manager.isMoving(player.getUniqueId())) {
            return;
        }
        if (crosses(player, event.getFrom(), event.getTo())) {
            event.setCancelled(true);
            return;
        }
        manager.track(player, event.getTo());
    }

    /** Riders do not fire PlayerMoveEvent, so boats and horses are checked here. */
    @EventHandler
    public void onVehicle(VehicleMoveEvent event) {
        checkRiders(event.getVehicle(), event.getFrom(), event.getTo());
    }

    @EventHandler
    public void onMount(EntityMoveEvent event) {
        if (!(event.getEntity() instanceof Vehicle) && !event.getEntity().getPassengers().isEmpty()) {
            checkRiders(event.getEntity(), event.getFrom(), event.getTo());
        }
    }

    private void checkRiders(Entity mount, Location from, Location to) {
        for (Entity rider : List.copyOf(mount.getPassengers())) {
            if (rider instanceof Player player) {
                if (crosses(player, from, to)) {
                    mount.removePassenger(player);
                } else {
                    manager.track(player, to);
                }
            }
        }
    }

    private static Player attackerOf(Entity damager) {
        if (damager instanceof Player player) {
            return player;
        }
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player player) {
            return player;
        }
        if (damager instanceof TNTPrimed tnt && tnt.getSource() instanceof Player player) {
            return player;
        }
        if (damager instanceof AreaEffectCloud cloud && cloud.getSource() instanceof Player player) {
            return player;
        }
        if (damager instanceof Tameable pet && pet.getOwner() instanceof Player player) {
            return player;
        }
        return null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }
        Room room = manager.fightOf(victim.getUniqueId());
        if (room != null && room.state == Room.State.COUNTDOWN) {
            event.setCancelled(true);
            return;
        }
        if (!(event instanceof EntityDamageByEntityEvent byEntity)) {
            return;
        }
        Player attacker = attackerOf(byEntity.getDamager());
        if (attacker == null || attacker.equals(victim)) {
            return;
        }
        Room attackerRoom = manager.fightOf(attacker.getUniqueId());
        if (room != null) {
            // Only opponents can hurt a fighter: no outside help, no friendly fire.
            if (attackerRoom != room || room.sameTeam(victim.getUniqueId(), attacker.getUniqueId())) {
                event.setCancelled(true);
            }
        } else if (attackerRoom != null || manager.at(victim.getLocation()) != null) {
            // No hitting out of a fight, and no PvP while waiting in a room.
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSplash(PotionSplashEvent event) {
        Player thrower = event.getPotion().getShooter() instanceof Player p ? p : null;
        for (var entity : List.copyOf(event.getAffectedEntities())) {
            if (entity instanceof Player target) {
                Room room = manager.fightOf(target.getUniqueId());
                if (room != null && (thrower == null || !room.isFighter(thrower.getUniqueId()))) {
                    event.setIntensity(entity, 0);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        Room room = manager.fightOf(player.getUniqueId());
        if (room == null) {
            return;
        }
        if (plugin.getConfig().getBoolean("keep-inventory-on-death", true)) {
            event.setKeepInventory(true);
            event.setKeepLevel(true);
            event.getDrops().clear();
            event.setDroppedExp(0);
        }
        manager.eliminate(room, player.getUniqueId());
    }

    @EventHandler
    public void onRespawn(org.bukkit.event.player.PlayerRespawnEvent event) {
        // A bed inside a locked room must not put an eliminated player back in.
        Room target = manager.at(event.getRespawnLocation());
        if (target != null && target.isLocked()) {
            event.setRespawnLocation(event.getPlayer().getWorld().getSpawnLocation());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        Room room = manager.fightOf(player.getUniqueId());
        if (room != null) {
            // Logging out forfeits, and they will log back in outside the room.
            manager.sendOutside(player);
            manager.eliminate(room, player.getUniqueId());
        }
        manager.forget(player.getUniqueId());
    }

    @EventHandler(ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        if (manager.fightOf(player.getUniqueId()) == null || player.hasPermission("rooms.admin")) {
            return;
        }
        String label = event.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        if (!plugin.getConfig().getStringList("allowed-commands").contains(label)) {
            event.setCancelled(true);
            player.sendMessage(Component.text("You can't use commands during a match.", NamedTextColor.RED));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFlight(PlayerToggleFlightEvent event) {
        if (event.isFlying() && manager.fightOf(event.getPlayer().getUniqueId()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent event) {
        if (event.isGliding() && manager.fightOf(event.getEntity().getUniqueId()) != null) {
            event.setCancelled(true);
        }
    }
}
