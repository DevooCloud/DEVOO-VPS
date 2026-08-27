package mc.poormc.poorechest;

import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * PoorEChest - upgradeable ender chests, up to 54 slots.
 *
 * <p>Written for Folia (regionised multithreading). Nothing here touches the
 * legacy {@code BukkitScheduler}; every timed or off-thread piece of work goes
 * through the Folia scheduler API, which Paper also implements, so the same jar
 * runs on Paper and Folia alike.</p>
 *
 * @author PoorMC
 */
public final class PoorEChest extends JavaPlugin {

    private Messages messages;
    private DataStore store;
    private EChestManager manager;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        this.messages = new Messages(this);
        this.store = new DataStore(this);
        this.manager = new EChestManager(this, this.store, this.messages);

        getServer().getPluginManager().registerEvents(new EChestListener(this, this.manager, this.store), this);

        PluginCommand command = getCommand("poorechest");
        if (command != null) {
            EChestCommand executor = new EChestCommand(this, this.manager, this.messages);
            command.setExecutor(executor);
            command.setTabCompleter(executor);
        } else {
            getLogger().severe("Command 'poorechest' is missing from plugin.yml - commands are disabled.");
        }

        // /reload or a hot install: nobody will fire PlayerJoinEvent for players
        // who are already connected, so warm their data now.
        for (Player online : getServer().getOnlinePlayers()) {
            this.store.loadAsync(online.getUniqueId());
        }

        int autosaveMinutes = getConfig().getInt("autosave-minutes", 5);
        if (autosaveMinutes > 0) {
            long period = autosaveMinutes * 60L * 20L;
            getServer().getGlobalRegionScheduler().runAtFixedRate(this, task -> this.store.flushDirtyAsync(), period, period);
        }

        getLogger().info("PoorEChest enabled - max " + this.manager.maxRows() + " rows ("
                + (this.manager.maxRows() * 9) + " slots).");
    }

    @Override
    public void onDisable() {
        // Shutdown path: no scheduling is allowed here on Folia, so drain the
        // still-open views straight into memory and write everything out on
        // this thread.
        if (this.manager != null) {
            this.manager.drainOpenViewsOnShutdown();
        }
        if (this.store != null) {
            this.store.flushAllBlocking();
        }
        getLogger().info("PoorEChest disabled - all ender chests saved.");
    }

    @Override
    public void reloadConfig() {
        super.reloadConfig();
        if (this.messages != null) {
            this.messages.reload();
        }
        if (this.manager != null) {
            this.manager.reload();
        }
    }

    public Messages messages() {
        return this.messages;
    }

    public DataStore store() {
        return this.store;
    }

    public EChestManager manager() {
        return this.manager;
    }
}
