package com.lcxws.territory.manager;

import com.lcxws.territory.TerritoryPlugin;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;

/**
 * 消息工具：从 config.yml 的 messages 节读取，支持 & 颜色与 %key% 占位符。
 */
public class Messages {

    private final TerritoryPlugin plugin;

    public Messages(TerritoryPlugin plugin) {
        this.plugin = plugin;
    }

    public String raw(String key) {
        String msg = plugin.getConfig().getString("messages." + key);
        return msg != null ? msg : key;
    }

    public String format(String key, String... placeholders) {
        String msg = raw(key);
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            msg = msg.replace(placeholders[i], placeholders[i + 1]);
        }
        return ChatColor.translateAlternateColorCodes('&', msg);
    }

    public String prefixed(String key, String... placeholders) {
        String prefix = plugin.getConfig().getString("messages.prefix", "");
        return ChatColor.translateAlternateColorCodes('&', prefix) + format(key, placeholders);
    }

    public void send(CommandSender to, String key, String... placeholders) {
        to.sendMessage(prefixed(key, placeholders));
    }

    /**
     * 发送玩家自定义文本（如领地进入留言）：替换占位符、转换 & 颜色码，支持 \n 换行。
     * 每行都带插件前缀，避免多行留言只有第一行有格式。
     */
    public void sendText(CommandSender to, String template, String... placeholders) {
        if (to == null || template == null) return;
        String text = template;
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            text = text.replace(placeholders[i], placeholders[i + 1]);
        }
        String prefix = plugin.getConfig().getString("messages.prefix", "");
        String coloredPrefix = ChatColor.translateAlternateColorCodes('&', prefix);
        for (String line : text.split("\\\\n|\\r?\\n")) {
            if (line.isEmpty()) continue;
            to.sendMessage(coloredPrefix + ChatColor.translateAlternateColorCodes('&', line));
        }
    }

    /** 不带前缀的原始行（用于 help 列表等） */
    public void sendPlain(CommandSender to, String key) {
        to.sendMessage(format(key));
    }
}
