package dev.devyman.rooms;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class RoomCommand implements TabExecutor {
    /** Keeps the shell scan done at match start cheap. */
    private static final int MAX_SIDE = 100;

    private final RoomManager manager;
    private final Wand wand;

    public RoomCommand(RoomManager manager, Wand wand) {
        this.manager = manager;
        this.wand = wand;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("rooms.admin")) {
            error(sender, "You don't have permission to do that.");
            return true;
        }
        String action = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (action) {
            case "wand" -> {
                if (sender instanceof Player player) {
                    player.getInventory().addItem(wand.create());
                    ok(sender, "You got the Room setter.");
                } else {
                    error(sender, "Only players can use the wand.");
                }
            }
            case "create" -> create(sender, args);
            case "list" -> {
                if (manager.all().isEmpty()) {
                    ok(sender, "No rooms yet.");
                }
                for (Room room : manager.all()) {
                    ok(sender, room.name + " - " + room.preset.id + " - " + room.world + " "
                            + room.minX + "," + room.minY + "," + room.minZ
                            + (room.isLocked() ? " (in a match)" : ""));
                }
            }
            case "delete", "stop", "preset" -> {
                Room room = args.length > 1 ? manager.get(args[1]) : null;
                if (room == null) {
                    error(sender, "No room with that name. See /rooms list");
                } else if (action.equals("delete")) {
                    manager.remove(room);
                    ok(sender, "Deleted " + room.name);
                } else if (action.equals("stop")) {
                    manager.stop(room);
                    ok(sender, "Stopped and reset " + room.name);
                } else {
                    Preset preset = args.length > 2 ? Preset.byId(args[2]) : null;
                    if (preset == null) {
                        error(sender, "Presets: " + presetList());
                    } else {
                        manager.stop(room);
                        room.preset = preset;
                        manager.save();
                        ok(sender, room.name + " is now " + preset.id);
                    }
                }
            }
            default -> error(sender, "/rooms wand | create <name> <preset> | preset <name> <preset>"
                    + " | list | stop <name> | delete <name>");
        }
        return true;
    }

    private void create(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            error(sender, "Only players can create rooms.");
            return;
        }
        if (args.length < 3 || Preset.byId(args[2]) == null) {
            error(sender, "/rooms create <name> <preset>. Presets: " + presetList());
            return;
        }
        String name = args[1].toLowerCase(Locale.ROOT);
        if (!name.matches("[a-z0-9_-]{1,32}")) {
            error(sender, "Names can only use letters, numbers, - and _");
            return;
        }
        if (manager.get(name) != null) {
            error(sender, "A room with that name already exists.");
            return;
        }
        Wand.Selection sel = wand.selection(player.getUniqueId());
        if (sel == null || sel.first == null || sel.second == null
                || !sel.first.getWorld().equals(sel.second.getWorld())) {
            error(sender, "Set both corners with the Room setter first.");
            return;
        }
        Room room = new Room(name, sel.first.getWorld().getName(), Preset.byId(args[2]),
                sel.first.getBlockX(), sel.first.getBlockY(), sel.first.getBlockZ(),
                sel.second.getBlockX(), sel.second.getBlockY(), sel.second.getBlockZ());
        int width = room.maxX - room.minX + 1;
        int height = room.maxY - room.minY + 1;
        int depth = room.maxZ - room.minZ + 1;
        if (width < 4 || depth < 4 || height < 4) {
            error(sender, "Too small: a room must be at least 4x4x4 including its walls.");
        } else if (width > MAX_SIDE || depth > MAX_SIDE || height > MAX_SIDE) {
            error(sender, "Too big: no side can be longer than " + MAX_SIDE + " blocks.");
        } else if (manager.all().stream().anyMatch(room::overlaps)) {
            error(sender, "That overlaps another room.");
        } else {
            manager.add(room);
            ok(sender, "Created " + name + " (" + room.preset.id + ")");
        }
    }

    private static String presetList() {
        return String.join(", ", Arrays.stream(Preset.values()).map(p -> p.id).toList());
    }

    private static void ok(CommandSender sender, String text) {
        sender.sendMessage(Component.text(text, NamedTextColor.GREEN));
    }

    private static void error(CommandSender sender, String text) {
        sender.sendMessage(Component.text(text, NamedTextColor.RED));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("rooms.admin")) {
            return List.of();
        }
        List<String> options = List.of();
        String action = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 1) {
            options = List.of("wand", "create", "preset", "list", "stop", "delete");
        } else if (args.length == 2 && List.of("preset", "stop", "delete").contains(action)) {
            options = manager.all().stream().map(room -> room.name).toList();
        } else if (args.length == 3 && (action.equals("create") || action.equals("preset"))) {
            options = Arrays.stream(Preset.values()).map(p -> p.id).toList();
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(option -> option.startsWith(typed)).toList();
    }
}
