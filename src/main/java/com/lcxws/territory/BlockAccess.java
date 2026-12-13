package com.lcxws.territory;

import org.bukkit.Material;

import java.util.UUID;

/**
 * 单个交互方块的权限等级：在领地的“默认保护”之上，让领主针对某一个方块放行或收紧。
 *
 * <p>黑名单优先级最高：无论方块权限是什么，黑名单成员都不能使用。
 */
public enum BlockAccess {

    /** 只有领主本人可以交互（连白名单成员也不行） */
    OWNER("仅领主", "§c", Material.NETHERITE_INGOT, "只有领主本人可以使用这个方块"),
    /** 领主与白名单成员可以交互（等同领地默认行为） */
    TRUSTED("白名单", "§e", Material.IRON_INGOT, "领主与白名单成员可以使用"),
    /** 除黑名单外所有人都可以交互（公开按钮/公共门等） */
    PUBLIC("所有人", "§a", Material.GOLD_INGOT, "除黑名单外任何人都可以使用");

    /** 中文显示名 */
    public final String display;
    /** 统一配色（§ 颜色码） */
    public final String color;
    /** GUI 图标 */
    public final Material icon;
    /** 一句话说明 */
    public final String desc;

    BlockAccess(String display, String color, Material icon, String desc) {
        this.display = display;
        this.color = color;
        this.icon = icon;
        this.desc = desc;
    }

    /** 该等级下这个玩家能否交互（黑名单永远拒绝） */
    public boolean allows(Territory territory, UUID player) {
        if (territory == null || player == null) return false;
        if (territory.isBlacklisted(player)) return false;
        return switch (this) {
            case OWNER -> territory.isOwner(player);
            case TRUSTED -> territory.isTrusted(player);
            case PUBLIC -> true;
        };
    }

    /** 循环切换：仅领主 → 白名单 → 所有人 → 仅领主 */
    public BlockAccess next() {
        return switch (this) {
            case OWNER -> TRUSTED;
            case TRUSTED -> PUBLIC;
            case PUBLIC -> OWNER;
        };
    }

    /** 解析：支持 owner/trusted/public 与中文含义别名 */
    public static BlockAccess byName(String name) {
        if (name == null) return null;
        String key = name.trim().toLowerCase();
        return switch (key) {
            case "owner", "self", "private", "仅领主", "领主", "自己" -> OWNER;
            case "trusted", "trust", "white", "whitelist", "白名单" -> TRUSTED;
            case "public", "all", "visitor", "everyone", "所有人", "公开", "访客" -> PUBLIC;
            default -> null;
        };
    }

    public static BlockAccess byDisplay(String display) {
        for (BlockAccess access : values()) {
            if (access.display.equals(display)) return access;
        }
        return null;
    }
}
