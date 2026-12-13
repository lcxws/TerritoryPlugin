package com.lcxws.territory.manager;

import com.lcxws.territory.TerritoryPlugin;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 聊天栏输入管理器：GUI 里需要输入文本（例如进入留言）时，先登记一个一次性回调，
 * 玩家在下一条聊天消息里输入内容，主线程执行回调。
 *
 * <p>输入期间聊天消息会被取消（不会公开广播），60 秒未输入自动过期。
 */
public class ChatInputManager implements Listener {

    /** 输入有效期（毫秒） */
    private static final long TIMEOUT_MS = 60_000L;

    /** 收到输入后的回调（在主线程执行） */
    public interface Handler {
        void accept(Player player, String message);
    }

    private static final class Pending {
        final Handler handler;
        final long expiresAt;
        BukkitTask timeout;

        Pending(Handler handler, long expiresAt) {
            this.handler = handler;
            this.expiresAt = expiresAt;
        }
    }

    private final TerritoryPlugin plugin;
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();

    public ChatInputManager(TerritoryPlugin plugin) {
        this.plugin = plugin;
    }

    /** 登记一次输入请求（会顶掉同一玩家上一条未完成的请求） */
    public void request(Player player, Handler handler) {
        if (player == null || handler == null) return;
        cancel(player);
        Pending pend = new Pending(handler, System.currentTimeMillis() + TIMEOUT_MS);
        pending.put(player.getUniqueId(), pend);
        pend.timeout = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (pending.remove(player.getUniqueId(), pend) && player.isOnline()) {
                plugin.getMessages().send(player, "input-timeout");
            }
        }, TIMEOUT_MS / 50L);
    }

    public boolean isWaiting(Player player) {
        return player != null && pending.containsKey(player.getUniqueId());
    }

    public void cancel(Player player) {
        if (player == null) return;
        Pending pend = pending.remove(player.getUniqueId());
        if (pend != null && pend.timeout != null) pend.timeout.cancel();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncPlayerChatEvent event) {
        Pending pend = pending.remove(event.getPlayer().getUniqueId());
        if (pend == null) return;
        event.setCancelled(true);
        if (pend.timeout != null) pend.timeout.cancel();
        Player player = event.getPlayer();
        String message = event.getMessage();
        if (System.currentTimeMillis() > pend.expiresAt) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) plugin.getMessages().send(player, "input-timeout");
            });
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) pend.handler.accept(player, message);
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        cancel(event.getPlayer());
    }
}
