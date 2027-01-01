package dev.devyman.rooms;

import org.bukkit.plugin.java.JavaPlugin;

import java.util.Objects;

public final class RoomsPlugin extends JavaPlugin {
    private RoomManager manager;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        manager = new RoomManager(this);
        manager.load();

        Wand wand = new Wand(this);
        var events = getServer().getPluginManager();
        events.registerEvents(wand, this);
        events.registerEvents(new PlayerListener(this, manager), this);
        events.registerEvents(new BuildListener(manager), this);

        getServer().getScheduler().runTaskTimer(this, manager::tick, 1L, 1L);

        RoomCommand command = new RoomCommand(manager, wand);
        var rooms = Objects.requireNonNull(getCommand("rooms"));
        rooms.setExecutor(command);
        rooms.setTabCompleter(command);
    }

    @Override
    public void onDisable() {
        // Open every room and undo match changes before the server saves.
        if (manager != null) {
            manager.stopAll();
        }
    }
}
