package com.lcxws.territory;

import org.bukkit.Location;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 一个领地 = 同一主人在同一世界内相互连通的一组区块（整高，全 Y 范围）。
 * 权限三级：黑名单（禁入禁交互）> 白名单（完全信任）> 普通访客（只能看）。
 */
public class Territory {

    private final UUID id;
    private final UUID owner;
    private final String world;
    private final Set<Long> chunks = new HashSet<>();
    private final Set<UUID> whitelist = new HashSet<>();
    private final Set<UUID> blacklist = new HashSet<>();
    private final Set<Module> purchased = EnumSet.noneOf(Module.class);
    private final Set<Module> enabled = EnumSet.noneOf(Module.class);
    /** 交互链接：源方块可以在领地外，目标方块必须在本领地内 */
    private final List<InteractionLink> links = new ArrayList<>();
    /** 分级进入留言：白名单 / 普通访客 / 黑名单（未设置的等级回退到默认提示） */
    private final Map<GreetingTier, String> greetings = new EnumMap<>(GreetingTier.class);
    /** 单方块交互权限：方块坐标 -> 规则（按插入顺序展示） */
    private final Map<BlockKey, BlockRule> blockRules = new LinkedHashMap<>();
    private Location tpPoint;
    private long created;

    public Territory(UUID id, UUID owner, String world) {
        this.id = id;
        this.owner = owner;
        this.world = world;
        this.created = System.currentTimeMillis();
    }

    public UUID getId() {
        return id;
    }

    public UUID getOwner() {
        return owner;
    }

    public String getWorld() {
        return world;
    }

    public Set<Long> getChunks() {
        return chunks;
    }

    public Set<UUID> getWhitelist() {
        return whitelist;
    }

    public Set<UUID> getBlacklist() {
        return blacklist;
    }

    public Set<Module> getPurchased() {
        return purchased;
    }

    public Set<Module> getEnabled() {
        return enabled;
    }

    public List<InteractionLink> getLinks() {
        return links;
    }

    /* ---------------- 分级进入留言 ---------------- */

    public Map<GreetingTier, String> getGreetings() {
        return greetings;
    }

    /** 该等级的留言；未设置返回 null */
    public String getGreeting(GreetingTier tier) {
        return tier != null ? greetings.get(tier) : null;
    }

    public boolean hasGreeting(GreetingTier tier) {
        return getGreeting(tier) != null;
    }

    /** 设置留言；传 null 或空白表示清除（恢复默认提示） */
    public void setGreeting(GreetingTier tier, String text) {
        if (tier == null) return;
        if (text == null || text.trim().isEmpty()) {
            greetings.remove(tier);
        } else {
            greetings.put(tier, text.trim());
        }
    }

    /* ---------------- 单方块交互权限 ---------------- */

    public Map<BlockKey, BlockRule> getBlockRules() {
        return blockRules;
    }

    /** 该方块在本领地的交互权限；没有单独设置返回 null（走领地默认规则） */
    public BlockRule getBlockRule(BlockKey key) {
        return key != null ? blockRules.get(key) : null;
    }

    public void putBlockRule(BlockRule rule) {
        if (rule == null || rule.getBlock() == null) return;
        rule.setTerritoryId(id);
        blockRules.put(rule.getBlock(), rule);
    }

    public BlockRule removeBlockRule(BlockKey key) {
        return key != null ? blockRules.remove(key) : null;
    }

    public Location getTpPoint() {
        return tpPoint;
    }

    public void setTpPoint(Location tpPoint) {
        this.tpPoint = tpPoint != null ? tpPoint.clone() : null;
    }

    public boolean hasTp() {
        return tpPoint != null;
    }

    public long getCreated() {
        return created;
    }

    public void setCreated(long created) {
        this.created = created;
    }

    public boolean isOwner(UUID uuid) {
        return owner.equals(uuid);
    }

    public boolean isBlacklisted(UUID uuid) {
        return blacklist.contains(uuid);
    }

    /** 白名单成员（黑名单优先，被拉黑即使仍在白名单也不算信任） */
    public boolean isTrusted(UUID uuid) {
        return isOwner(uuid) || (whitelist.contains(uuid) && !blacklist.contains(uuid));
    }

    public boolean moduleEnabled(Module m) {
        return purchased.contains(m) && enabled.contains(m);
    }
}
