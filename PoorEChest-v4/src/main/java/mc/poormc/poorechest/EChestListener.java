package mc.poormc.poorechest;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/**
 * Wires the plugin into the server: loading and saving player data around
 * join/quit, saving a view when it closes, and (optionally) taking over the
 * placed ender chest block so the upgraded rows show up there too.
 *
 * @author PoorMC
 */
public final class EChestListener implements Listener {

    private final PoorEChest plugin;
    private final EChestManager manager;
    private final DataStore store;

    public EChestListener(PoorEChest plugin, EChestManager manager, DataStore store) {
        this.plugin = plugin;
        this.manager = manager;
        this.store = store;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();

        this.store.loadAsync(uuid, data -> {
            if (data.pendingBase() == null) {
                return;
            }
            // Vanilla slots that could not be written while they were offline.
            player.getScheduler().run(this.plugin, task -> {
                ItemStack[] pending = data.pendingBase();
                if (pending == null || !player.isOnline()) {
                    return;
                }
                player.getEnderChest().setContents(pending);
                data.pendingBase(null);
                this.store.saveAsync(uuid);
            }, null);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();

        EChestHolder holder = this.manager.viewOf(uuid);
        if (holder != null && !holder.viewer().equals(uuid)) {
            // Somebody else is staring into the chest of a player who just left.
            // Close it on their thread; that fires the normal save path, which
            // parks the vanilla slots until the owner comes back.
            Player viewer = this.plugin.getServer().getPlayer(holder.viewer());
            if (viewer != null) {
                viewer.getScheduler().run(this.plugin, task -> viewer.closeInventory(), null);
            }
        }

        if (holder != null) {
            // Keep the data resident until that close lands, so it does not hit
            // the disk from a region thread.
            this.store.saveAsync(uuid);
        } else {
            this.store.unloadAsync(uuid);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        Inventory inventory = event.getInventory();
        InventoryHolder holder = inventory.getHolder();
        if (!(holder instanceof EChestHolder chest)) {
            return;
        }
        if (!(event.getPlayer() instanceof Player viewer)) {
            return;
        }
        this.manager.save(viewer, chest, inventory);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (!this.plugin.getConfig().getBoolean("intercept-ender-chest-block", true)) {
            return;
        }
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        if (event.useInteractedBlock() == Event.Result.DENY) {
            return;
        }

        Block block = event.getClickedBlock();
        if (block == null || block.getType() != Material.ENDER_CHEST) {
            return;
        }

        Player player = event.getPlayer();

        // Sneaking with something placeable in hand means "place a block", not
        // "open the chest" - leave that to vanilla.
        ItemStack inHand = player.getInventory().getItem(event.getHand());
        if (player.isSneaking() && inHand != null && inHand.getType().isBlock() && !inHand.getType().isAir()) {
            return;
        }

        if (!player.hasPermission(EChestManager.PERMISSION_USE)) {
            return;
        }

        event.setCancelled(true);
        this.manager.open(player, player);
    }
}
