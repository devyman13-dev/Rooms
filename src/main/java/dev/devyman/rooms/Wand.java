package dev.devyman.rooms;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The "Room setter" gold axe: left-click is corner 1, right-click is corner 2. */
public final class Wand implements Listener {
    public static final class Selection {
        public Location first, second;
    }

    private final NamespacedKey key;
    private final Map<UUID, Selection> selections = new HashMap<>();

    public Wand(RoomsPlugin plugin) {
        this.key = new NamespacedKey(plugin, "room_setter");
    }

    public ItemStack create() {
        ItemStack axe = new ItemStack(Material.GOLDEN_AXE);
        axe.editMeta(meta -> {
            meta.displayName(Component.text("Room setter", NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(
                    Component.text("Left-click: corner 1", NamedTextColor.GRAY),
                    Component.text("Right-click: corner 2", NamedTextColor.GRAY)));
            meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        });
        return axe;
    }

    public Selection selection(UUID id) {
        return selections.get(id);
    }

    private boolean isWand(ItemStack item) {
        // The type check is cheap; reading item meta copies it.
        return item != null && item.getType() == Material.GOLDEN_AXE && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (block == null || !isWand(event.getItem()) || !event.getPlayer().hasPermission("rooms.admin")) {
            return;
        }
        // Never let the axe break or strip the block that was clicked.
        event.setCancelled(true);
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Selection selection = selections.computeIfAbsent(event.getPlayer().getUniqueId(), id -> new Selection());
        int corner;
        if (event.getAction() == Action.LEFT_CLICK_BLOCK) {
            selection.first = block.getLocation();
            corner = 1;
        } else {
            selection.second = block.getLocation();
            corner = 2;
        }
        event.getPlayer().sendMessage(Component.text("Corner " + corner + " set to "
                + block.getX() + ", " + block.getY() + ", " + block.getZ(), NamedTextColor.GREEN));
    }
}
