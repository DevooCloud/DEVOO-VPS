package mc.poormc.poorechest;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;

import java.util.ArrayList;
import java.util.List;

/**
 * Thin MiniMessage wrapper over the {@code messages:} block of config.yml.
 *
 * @author PoorMC
 */
public final class Messages {

    private final PoorEChest plugin;
    private final MiniMessage mini = MiniMessage.miniMessage();

    private Component prefix = Component.empty();

    public Messages(PoorEChest plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        this.prefix = this.mini.deserialize(this.plugin.getConfig().getString("messages.prefix", ""));
    }

    /** Renders a message key with the given placeholders, without the prefix. */
    public Component raw(String key, TagResolver... placeholders) {
        String value = this.plugin.getConfig().getString("messages." + key);
        if (value == null || value.isEmpty()) {
            return Component.empty();
        }
        return this.mini.deserialize(value, placeholders);
    }

    /** Renders a message key with the prefix in front. */
    public Component prefixed(String key, TagResolver... placeholders) {
        Component body = raw(key, placeholders);
        if (body.equals(Component.empty())) {
            return body;
        }
        return this.prefix.append(body);
    }

    /** Sends a prefixed message, silently skipping keys that are blank. */
    public void send(CommandSender to, String key, TagResolver... placeholders) {
        Component message = prefixed(key, placeholders);
        if (!message.equals(Component.empty())) {
            to.sendMessage(message);
        }
    }

    public List<Component> list(String key) {
        List<Component> out = new ArrayList<>();
        for (String line : this.plugin.getConfig().getStringList("messages." + key)) {
            out.add(this.mini.deserialize(line));
        }
        return out;
    }

    public static TagResolver placeholder(String name, String value) {
        return Placeholder.unparsed(name, value);
    }

    public static TagResolver placeholder(String name, int value) {
        return Placeholder.unparsed(name, Integer.toString(value));
    }
}
