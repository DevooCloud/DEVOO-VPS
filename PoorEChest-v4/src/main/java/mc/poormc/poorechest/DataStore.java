package mc.poormc.poorechest;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Per-player persistence for the upgraded ender chest rows.
 *
 * <p>One small YAML file per player under {@code plugins/PoorEChest/data/}.
 * Item stacks are stored as Base64 of Paper's own NBT serialisation
 * ({@link ItemStack#serializeAsBytes()}), which survives item component and
 * data-format changes across Minecraft updates far better than a hand-rolled
 * YAML mapping does.</p>
 *
 * <p>Threading: the cache is a {@link ConcurrentHashMap} because Folia runs
 * region threads in parallel and any of them may hold a view. All disk I/O is
 * pushed onto the {@code AsyncScheduler} - never onto a region thread - except
 * during shutdown, where scheduling is not allowed and writes happen inline.</p>
 *
 * @author PoorMC
 */
public final class DataStore {

    private static final int FORMAT_VERSION = 1;

    private final PoorEChest plugin;
    private final File dataFolder;
    private final Map<UUID, ChestData> cache = new ConcurrentHashMap<>();

    public DataStore(PoorEChest plugin) {
        this.plugin = plugin;
        this.dataFolder = new File(plugin.getDataFolder(), "data");
        if (!this.dataFolder.exists() && !this.dataFolder.mkdirs()) {
            plugin.getLogger().severe("Could not create the data folder - upgraded rows will not be saved!");
        }
    }

    /** Cached data, or {@code null} if this player's file has not been read yet. */
    public @Nullable ChestData peek(UUID uuid) {
        return this.cache.get(uuid);
    }

    /**
     * Returns cached data, reading from disk on the calling thread if needed.
     * Call this from an async task, or from a region thread only when the data
     * is already known to be cached (it is, for any online player).
     */
    public ChestData get(UUID uuid) {
        return this.cache.computeIfAbsent(uuid, this::read);
    }

    /** Warms the cache off-thread. Safe to call for a player who just joined. */
    public void loadAsync(UUID uuid) {
        loadAsync(uuid, null);
    }

    /**
     * Warms the cache off-thread, then hands the data to {@code callback}.
     *
     * @param callback run on the async thread once the data is available; it
     *                 must hop to the right region thread before touching any
     *                 entity or world state
     */
    public void loadAsync(UUID uuid, @Nullable Consumer<ChestData> callback) {
        this.plugin.getServer().getAsyncScheduler().runNow(this.plugin, task -> {
            ChestData data = this.cache.computeIfAbsent(uuid, this::read);
            if (callback != null) {
                callback.accept(data);
            }
        });
    }

    /** Writes a single player's data off-thread if it changed. */
    public void saveAsync(UUID uuid) {
        ChestData data = this.cache.get(uuid);
        if (data == null || !data.dirty()) {
            return;
        }
        this.plugin.getServer().getAsyncScheduler().runNow(this.plugin, task -> write(data));
    }

    /**
     * Saves then forgets a player - used on quit to keep memory flat. The entry
     * is dropped only after the write finishes, so a fast reconnect can never
     * read a half-written file.
     */
    public void unloadAsync(UUID uuid) {
        ChestData data = this.cache.get(uuid);
        if (data == null) {
            return;
        }
        this.plugin.getServer().getAsyncScheduler().runNow(this.plugin, task -> {
            if (data.dirty()) {
                write(data);
            }
            this.cache.remove(uuid, data);
        });
    }

    /** Background autosave: writes every dirty entry off-thread. */
    public void flushDirtyAsync() {
        boolean any = false;
        for (ChestData data : this.cache.values()) {
            if (data.dirty()) {
                any = true;
                break;
            }
        }
        if (!any) {
            return;
        }
        this.plugin.getServer().getAsyncScheduler().runNow(this.plugin, task -> {
            for (ChestData data : this.cache.values()) {
                if (data.dirty()) {
                    write(data);
                }
            }
        });
    }

    /** Shutdown path - writes everything on the calling thread. */
    public void flushAllBlocking() {
        for (ChestData data : this.cache.values()) {
            if (data.dirty()) {
                write(data);
            }
        }
        this.cache.clear();
    }

    // ------------------------------------------------------------------ disk

    private File fileFor(UUID uuid) {
        return new File(this.dataFolder, uuid + ".yml");
    }

    private ChestData read(UUID uuid) {
        ChestData data = new ChestData(uuid);
        File file = fileFor(uuid);
        if (!file.isFile()) {
            return data;
        }

        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ItemStack[] extra = data.extra();
        for (int i = 0; i < ChestData.EXTRA_SLOTS; i++) {
            extra[i] = decode(yaml.getString("extra." + i), uuid, "extra slot " + i);
        }

        if (yaml.isConfigurationSection("pending-base")) {
            ItemStack[] pending = new ItemStack[ChestData.BASE_SLOTS];
            boolean anyPending = false;
            for (int i = 0; i < ChestData.BASE_SLOTS; i++) {
                pending[i] = decode(yaml.getString("pending-base." + i), uuid, "pending slot " + i);
                anyPending |= pending[i] != null;
            }
            if (anyPending) {
                data.pendingBase(pending);
            }
        }

        data.clearDirty();
        return data;
    }

    private void write(ChestData data) {
        // Clear the flag first: a concurrent edit during the write will simply
        // re-dirty the entry and get picked up by the next save, which is much
        // better than clearing afterwards and losing that edit.
        data.clearDirty();

        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("version", FORMAT_VERSION);

        ItemStack[] extra = data.extra();
        for (int i = 0; i < ChestData.EXTRA_SLOTS; i++) {
            String encoded = encode(extra[i]);
            if (encoded != null) {
                yaml.set("extra." + i, encoded);
            }
        }

        ItemStack[] pending = data.pendingBase();
        if (pending != null) {
            for (int i = 0; i < Math.min(pending.length, ChestData.BASE_SLOTS); i++) {
                String encoded = encode(pending[i]);
                if (encoded != null) {
                    yaml.set("pending-base." + i, encoded);
                }
            }
            // Persist the marker even when every pending slot is empty, so an
            // "I emptied my chest then logged out" state is restored faithfully.
            if (!yaml.isConfigurationSection("pending-base")) {
                yaml.createSection("pending-base");
            }
        }

        File file = fileFor(data.owner());
        try {
            yaml.save(file);
        } catch (IOException exception) {
            data.markDirty();
            this.plugin.getLogger().log(Level.SEVERE, "Failed to save ender chest data for " + data.owner(), exception);
        }
    }

    private @Nullable String encode(@Nullable ItemStack stack) {
        if (ChestData.isEmpty(stack)) {
            return null;
        }
        return Base64.getEncoder().encodeToString(stack.serializeAsBytes());
    }

    private @Nullable ItemStack decode(@Nullable String encoded, UUID uuid, String what) {
        if (encoded == null || encoded.isEmpty()) {
            return null;
        }
        try {
            ItemStack stack = ItemStack.deserializeBytes(Base64.getDecoder().decode(encoded));
            return ChestData.isEmpty(stack) ? null : stack;
        } catch (RuntimeException exception) {
            this.plugin.getLogger().log(Level.WARNING,
                    "Dropping unreadable " + what + " for " + uuid + " - the item data could not be parsed.", exception);
            return null;
        }
    }
}
