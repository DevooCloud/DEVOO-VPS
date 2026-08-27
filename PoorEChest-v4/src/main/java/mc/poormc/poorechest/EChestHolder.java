package mc.poormc.poorechest;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.jetbrains.annotations.NotNull;

import java.util.UUID;

/**
 * Marks an inventory as a PoorEChest view and carries the context needed to
 * write it back: who owns it, who is looking at it, and a snapshot of the
 * owner's vanilla 27 slots taken at open time.
 *
 * <p>The snapshot matters because a player with fewer than 3 rows cannot see
 * all 27 vanilla slots. On save the invisible part of the snapshot is written
 * back untouched, so shrinking a chest never eats items.</p>
 *
 * @author PoorMC
 */
public final class EChestHolder implements InventoryHolder {

    private final UUID owner;
    private final String ownerName;
    private final UUID viewer;
    private final int rows;
    private final org.bukkit.inventory.ItemStack[] baseSnapshot;

    private Inventory inventory;

    public EChestHolder(UUID owner, String ownerName, UUID viewer, int rows,
                        org.bukkit.inventory.ItemStack[] baseSnapshot) {
        this.owner = owner;
        this.ownerName = ownerName;
        this.viewer = viewer;
        this.rows = rows;
        this.baseSnapshot = baseSnapshot;
    }

    public UUID owner() {
        return this.owner;
    }

    public String ownerName() {
        return this.ownerName;
    }

    public UUID viewer() {
        return this.viewer;
    }

    public int rows() {
        return this.rows;
    }

    public int size() {
        return this.rows * 9;
    }

    public org.bukkit.inventory.ItemStack[] baseSnapshot() {
        return this.baseSnapshot;
    }

    void inventory(Inventory inventory) {
        this.inventory = inventory;
    }

    @Override
    public @NotNull Inventory getInventory() {
        return this.inventory;
    }
}
