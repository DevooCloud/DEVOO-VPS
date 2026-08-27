package mc.poormc.poorechest;

import net.kyori.adventure.text.Component;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code /poorechest} (aliases {@code /pec}, {@code /echest}, {@code /ec}).
 *
 * <pre>
 *   /pec                  open your own ender chest
 *   /pec &lt;player&gt;         open an online player's ender chest
 *   /pec info [player]    show how many rows a chest has
 *   /pec reload           reload config.yml
 * </pre>
 *
 * @author PoorMC
 */
public final class EChestCommand implements CommandExecutor, TabCompleter {

    private final PoorEChest plugin;
    private final EChestManager manager;
    private final Messages messages;

    public EChestCommand(PoorEChest plugin, EChestManager manager, Messages messages) {
        this.plugin = plugin;
        this.manager = manager;
        this.messages = messages;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, String @NotNull [] args) {
        if (args.length == 0) {
            openSelf(sender);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "reload" -> {
                if (!sender.hasPermission("poorechest.reload")) {
                    this.messages.send(sender, "no-permission");
                    return true;
                }
                this.plugin.reloadConfig();
                this.messages.send(sender, "reloaded");
                return true;
            }
            case "help", "?" -> {
                sendHelp(sender);
                return true;
            }
            case "info" -> {
                info(sender, args.length > 1 ? args[1] : null);
                return true;
            }
            default -> {
                openOther(sender, args[0]);
                return true;
            }
        }
    }

    private void openSelf(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            this.messages.send(sender, "player-only");
            return;
        }
        if (!player.hasPermission(EChestManager.PERMISSION_USE)) {
            this.messages.send(player, "no-permission");
            return;
        }
        this.manager.open(player, player);
    }

    private void openOther(CommandSender sender, String targetName) {
        if (!(sender instanceof Player viewer)) {
            this.messages.send(sender, "player-only");
            return;
        }
        if (!viewer.hasPermission(EChestManager.PERMISSION_OTHERS)) {
            this.messages.send(viewer, "no-permission");
            return;
        }
        Player target = this.plugin.getServer().getPlayerExact(targetName);
        if (target == null || !target.isOnline()) {
            this.messages.send(viewer, "player-not-found", Messages.placeholder("name", targetName));
            return;
        }
        this.manager.open(viewer, target);
    }

    private void info(CommandSender sender, @Nullable String targetName) {
        if (!sender.hasPermission("poorechest.info")) {
            this.messages.send(sender, "no-permission");
            return;
        }

        if (targetName == null) {
            if (!(sender instanceof Player player)) {
                this.messages.send(sender, "player-only");
                return;
            }
            report(sender, player, true);
            return;
        }

        if (!sender.hasPermission(EChestManager.PERMISSION_OTHERS)) {
            this.messages.send(sender, "no-permission");
            return;
        }
        Player target = this.plugin.getServer().getPlayerExact(targetName);
        if (target == null || !target.isOnline()) {
            this.messages.send(sender, "player-not-found", Messages.placeholder("name", targetName));
            return;
        }
        // Permission lookups belong on the target's own thread under Folia,
        // and the reply belongs on the sender's.
        java.util.UUID targetId = target.getUniqueId();
        target.getScheduler().run(this.plugin, task -> {
            int rows = this.manager.resolveRows(target);
            String name = target.getName();
            if (sender instanceof Player viewer) {
                viewer.getScheduler().run(this.plugin,
                        back -> reportResolved(sender, targetId, name, rows, false), null);
            } else {
                reportResolved(sender, targetId, name, rows, false);
            }
        }, null);
    }

    private void report(CommandSender sender, Player player, boolean self) {
        reportResolved(sender, player.getUniqueId(), player.getName(), this.manager.resolveRows(player), self);
    }

    private void reportResolved(CommandSender sender, java.util.UUID uuid, String name, int rows, boolean self) {
        int slots = rows * 9;
        this.messages.send(sender, self ? "info-self" : "info-other",
                Messages.placeholder("owner", name),
                Messages.placeholder("rows", rows),
                Messages.placeholder("slots", slots));

        ChestData data = this.plugin.store().peek(uuid);
        if (data != null) {
            int locked = data.lockedStacks(slots);
            if (locked > 0) {
                this.messages.send(sender, "info-locked", Messages.placeholder("count", locked));
            }
        }
    }

    private void sendHelp(CommandSender sender) {
        Component header = this.messages.raw("help-header");
        if (!header.equals(Component.empty())) {
            sender.sendMessage(header);
        }
        for (Component line : this.messages.list("help-lines")) {
            sender.sendMessage(line);
        }
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                                @NotNull String label, String @NotNull [] args) {
        List<String> out = new ArrayList<>();

        if (args.length == 1) {
            String partial = args[0].toLowerCase(Locale.ROOT);
            if ("help".startsWith(partial)) {
                out.add("help");
            }
            if (sender.hasPermission("poorechest.info") && "info".startsWith(partial)) {
                out.add("info");
            }
            if (sender.hasPermission("poorechest.reload") && "reload".startsWith(partial)) {
                out.add("reload");
            }
            if (sender.hasPermission(EChestManager.PERMISSION_OTHERS)) {
                addPlayers(sender, partial, out);
            }
            return out;
        }

        if (args.length == 2 && args[0].equalsIgnoreCase("info")
                && sender.hasPermission(EChestManager.PERMISSION_OTHERS)) {
            addPlayers(sender, args[1].toLowerCase(Locale.ROOT), out);
            return out;
        }

        return out;
    }

    private void addPlayers(CommandSender sender, String partial, List<String> out) {
        for (Player online : this.plugin.getServer().getOnlinePlayers()) {
            if (sender instanceof Player player && !player.canSee(online)) {
                continue;
            }
            String name = online.getName();
            if (name.toLowerCase(Locale.ROOT).startsWith(partial)) {
                out.add(name);
            }
        }
    }
}
