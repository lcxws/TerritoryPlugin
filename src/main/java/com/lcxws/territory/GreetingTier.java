package com.lcxws.territory;

import org.bukkit.Material;

/**
 * 进入留言的等级：领地主人可以给不同身份的人写不同的“进入留言”。
 *
 * <p>留言在玩家跨入领地时发送；黑名单玩家无法真正进入，因此黑名单留言是
 * “尝试进入被拦截时”看到的内容。领主本人不会看到自己的进入留言。
 */
public enum GreetingTier {

    /** 白名单成员（完全信任的玩家） */
    TRUSTED("白名单", "§a", Material.LIME_DYE, "白名单成员进入领地时看到"),
    /** 普通访客（未受信任、也未拉黑的玩家） */
    VISITOR("普通访客", "§e", Material.GRAY_DYE, "普通访客进入领地时看到"),
    /** 黑名单成员（禁止进入的玩家） */
    BLACKLIST("黑名单", "§c", Material.RED_DYE, "黑名单玩家尝试进入被拦下时看到");

    /** 中文显示名 */
    public final String display;
    /** 统一配色（§ 颜色码） */
    public final String color;
    /** GUI 图标 */
    public final Material icon;
    /** 一句话说明 */
    public final String desc;

    GreetingTier(String display, String color, Material icon, String desc) {
        this.display = display;
        this.color = color;
        this.icon = icon;
        this.desc = desc;
    }

    /** 命令/GUI 中按显示名查找（支持中文与英文别名） */
    public static GreetingTier byDisplay(String display) {
        for (GreetingTier tier : values()) {
            if (tier.display.equals(display)) return tier;
        }
        return null;
    }

    /**
     * 解析等级：支持 trusted / visitor / blacklist 以及常见别名。
     *
     * @return 无法识别返回 null
     */
    public static GreetingTier byName(String name) {
        if (name == null) return null;
        String key = name.trim().toLowerCase();
        return switch (key) {
            case "trusted", "trust", "white", "whitelist", "白名单" -> TRUSTED;
            case "visitor", "guest", "normal", "public", "visitors", "普通访客", "访客" -> VISITOR;
            case "blacklist", "black", "banned", "ban", "黑名单" -> BLACKLIST;
            default -> null;
        };
    }
}
