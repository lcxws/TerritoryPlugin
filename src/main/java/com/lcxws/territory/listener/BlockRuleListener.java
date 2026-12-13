package com.lcxws.territory.listener;

import com.lcxws.territory.BlockAccess;
import com.lcxws.territory.BlockKey;
import com.lcxws.territory.BlockRule;
import com.lcxws.territory.Territory;
import com.lcxws.territory.TerritoryPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 单方块交互权限的“选方块”监听器（与交互链接同一套两步选择体验）：
 * 领主在 GUI/命令里选定权限等级后，右键自己领地内任意可交互方块即可生效。
 *
 * <p>选择期间在 LOWEST 取消右键，避免误开箱子/门；方块被破坏时自动清理对应规则。
 */
public class BlockRuleListener implements Listener {

    private static final long SELECTION_TIMEOUT_MS = 60_000L;

    private final TerritoryPlugin plugin;
    /** 玩家 -> 正在进行的方块选择 */
    private final Map<UUID, Pending> pending = new HashMap<>();

    public BlockRuleListener(TerritoryPlugin plugin) {
        this.plugin = plugin;
    }

    private static final class Pending {
        final BlockAccess access;
        final boolean fromGui;
        final UUID territoryId;
        long expiresAt;
        BukkitTask timeout;

        Pending(BlockAccess access, boolean fromGui, UUID territoryId) {
            this.access = access;
            this.fromGui = fromGui;
            this.territoryId = territoryId;
        }
    }

    /* ========================= 选择方块 ========================= */

    /**
     * 进入选方块模式：右键自己领地内的可交互方块即可设置权限。
     *
     * @param fromGui 完成后是否自动重新打开方块权限列表
     */
    public boolean beginSelection(Player p, BlockAccess access, boolean fromGui) {
        if (!plugin.getConfig().getBoolean("block-rules.enabled", true)) {
            plugin.getMessages().send(p, "block-disabled");
            return false;
        }
        if (!p.hasPermission("territory.command.block")) {
            plugin.getMessages().send(p, "no-permission");
            return false;
        }
        Territory here = plugin.getTerritories().getAt(p.getLocation());
        if (here == null || !here.isOwner(p.getUniqueId())) {
            plugin.getMessages().send(p, "block-need-own-territory");
            return false;
        }
        int max = plugin.getConfig().getInt("block-rules.max-per-territory", 16);
        if (max >= 0 && plugin.getTerritories().blockRuleCount(here) >= max) {
            plugin.getMessages().send(p, "block-limit", "%max%", String.valueOf(max));
            return false;
        }

        cancelSelection(p, false);
        // 两种“选方块”模式互斥：开始设置方块权限时取消可能存在的链接绑定
        LinkListener linkListener = plugin.getLinkListener();
        if (linkListener != null) linkListener.cancelSelection(p, false);
        Pending pend = new Pending(access, fromGui, here.getId());
        pending.put(p.getUniqueId(), pend);
        scheduleTimeout(p, pend);
        plugin.getMessages().send(p, "block-select-prompt", "%access%", access.display);
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
        return true;
    }

    public void cancelSelection(Player p, boolean notify) {
        Pending pend = pending.remove(p.getUniqueId());
        if (pend != null && pend.timeout != null) pend.timeout.cancel();
        if (notify) plugin.getMessages().send(p, "block-cancelled");
    }

    public boolean isSelecting(Player p) {
        return pending.containsKey(p.getUniqueId());
    }

    private void scheduleTimeout(Player p, Pending pend) {
        if (pend.timeout != null) pend.timeout.cancel();
        pend.expiresAt = System.currentTimeMillis() + SELECTION_TIMEOUT_MS;
        pend.timeout = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Pending current = pending.get(p.getUniqueId());
            if (current == pend) {
                pending.remove(p.getUniqueId());
                if (p.isOnline()) plugin.getMessages().send(p, "block-timeout");
            }
        }, SELECTION_TIMEOUT_MS / 50L);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSelectInteract(PlayerInteractEvent event) {
        Pending pend = pending.get(event.getPlayer().getUniqueId());
        if (pend == null) return;
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;

        // 选择期间连副手交互也取消，避免误开容器
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.OFF_HAND) return;

        Player p = event.getPlayer();
        Block block = event.getClickedBlock();
        if (block == null) return;

        if (p.isSneaking()) {
            cancelSelection(p, true);
            return;
        }
        if (System.currentTimeMillis() > pend.expiresAt) {
            cancelSelection(p, false);
            plugin.getMessages().send(p, "block-timeout");
            return;
        }
        applyRule(p, pend, block);
    }

    private void applyRule(Player p, Pending pend, Block block) {
        Territory t = plugin.getTerritories().getAt(block.getLocation());
        if (t == null || !t.isOwner(p.getUniqueId()) || !t.getId().equals(pend.territoryId)) {
            plugin.getMessages().send(p, "block-target-not-own");
            return;
        }
        if (!BlockRule.isInteractable(block)) {
            plugin.getMessages().send(p, "block-invalid");
            return;
        }
        int max = plugin.getConfig().getInt("block-rules.max-per-territory", 16);
        if (max >= 0 && plugin.getTerritories().blockRuleCount(t) >= max) {
            plugin.getMessages().send(p, "block-limit", "%max%", String.valueOf(max));
            return;
        }
        BlockKey key = BlockRule.keyOf(block);
        if (key == null) return;
        BlockRule rule = BlockRule.create(t.getId(), key, pend.access);
        if (!plugin.getTerritories().addBlockRule(t, rule)) {
            plugin.getMessages().send(p, "block-duplicate");
            return;
        }

        cancelSelection(p, false);
        plugin.getMessages().send(p, "block-created",
                "%block%", formatKey(key), "%access%", pend.access.display);
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.6f);
        if (pend.fromGui) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (p.isOnline()) plugin.getGui().openBlocks(p, t);
            });
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        cancelSelection(event.getPlayer(), false);
    }

    @EventHandler
    public void onChangedWorld(PlayerChangedWorldEvent event) {
        if (pending.containsKey(event.getPlayer().getUniqueId())) {
            cancelSelection(event.getPlayer(), false);
            plugin.getMessages().send(event.getPlayer(), "block-target-not-own");
        }
    }

    /* ========================= 方块被破坏：清理规则 ========================= */

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        // 门/床的上下两半、头尾两格使用同一个规范坐标，破坏任意一半都会清掉规则
        plugin.getTerritories().removeBlockRulesAt(BlockRule.keyOf(event.getBlock()));
    }

    private static String formatKey(BlockKey key) {
        return key.getWorld() + " " + key.getX() + "," + key.getY() + "," + key.getZ();
    }
}
