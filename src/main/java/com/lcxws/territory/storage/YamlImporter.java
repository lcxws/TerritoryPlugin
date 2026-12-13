package com.lcxws.territory.storage;

import com.lcxws.territory.BlockAccess;
import com.lcxws.territory.BlockKey;
import com.lcxws.territory.BlockRule;
import com.lcxws.territory.GreetingTier;
import com.lcxws.territory.InteractionLink;
import com.lcxws.territory.Module;
import com.lcxws.territory.Territory;
import com.lcxws.territory.TerritoryPlugin;
import com.lcxws.territory.VisitorMessage;
import com.lcxws.territory.manager.TerritoryManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 旧版（1.x YAML 分支）数据导入：仅当数据库为空且检测到 territories.yml 时使用一次。
 * 会一并导入 1.7/1.8 新增的交互链接、分级进入留言、单方块交互权限与留言箱。
 * 原文件不会被删除或改名，确认导入无误后可手动清理。
 */
public final class YamlImporter {

    private YamlImporter() {
    }

    /** 从 territories.yml 读取领地、名字缓存与留言箱，返回成功导入的领地数量 */
    public static int importFrom(TerritoryPlugin plugin, File file, List<Territory> out,
                                 Map<UUID, String> names, Map<UUID, List<VisitorMessage>> mailboxesOut) {
        if (!file.exists()) return 0;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);

        ConfigurationSection namesSec = yaml.getConfigurationSection("names");
        if (namesSec != null) {
            for (String key : namesSec.getKeys(false)) {
                try {
                    names.putIfAbsent(UUID.fromString(key), namesSec.getString(key));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }

        ConfigurationSection secs = yaml.getConfigurationSection("territories");
        if (secs == null) return 0;
        int count = 0;
        for (String key : secs.getKeys(false)) {
            UUID id;
            try {
                id = UUID.fromString(key);
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("跳过非法领地ID: " + key);
                continue;
            }
            String ownerStr = secs.getString(key + ".owner");
            String world = secs.getString(key + ".world");
            if (ownerStr == null || world == null) continue;
            Territory t;
            try {
                t = new Territory(id, UUID.fromString(ownerStr), world);
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("跳过非法领地数据: " + key);
                continue;
            }
            t.setCreated(secs.getLong(key + ".created", System.currentTimeMillis()));
            for (String c : secs.getStringList(key + ".chunks")) {
                String[] parts = c.split(":");
                if (parts.length == 2) {
                    try {
                        t.getChunks().add(TerritoryManager.pack(Integer.parseInt(parts[0]),
                                Integer.parseInt(parts[1])));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            if (t.getChunks().isEmpty()) {
                plugin.getLogger().warning("领地 " + key + " 没有区块，跳过。");
                continue;
            }
            for (String u : secs.getStringList(key + ".whitelist")) {
                try {
                    t.getWhitelist().add(UUID.fromString(u));
                } catch (IllegalArgumentException ignored) {
                }
            }
            for (String u : secs.getStringList(key + ".blacklist")) {
                try {
                    t.getBlacklist().add(UUID.fromString(u));
                } catch (IllegalArgumentException ignored) {
                }
            }
            for (String m : secs.getStringList(key + ".purchased")) {
                try {
                    t.getPurchased().add(Module.valueOf(m));
                } catch (IllegalArgumentException ignored) {
                }
            }
            for (String m : secs.getStringList(key + ".enabled")) {
                try {
                    t.getEnabled().add(Module.valueOf(m));
                } catch (IllegalArgumentException ignored) {
                }
            }
            // 分级进入留言
            ConfigurationSection greetSec = secs.getConfigurationSection(key + ".greetings");
            if (greetSec != null) {
                for (GreetingTier tier : GreetingTier.values()) {
                    String text = greetSec.getString(tier.name());
                    if (text != null && !text.trim().isEmpty()) {
                        t.setGreeting(tier, text);
                    }
                }
            }
            // 交互链接
            for (Map<?, ?> raw : secs.getMapList(key + ".links")) {
                BlockKey source = BlockKey.parse(asString(raw.get("source")));
                BlockKey target = BlockKey.parse(asString(raw.get("target")));
                if (source == null || target == null) continue;
                if (!world.equals(source.getWorld()) || !world.equals(target.getWorld())) continue;
                if (!t.getChunks().contains(TerritoryManager.pack(target.getChunkX(), target.getChunkZ()))) continue;
                UUID linkId = parseUuid(asString(raw.get("id")));
                if (linkId == null) linkId = UUID.randomUUID();
                InteractionLink.Mode mode = InteractionLink.Mode.byName(asString(raw.get("mode")));
                int autoClose = asInt(raw.get("auto-close"), 0);
                boolean enabled = asBoolean(raw.get("enabled"), true);
                long created = asLong(raw.get("created"), System.currentTimeMillis());
                t.getLinks().add(new InteractionLink(linkId, id, source, target,
                        mode, autoClose, enabled, created));
            }
            // 单方块交互权限
            for (Map<?, ?> raw : secs.getMapList(key + ".block-rules")) {
                BlockKey block = BlockKey.parse(asString(raw.get("block")));
                if (block == null || !world.equals(block.getWorld())) continue;
                if (!t.getChunks().contains(TerritoryManager.pack(block.getChunkX(), block.getChunkZ()))) continue;
                UUID ruleId = parseUuid(asString(raw.get("id")));
                if (ruleId == null) ruleId = UUID.randomUUID();
                BlockAccess access = BlockAccess.byName(asString(raw.get("access")));
                long created = asLong(raw.get("created"), System.currentTimeMillis());
                t.getBlockRules().put(block, new BlockRule(ruleId, id, block, access, created));
            }
            String tp = secs.getString(key + ".tp");
            if (tp != null) {
                String[] p = tp.split(",");
                if (p.length == 5) {
                    try {
                        World w = Bukkit.getWorld(world);
                        if (w != null) {
                            t.setTpPoint(new Location(w, Double.parseDouble(p[0]), Double.parseDouble(p[1]),
                                    Double.parseDouble(p[2]), Float.parseFloat(p[3]), Float.parseFloat(p[4])));
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            out.add(t);
            count++;
        }

        // 访客留言箱（存在主人名下）
        ConfigurationSection mailSec = yaml.getConfigurationSection("mailboxes");
        if (mailSec != null) {
            int maxMail = plugin.getConfig().getInt("mailbox.max-per-owner", 50);
            for (String ownerKey : mailSec.getKeys(false)) {
                UUID owner = parseUuid(ownerKey);
                if (owner == null) continue;
                List<VisitorMessage> list = new ArrayList<>();
                for (Map<?, ?> raw : mailSec.getMapList(ownerKey)) {
                    UUID sender = parseUuid(asString(raw.get("sender")));
                    String text = asString(raw.get("text"));
                    if (sender == null || text == null || text.isEmpty()) continue;
                    UUID messageId = parseUuid(asString(raw.get("id")));
                    if (messageId == null) messageId = UUID.randomUUID();
                    String senderName = asString(raw.get("sender-name"));
                    if (senderName == null) senderName = names.getOrDefault(sender, "未知");
                    String world = asString(raw.get("world"));
                    if (world == null) world = "?";
                    list.add(new VisitorMessage(messageId, sender, senderName, text,
                            asLong(raw.get("created"), System.currentTimeMillis()),
                            asBoolean(raw.get("read"), false),
                            parseUuid(asString(raw.get("territory"))), world,
                            asInt(raw.get("x"), 0), asInt(raw.get("y"), 0), asInt(raw.get("z"), 0)));
                }
                if (list.isEmpty()) continue;
                list.sort(Comparator.comparingLong(VisitorMessage::getCreatedAt));
                if (maxMail > 0 && list.size() > maxMail) {
                    list = new ArrayList<>(list.subList(list.size() - maxMail, list.size()));
                }
                mailboxesOut.put(owner, list);
            }
        }
        return count;
    }

    private static UUID parseUuid(String text) {
        if (text == null) return null;
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String asString(Object value) {
        return value != null ? value.toString() : null;
    }

    private static int asInt(Object value, int def) {
        if (value instanceof Number n) return n.intValue();
        if (value != null) {
            try {
                return Integer.parseInt(value.toString());
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    private static long asLong(Object value, long def) {
        if (value instanceof Number n) return n.longValue();
        if (value != null) {
            try {
                return Long.parseLong(value.toString());
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    private static boolean asBoolean(Object value, boolean def) {
        if (value instanceof Boolean b) return b;
        if (value != null) {
            String s = value.toString();
            if (s.equalsIgnoreCase("true")) return true;
            if (s.equalsIgnoreCase("false")) return false;
        }
        return def;
    }
}
