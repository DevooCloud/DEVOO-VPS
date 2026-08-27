package mc.poormc.poorechest;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Builds, tracks and writes back the upgraded ender chest views.
 *
 * <h2>Folia notes</h2>
 * <p>Two players can live on two different region threads, so opening someone
 * else's chest is a two hop dance: read the owner's permissions and vanilla
 * ender chest on the <em>owner's</em> entity scheduler, then build and open the
 * inventory on the <em>viewer's</em>. Neither thread ever touches the other's
 * entity directly.</p>
 *
 * <p>Only one view of a given chest exists at a time, which is what makes the
 * read-snapshot / write-back model safe against duplication.</p>
 *
 * @author PoorMC
 */
public final class EChestManager {

    public static final String PERMISSION_USE = "poorechest.use";
    public static final String PERMISSION_OTHERS = "poorechest.others";
    public static final String PERMISSION_ROW_PREFIX = "poorechest.rows.";

    private final PoorEChest plugin;
    private final DataStore store;
    private final Messages messages;

    /** owner uuid -> the single open view of that chest. */
    private final Map<UUID, EChestHolder> openViews = new ConcurrentHashMap<>();

    private int defaultRows = 3;
    private int maxRows = ChestData.MAX_ROWS;
    private boolean permissionsCanShrink;
    private boolean warnAboutLockedItems = true;
    private String soundOpen = "";
    private String soundClose = "";
    private String soundDenied = "";

    public EChestManager(PoorEChest plugin, DataStore store, Messages messages) {
        this.plugin = plugin;
        this.store = store;
        this.messages = messages;
        reload();
    }

    public void reload() {
        var config = this.plugin.getConfig();
        this.maxRows = clamp(config.getInt("max-rows", ChestData.MAX_ROWS), 1, ChestData.MAX_ROWS);
        this.defaultRows = clamp(config.getInt("default-rows", 3), 1, this.maxRows);
        this.permissionsCanShrink = config.getBoolean("permissions-can-shrink", false);
        this.warnAboutLockedItems = config.getBoolean("warn-about-locked-items", true);
        this.soundOpen = config.getString("sounds.open", "");
        this.soundClose = config.getString("sounds.close", "");
        this.soundDenied = config.getString("sounds.denied", "");
    }

    public int maxRows() {
        return this.maxRows;
    }

    public int defaultRows() {
        return this.defaultRows;
    }

    public boolean hasOpenView(UUID owner) {
        return this.openViews.containsKey(owner);
    }

    /** The open view of {@code owner}'s chest, if there is one. */
    public @Nullable EChestHolder viewOf(UUID owner) {
        return this.openViews.get(owner);
    }

    /**
     * Resolves how many rows a player may see. The highest tier permission they
     * hold wins; with {@code permissions-can-shrink: false} it can only raise
     * them above {@code default-rows}, never below it.
     *
     * <p>Must be called on the thread that owns {@code player}.</p>
     */
    public int resolveRows(Player player) {
        int tier = 0;
        for (int candidate = this.maxRows; candidate >= 1; candidate--) {
            if (player.hasPermission(PERMISSION_ROW_PREFIX + candidate)) {
                tier = candidate;
                break;
            }
        }
        int rows = tier == 0 ? this.defaultRows
                : (this.permissionsCanShrink ? tier : Math.max(this.defaultRows, tier));
        return clamp(rows, 1, this.maxRows);
    }

    // ------------------------------------------------------------------ open

    /** Opens {@code owner}'s chest for {@code viewer}. Call on the viewer's thread. */
    public void open(Player viewer, Player owner) {
        open(viewer, owner, true);
    }

    private void open(Player viewer, Player owner, boolean allowLoadRetry) {
        UUID ownerId = owner.getUniqueId();

        EChestHolder existing = this.openViews.get(ownerId);
        if (existing != null) {
            if (!existing.viewer().equals(viewer.getUniqueId())) {
                this.messages.send(viewer, "already-open", Messages.placeholder("owner", owner.getName()));
                playSound(viewer, this.soundDenied);
                return;
            }
            // Re-opening a chest we already have on screen: close it first so
            // its contents are flushed before we take a fresh snapshot.
            viewer.closeInventory();
        }

        // Never block a region thread on disk. If this player's file has not
        // been read yet, read it async and come back.
        if (this.store.peek(ownerId) == null) {
            if (!allowLoadRetry) {
                this.plugin.getLogger().warning("Could not load ender chest data for " + ownerId + " in time.");
                return;
            }
            this.plugin.getServer().getAsyncScheduler().runNow(this.plugin, task -> {
                this.store.get(ownerId);
                viewer.getScheduler().run(this.plugin, back -> open(viewer, owner, false), null);
            });
            return;
        }

        if (viewer.getUniqueId().equals(ownerId)) {
            // Same entity, so we are already on the right thread.
            build(viewer, ownerId, owner.getName(), snapshotBase(owner), resolveRows(owner));
            return;
        }

        // Hop to the owner to read their permissions and vanilla slots...
        owner.getScheduler().run(this.plugin, ownerTask -> {
            ItemStack[] base = snapshotBase(owner);
            int rows = resolveRows(owner);
            String ownerName = owner.getName();
            // ...then back to the viewer to actually open the screen.
            viewer.getScheduler().run(this.plugin,
                    viewerTask -> build(viewer, ownerId, ownerName, base, rows), null);
        }, () -> this.messages.send(viewer, "player-not-found",
                Messages.placeholder("name", owner.getName())));
    }

    private void build(Player viewer, UUID ownerId, String ownerName, ItemStack[] base, int rows) {
        if (!viewer.isOnline()) {
            return;
        }
        int size = rows * 9;
        ChestData data = this.store.get(ownerId);
        boolean self = viewer.getUniqueId().equals(ownerId);

        EChestHolder holder = new EChestHolder(ownerId, ownerName, viewer.getUniqueId(), rows, base);
        Component title = this.messages.raw(self ? "title-own" : "title-other",
                Messages.placeholder("owner", ownerName),
                Messages.placeholder("rows", rows),
                Messages.placeholder("slots", size));

        Inventory inventory = Bukkit.createInventory(holder, size, title);
        holder.inventory(inventory);

        ItemStack[] contents = new ItemStack[size];
        for (int slot = 0; slot < size; slot++) {
            contents[slot] = slot < ChestData.BASE_SLOTS
                    ? base[slot]
                    : data.extra()[slot - ChestData.BASE_SLOTS];
        }
        inventory.setContents(contents);

        this.openViews.put(ownerId, holder);
        viewer.openInventory(inventory);
        playSound(viewer, this.soundOpen);

        if (!self) {
            this.messages.send(viewer, "opened-other",
                    Messages.placeholder("owner", ownerName),
                    Messages.placeholder("rows", rows));
        }
        if (this.warnAboutLockedItems) {
            int locked = lockedStacks(data, base, size);
            if (locked > 0) {
                this.messages.send(viewer, "locked-items", Messages.placeholder("count", locked));
            }
        }
    }

    // ------------------------------------------------------------------ save

    /** Writes a closing view back to disk and to the owner's vanilla chest. */
    public void save(Player viewer, EChestHolder holder, Inventory inventory) {
        this.openViews.remove(holder.owner(), holder);

        ItemStack[] view = inventory.getContents();
        ChestData data = this.store.get(holder.owner());
        ItemStack[] newBase = merge(holder, data, view);

        playSound(viewer, this.soundClose);

        Player owner = this.plugin.getServer().getPlayer(holder.owner());
        if (owner != null && owner.getUniqueId().equals(viewer.getUniqueId())) {
            // Closing your own chest: already on the owner's thread.
            owner.getEnderChest().setContents(newBase);
        } else if (owner != null && owner.isOnline()) {
            owner.getScheduler().run(this.plugin,
                    task -> owner.getEnderChest().setContents(newBase),
                    () -> {
                        data.pendingBase(newBase);
                        this.store.saveAsync(holder.owner());
                    });
        } else {
            // Owner left mid-view: stash the vanilla slots and restore on join.
            data.pendingBase(newBase);
        }

        this.store.saveAsync(holder.owner());
    }

    /**
     * Shutdown drain. Folia forbids scheduling in {@code onDisable}, so open
     * views are folded straight into memory and the vanilla half is parked as
     * pending, to be applied on the owner's next join.
     */
    public void drainOpenViewsOnShutdown() {
        for (EChestHolder holder : this.openViews.values()) {
            try {
                Inventory inventory = holder.getInventory();
                if (inventory == null) {
                    continue;
                }
                ChestData data = this.store.get(holder.owner());
                ItemStack[] newBase = merge(holder, data, inventory.getContents());
                data.pendingBase(newBase);
            } catch (RuntimeException exception) {
                this.plugin.getLogger().warning("Could not drain an open ender chest view for "
                        + holder.ownerName() + ": " + exception.getMessage());
            }
        }
        this.openViews.clear();
    }

    /**
     * Folds the visible slots back into the 54 slot logical chest and returns
     * the 27 vanilla slots. Slots the viewer could not see keep their old
     * value, so shrinking a chest never destroys items.
     */
    private ItemStack[] merge(EChestHolder holder, ChestData data, ItemStack[] view) {
        ItemStack[] newBase = holder.baseSnapshot().clone();
        int visibleBase = Math.min(ChestData.BASE_SLOTS, view.length);
        for (int slot = 0; slot < visibleBase; slot++) {
            newBase[slot] = view[slot];
        }

        if (view.length > ChestData.BASE_SLOTS) {
            ItemStack[] extra = data.extra();
            for (int slot = ChestData.BASE_SLOTS; slot < view.length; slot++) {
                extra[slot - ChestData.BASE_SLOTS] = view[slot];
            }
        }
        data.markDirty();
        return newBase;
    }

    // ----------------------------------------------------------------- utils

    /** Snapshot of the owner's vanilla ender chest. Call on the owner's thread. */
    private ItemStack[] snapshotBase(Player owner) {
        ItemStack[] live = owner.getEnderChest().getContents();
        ItemStack[] copy = new ItemStack[ChestData.BASE_SLOTS];
        for (int slot = 0; slot < ChestData.BASE_SLOTS; slot++) {
            ItemStack stack = slot < live.length ? live[slot] : null;
            copy[slot] = ChestData.isEmpty(stack) ? null : stack.clone();
        }
        return copy;
    }

    /** Non-empty stacks sitting above the visible window, vanilla half included. */
    public int lockedStacks(ChestData data, ItemStack @Nullable [] base, int visibleSlots) {
        int locked = data.lockedStacks(visibleSlots);
        if (base != null) {
            for (int slot = visibleSlots; slot < Math.min(base.length, ChestData.BASE_SLOTS); slot++) {
                if (!ChestData.isEmpty(base[slot])) {
                    locked++;
                }
            }
        }
        return locked;
    }

    private void playSound(Player player, String key) {
        if (key == null || key.isEmpty()) {
            return;
        }
        player.playSound(player.getLocation(), key, 1.0f, 1.0f);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
