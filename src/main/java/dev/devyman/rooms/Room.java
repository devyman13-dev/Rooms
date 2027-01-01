package dev.devyman.rooms;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** A cuboid arena (walls included) and the state of the match inside it. */
public final class Room {
    public enum State { OPEN, COUNTDOWN, FIGHTING }

    /** Half the width of a player, so nobody counts as inside while still in the doorway. */
    private static final double HALF_WIDTH = 0.3;

    public final String name;
    public final String world;
    public final int minX, minY, minZ, maxX, maxY, maxZ;
    public Preset preset;

    public State state = State.OPEN;
    public BukkitTask countdown;
    /** Players waiting inside, in the order they walked in. */
    public final Set<UUID> waiting = new LinkedHashSet<>();
    /** Players who just finished a match and must walk out before they count again. */
    public final Set<UUID> mustExit = new LinkedHashSet<>();
    public final List<UUID> teamA = new ArrayList<>();
    public final List<UUID> teamB = new ArrayList<>();
    /** Original data of every block changed during the match (seal and player builds). */
    public final Map<Block, BlockData> changed = new LinkedHashMap<>();
    /** The subset of changed blocks that fighters are allowed to break. */
    public final Set<Block> built = new LinkedHashSet<>();

    public Room(String name, String world, Preset preset,
                int x1, int y1, int z1, int x2, int y2, int z2) {
        this.name = name;
        this.world = world;
        this.preset = preset;
        this.minX = Math.min(x1, x2);
        this.minY = Math.min(y1, y2);
        this.minZ = Math.min(z1, z2);
        this.maxX = Math.max(x1, x2);
        this.maxY = Math.max(y1, y2);
        this.maxZ = Math.max(z1, z2);
    }

    public boolean contains(Location at) {
        return at.getWorld() != null && at.getWorld().getName().equals(world)
                && contains(at.getBlockX(), at.getBlockY(), at.getBlockZ());
    }

    /** Block coordinates, already known to be in this room's world. */
    public boolean contains(int x, int y, int z) {
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    /** True when a player is completely past the outer layer of the selection. */
    public boolean isFullyInside(Location at) {
        return contains(at)
                && at.getX() >= minX + 1 + HALF_WIDTH && at.getX() <= maxX - HALF_WIDTH
                && at.getZ() >= minZ + 1 + HALF_WIDTH && at.getZ() <= maxZ - HALF_WIDTH
                && at.getY() <= maxY - 1;
    }

    public boolean overlaps(Room other) {
        return world.equals(other.world)
                && minX <= other.maxX && maxX >= other.minX
                && minY <= other.maxY && maxY >= other.minY
                && minZ <= other.maxZ && maxZ >= other.minZ;
    }

    public boolean isLocked() {
        return state != State.OPEN;
    }

    public boolean isFighter(UUID id) {
        return teamA.contains(id) || teamB.contains(id);
    }

    public boolean sameTeam(UUID first, UUID second) {
        return teamA.contains(first) && teamA.contains(second)
                || teamB.contains(first) && teamB.contains(second);
    }

    /** Remember a block's current data so it can be restored later. */
    public void remember(Block block) {
        changed.putIfAbsent(block, block.getBlockData());
    }
}
