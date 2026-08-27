package mc.poormc.poorechest;

import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Everything PoorEChest stores for one player.
 *
 * <p>A logical ender chest is always 54 slots wide:</p>
 * <ul>
 *   <li>slots 0-26 are the <em>real</em> vanilla ender chest, so the data stays
 *       compatible with vanilla, with other plugins and with this plugin being
 *       uninstalled;</li>
 *   <li>slots 27-53 are the upgraded rows and live in this object, persisted to
 *       {@code plugins/PoorEChest/data/&lt;uuid&gt;.yml}.</li>
 * </ul>
 *
 * <p>How many of those 54 slots a player can actually see is decided by their
 * permission tier. Slots past the visible window are never wiped - they are
 * simply held here until the player has the rows to reach them again.</p>
 *
 * @author PoorMC
 */
public final class ChestData {

    /** Size of a vanilla ender chest. */
    public static final int BASE_SLOTS = 27;
    /** Hard maximum this plugin supports. */
    public static final int MAX_ROWS = 6;
    /** 6 rows * 9 = 54. */
    public static final int MAX_SLOTS = MAX_ROWS * 9;
    /** Slots stored by the plugin rather than by the vanilla ender chest. */
    public static final int EXTRA_SLOTS = MAX_SLOTS - BASE_SLOTS;

    private final UUID owner;
    private final ItemStack[] extra = new ItemStack[EXTRA_SLOTS];

    /**
     * Vanilla slots that could not be written back because the owner logged out
     * while their chest was open. Applied on their next join.
     */
    private ItemStack @Nullable [] pendingBase;

    private volatile boolean dirty;

    public ChestData(UUID owner) {
        this.owner = owner;
    }

    public UUID owner() {
        return this.owner;
    }

    /** Live backing array for the upgraded slots. Index 0 == logical slot 27. */
    public ItemStack[] extra() {
        return this.extra;
    }

    public ItemStack @Nullable [] pendingBase() {
        return this.pendingBase;
    }

    public void pendingBase(ItemStack @Nullable [] pendingBase) {
        this.pendingBase = pendingBase;
        this.dirty = true;
    }

    public boolean dirty() {
        return this.dirty;
    }

    public void markDirty() {
        this.dirty = true;
    }

    public void clearDirty() {
        this.dirty = false;
    }

    /**
     * Counts non-empty stacks sitting above {@code visibleSlots}, i.e. items the
     * player currently cannot reach.
     *
     * @param visibleSlots the size of the inventory the player can open
     * @return number of locked-away stacks
     */
    public int lockedStacks(int visibleSlots) {
        int locked = 0;
        for (int i = 0; i < EXTRA_SLOTS; i++) {
            int logical = BASE_SLOTS + i;
            if (logical >= visibleSlots && !isEmpty(this.extra[i])) {
                locked++;
            }
        }
        return locked;
    }

    public static boolean isEmpty(@Nullable ItemStack stack) {
        return stack == null || stack.getType().isAir() || stack.getAmount() <= 0;
    }
}
