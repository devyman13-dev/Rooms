package dev.devyman.rooms;

import org.bukkit.GameMode;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEvent;

import java.util.List;

/** Protects room walls; in build presets tracks what fighters place. */
public final class BuildListener implements Listener {
    private final RoomManager manager;

    public BuildListener(RoomManager manager) {
        this.manager = manager;
    }

    /** Admins in creative may edit a room while no match is running. */
    private boolean isEditing(Player player, Room room) {
        return !room.isLocked() && player.getGameMode() == GameMode.CREATIVE
                && player.hasPermission("rooms.admin");
    }

    private boolean canBuild(Player player, Room room) {
        return room.preset.build && room.state == Room.State.FIGHTING
                && room.isFighter(player.getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        List<BlockState> states = event instanceof BlockMultiPlaceEvent multi
                ? multi.getReplacedBlockStates() : List.of(event.getBlockReplacedState());
        Room own = manager.fightOf(player.getUniqueId());
        for (BlockState state : states) {
            Room room = manager.at(state.getBlock());
            if (room == null) {
                if (own != null) {
                    event.setCancelled(true);
                    return;
                }
                continue;
            }
            if (isEditing(player, room)) {
                continue;
            }
            boolean free = state.getType().isAir() || state.getType() == org.bukkit.Material.WATER
                    || state.getType() == org.bukkit.Material.LAVA
                    || state.getBlockData().isReplaceable();
            if (!canBuild(player, room) || !free) {
                event.setCancelled(true);
                return;
            }
        }
        for (BlockState state : states) {
            Room room = manager.at(state.getBlock());
            if (room != null && room.isLocked()) {
                // The block already holds the new data, so save the replaced state.
                room.changed.putIfAbsent(state.getBlock(), state.getBlockData());
                room.built.add(state.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        Room room = manager.at(event.getBlock());
        if (room == null) {
            if (manager.fightOf(player.getUniqueId()) != null) {
                event.setCancelled(true);
            }
            return;
        }
        if (isEditing(player, room)) {
            return;
        }
        if (!canBuild(player, room) || !room.built.contains(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        Block block = event.getBlock();
        Room room = manager.at(block);
        if (room == null || isEditing(event.getPlayer(), room)) {
            return;
        }
        if (!canBuild(event.getPlayer(), room)
                || !(block.isEmpty() || block.isReplaceable() || room.built.contains(block))) {
            event.setCancelled(true);
            return;
        }
        room.remember(block);
        room.built.add(block);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent event) {
        Room room = manager.at(event.getBlock());
        if (room == null || isEditing(event.getPlayer(), room)) {
            return;
        }
        if (!canBuild(event.getPlayer(), room) || !room.built.contains(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    /** Stops doors, levers, containers and the like from being used on arena blocks. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (block == null || event.getAction() != Action.RIGHT_CLICK_BLOCK && event.getAction() != Action.PHYSICAL) {
            return;
        }
        Room room = manager.at(block);
        if (room == null || !room.isLocked() || room.built.contains(block)) {
            return;
        }
        event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent event) {
        Room room = manager.at(event.getEntity().getLocation());
        Player player = event.getPlayer();
        if (room != null && player != null && !isEditing(player, room) && !canBuild(player, room)) {
            event.setCancelled(true);
        }
    }

    /** Covers falling sand, trampled farmland, stripped logs and similar. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityChange(EntityChangeBlockEvent event) {
        Block block = event.getBlock();
        Room room = manager.at(block);
        if (room == null) {
            return;
        }
        if (event.getEntity() instanceof FallingBlock) {
            if (room.isLocked()) {
                room.remember(block);
                room.built.add(block);
            }
            return;
        }
        if (event.getEntity() instanceof Player player && isEditing(player, room)) {
            return;
        }
        if (!room.built.contains(block)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        protect(event.blockList());
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        protect(event.blockList());
    }

    private void protect(List<Block> blocks) {
        blocks.removeIf(block -> {
            Room room = manager.at(block);
            return room != null && !room.built.contains(block);
        });
    }

    /** Liquid may spread within a match but never in from, or out to, elsewhere. */
    @EventHandler(ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        Room from = manager.at(event.getBlock());
        Room to = manager.at(event.getToBlock());
        if (from != to) {
            event.setCancelled(true);
        } else if (to != null && to.isLocked()) {
            Block target = event.getToBlock();
            to.remember(target);
            to.built.add(target);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent event) {
        grow(event.getBlock(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onForm(BlockFormEvent event) {
        if (!(event instanceof BlockSpreadEvent)) {
            grow(event.getBlock(), event);
        }
    }

    private void grow(Block block, Cancellable event) {
        Room room = manager.at(block);
        if (room == null) {
            return;
        }
        if (room.isLocked() && (block.isEmpty() || block.isLiquid() || room.built.contains(block))) {
            room.remember(block);
            room.built.add(block);
        } else {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent event) {
        Room room = manager.at(event.getBlock());
        if (room == null) {
            return;
        }
        Player player = event.getPlayer();
        if (player != null && isEditing(player, room)) {
            return;
        }
        if (player == null || !canBuild(player, room)) {
            event.setCancelled(true);
            return;
        }
        room.remember(event.getBlock());
        room.built.add(event.getBlock());
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        keep(event.getBlock(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFade(BlockFadeEvent event) {
        keep(event.getBlock(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDecay(LeavesDecayEvent event) {
        keep(event.getBlock(), event);
    }

    private void keep(Block block, Cancellable event) {
        Room room = manager.at(block);
        if (room != null && !room.built.contains(block)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        stopPiston(event.getBlock(), event.getBlocks(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        stopPiston(event.getBlock(), event.getBlocks(), event);
    }

    private void stopPiston(Block piston, List<Block> moved, Cancellable event) {
        if (manager.at(piston) != null || moved.stream().anyMatch(block -> manager.at(block) != null)) {
            event.setCancelled(true);
        }
    }
}
