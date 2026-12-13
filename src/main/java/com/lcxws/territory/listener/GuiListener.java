package com.lcxws.territory.listener;

import com.lcxws.territory.BlockAccess;
import com.lcxws.territory.BlockKey;
import com.lcxws.territory.BlockRule;
import com.lcxws.territory.GreetingTier;
import com.lcxws.territory.InteractionLink;
import com.lcxws.territory.Module;
import com.lcxws.territory.Territory;
import com.lcxws.territory.TerritoryPlugin;
import com.lcxws.territory.VisitorMessage;
import com.lcxws.territory.gui.Actions;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 全 GUI 化领地管理：
 * /res 或 /res gui 打开主菜单，圈地/放弃/保护模块/白名单/黑名单/传送点/传送/粒子全部点选。
 * 白/黑名单加人：点击"添加"打开玩家选择界面，直接点击玩家头像即可加入（在线玩家优先，其次为服务器已知玩家）。
 */
public class GuiListener implements Listener {

    public static final String MAIN_TITLE = "§8领地菜单";
    public static final String MODULES_TITLE = "§8领地保护设置";
    public static final String WHITELIST_TITLE = "§8白名单管理";
    public static final String BLACKLIST_TITLE = "§8黑名单管理";
    public static final String TP_TITLE = "§8领地传送";
    public static final String PICKER_WHITELIST_TITLE = "§8选择玩家（加入白名单）";
    public static final String PICKER_BLACKLIST_TITLE = "§8选择玩家（加入黑名单）";
    public static final String LINKS_TITLE = "§8交互链接";
    public static final String GREETINGS_TITLE = "§8进入留言";
    public static final String BLOCKS_TITLE = "§8方块交互权限";
    public static final String BLOCK_MODE_TITLE = "§8选择交互权限";
    public static final String MAILBOX_TITLE = "§8访客留言";

    private enum GuiType {MAIN, MODULES, WHITELIST, BLACKLIST, TPLIST, PICKER_W, PICKER_B, LINK,
        GREET, BLOCK, BLOCK_MODE, MAILBOX}

    /** 模块槽位：从第2行第1格起，按模块数量自动排布（45格界面最多容纳20个模块） */
    private static final List<Integer> MODULE_SLOTS = buildModuleSlots();
    private static final int MODULES_BACK_SLOT = 40;
    private static final int MODULES_CLOSE_SLOT = 44;

    /** 玩家选择界面：每页 36 个头像（槽位 9~44） */
    private static final int PICKER_PER_PAGE = 36;
    private static final int PICKER_BACK_SLOT = 0;
    private static final int PICKER_CLOSE_SLOT = 8;
    private static final int PICKER_PREV_SLOT = 45;
    private static final int PICKER_PAGE_SLOT = 49;
    private static final int PICKER_NEXT_SLOT = 53;

    /** 交互链接列表：每页 36 条（槽位 9~44） */
    private static final int LINK_PER_PAGE = 36;
    private static final int LINK_BACK_SLOT = 45;
    private static final int LINK_ADD_SLOT = 8;
    private static final int LINK_PREV_SLOT = 48;
    private static final int LINK_PAGE_SLOT = 49;
    private static final int LINK_NEXT_SLOT = 50;
    private static final int LINK_CLOSE_SLOT = 53;

    /** 方块交互权限列表：每页 36 条（槽位 9~44），翻页/返回布局与交互链接一致 */
    private static final int BLOCK_PER_PAGE = 36;
    private static final int BLOCK_BACK_SLOT = 45;
    private static final int BLOCK_ADD_SLOT = 8;
    private static final int BLOCK_PREV_SLOT = 48;
    private static final int BLOCK_PAGE_SLOT = 49;
    private static final int BLOCK_NEXT_SLOT = 50;
    private static final int BLOCK_CLOSE_SLOT = 53;

    /** 进入留言：三个等级的槽位 */
    private static final int[] GREETING_SLOTS = {11, 13, 15};
    private static final int GREETING_BACK_SLOT = 22;
    private static final int GREETING_CLOSE_SLOT = 26;

    /** 访客留言箱：每页 36 条（槽位 9~44），布局与交互链接一致 */
    private static final int MAIL_PER_PAGE = 36;
    private static final int MAIL_BACK_SLOT = 45;
    private static final int MAIL_READ_ALL_SLOT = 8;
    private static final int MAIL_PREV_SLOT = 48;
    private static final int MAIL_PAGE_SLOT = 49;
    private static final int MAIL_NEXT_SLOT = 50;
    private static final int MAIL_CLOSE_SLOT = 53;

    private static List<Integer> buildModuleSlots() {
        List<Integer> slots = new ArrayList<>();
        for (Module m : Module.values()) {
            slots.add(9 + m.ordinal());
        }
        return slots;
    }

    private static class GuiSession {
        final GuiType type;
        final UUID territoryId;
        final int page;

        GuiSession(GuiType type, UUID territoryId) {
            this(type, territoryId, 0);
        }

        GuiSession(GuiType type, UUID territoryId, int page) {
            this.type = type;
            this.territoryId = territoryId;
            this.page = page;
        }
    }

    private final TerritoryPlugin plugin;
    private final Map<UUID, GuiSession> sessions = new HashMap<>();

    public GuiListener(TerritoryPlugin plugin) {
        this.plugin = plugin;
    }

    /* ========================= 主菜单 ========================= */

    public void openMain(Player p) {
        sessions.put(p.getUniqueId(), new GuiSession(GuiType.MAIN, null));
        Inventory inv = Bukkit.createInventory(null, 27, MAIN_TITLE);
        ItemStack filler = item(Material.GRAY_STAINED_GLASS_PANE, " ", null);
        for (int i = 0; i < 27; i++) inv.setItem(i, filler);

        Territory here = plugin.getTerritories().getAt(p.getLocation());
        boolean owner = here != null && here.isOwner(p.getUniqueId());

        inv.setItem(4, buildInfoItem(p, here));
        inv.setItem(10, buildClaimItem(p, here));
        inv.setItem(11, owner
                ? item(Material.TNT, "§c放弃此区块",
                        Arrays.asList("§7放弃脚下区块", "§7退款: §6" + refundText(), "", "§e点击执行"))
                : item(Material.GRAY_DYE, "§8放弃此区块", List.of("§7需要站在自己的领地内")));
        inv.setItem(12, owner ? item(Material.SHIELD, "§6保护模块",
                        Arrays.asList("§7爆炸/生物/PvP/火焰", "§7每领地一次性购买，可随时开关", "", "§e点击打开"))
                : item(Material.GRAY_DYE, "§8保护模块", List.of("§7需要站在自己的领地内")));
        inv.setItem(13, owner ? item(Material.WRITABLE_BOOK, "§a白名单管理",
                        Arrays.asList("§7信任的玩家可完全使用领地", "", "§e点击打开"))
                : item(Material.GRAY_DYE, "§8白名单管理", List.of("§7需要站在自己的领地内")));
        inv.setItem(14, owner ? item(Material.RED_DYE, "§c黑名单管理",
                        Arrays.asList("§7黑名单玩家禁止进入领地", "", "§e点击打开"))
                : item(Material.GRAY_DYE, "§8黑名单管理", List.of("§7需要站在自己的领地内")));
        inv.setItem(15, owner ? item(Material.ENDER_PEARL, "§d设置传送点",
                        Arrays.asList("§7传送点设置为你当前所在位置", "", "§e点击执行"))
                : item(Material.GRAY_DYE, "§8设置传送点", List.of("§7需要站在自己的领地内")));
        inv.setItem(16, here != null ? item(Material.GLOWSTONE_DUST, "§b显示边界粒子",
                        Arrays.asList("§7显示当前领地边界 " + plugin.getConfig().getInt("view-particle-seconds", 30) + " 秒", "", "§e点击执行"))
                : item(Material.GRAY_DYE, "§8显示边界粒子", List.of("§7需要站在领地内")));
        boolean canGreet = owner && p.hasPermission("territory.command.greet");
        inv.setItem(17, canGreet ? item(Material.NAME_TAG, "§d进入留言",
                        Arrays.asList("§7给白名单 / 普通访客 / 黑名单", "§7分别设置进入时的留言", "", "§e点击打开"))
                : item(Material.GRAY_DYE, "§8进入留言",
                        List.of(owner ? "§7你没有 territory.command.greet 权限" : "§7需要站在自己的领地内")));
        boolean blockEnabled = plugin.getConfig().getBoolean("block-rules.enabled", true);
        boolean canBlock = owner && blockEnabled && p.hasPermission("territory.command.block");
        inv.setItem(18, canBlock ? item(Material.OAK_TRAPDOOR, "§6方块交互权限",
                        Arrays.asList("§7单独设置某个门/按钮/箱子的权限", "§7可选择：仅领主 / 白名单 / 所有人", "", "§e点击打开"))
                : item(Material.GRAY_DYE, "§8方块交互权限",
                        List.of(owner
                                ? (blockEnabled ? "§7你没有 territory.command.block 权限" : "§7已在配置中关闭")
                                : "§7需要站在自己的领地内")));
        boolean mailEnabled = plugin.getConfig().getBoolean("mailbox.enabled", true);
        boolean canMail = mailEnabled && p.hasPermission("territory.command.msg");
        if (owner) {
            int unread = plugin.getTerritories().unreadCount(p.getUniqueId());
            inv.setItem(19, canMail ? item(Material.FEATHER,
                            "§b访客留言" + (unread > 0 ? " §c(" + unread + ")" : ""),
                            Arrays.asList("§7查看访客留给你的留言", "§7未读: §f" + unread, "", "§e点击打开"))
                    : item(Material.GRAY_DYE, "§8访客留言",
                            List.of(mailEnabled ? "§7你没有 territory.command.msg 权限" : "§7已在配置中关闭")));
        } else if (here != null) {
            inv.setItem(19, canMail ? item(Material.PAPER, "§d给领主留言",
                            Arrays.asList("§7给 §f" + plugin.getTerritories().nameFor(here.getOwner()) + " §7留言",
                                    "§7命令: §f/res msg <留言>",
                                    "§7对方上线时会收到提醒", "", "§e点击查看命令提示"))
                    : item(Material.GRAY_DYE, "§8给领主留言",
                            List.of(mailEnabled ? "§7你没有 territory.command.msg 权限" : "§7已在配置中关闭")));
        } else {
            inv.setItem(19, item(Material.GRAY_DYE, "§8访客留言", List.of("§7需要站在领地内")));
        }
        inv.setItem(20, item(Material.COMPASS, "§a传送到领地",
                Arrays.asList("§7查看你可以传送的领地", "", "§e点击打开")));
        boolean linkEnabled = plugin.getConfig().getBoolean("link.enabled", true);
        boolean canLink = owner && linkEnabled && p.hasPermission("territory.command.link");
        inv.setItem(24, canLink ? item(Material.LEVER, "§b交互链接",
                        Arrays.asList("§7把领地外的按钮/拉杆", "§7绑定到领地内的门", "", "§e点击打开"))
                : item(Material.GRAY_DYE, "§8交互链接",
                        List.of(owner
                                ? (linkEnabled ? "§7你没有 territory.command.link 权限" : "§7已在配置中关闭")
                                : "§7需要站在自己的领地内")));
        inv.setItem(22, item(Material.BARRIER, "§c关闭", null));
        if (plugin.getTerritories().isAdmin(p)) {
            inv.setItem(26, item(Material.COMMAND_BLOCK, "§4超级管理",
                    List.of("§7点击查看管理命令")));
        }
        p.openInventory(inv);
    }

    private String refundText() {
        double price = plugin.getConfig().getDouble("chunk-price", 2500);
        double ratio = Math.max(0, Math.min(1, plugin.getConfig().getDouble("refund-ratio", 0.5)));
        return plugin.getEconomy().format(Math.round(price * ratio));
    }

    private ItemStack buildInfoItem(Player p, Territory here) {
        if (here == null) {
            return item(Material.PAPER, "§e当前区块: 无人认领",
                    Arrays.asList("§7站在想要的区块内点击", "§e购买此区块 §7即可圈地"));
        }
        if (here.isOwner(p.getUniqueId())) {
            return item(Material.BOOK, "§a你的领地", Arrays.asList(
                    "§7区块数: §f" + here.getChunks().size(),
                    "§7主人: §f你",
                    moduleSummary(here)));
        }
        String identity = here.isBlacklisted(p.getUniqueId()) ? "§c黑名单"
                : here.isTrusted(p.getUniqueId()) ? "§a白名单" : "§7访客";
        return item(Material.BOOK, "§e" + plugin.getTerritories().nameFor(here.getOwner()) + " 的领地",
                Arrays.asList(
                        "§7区块数: §f" + here.getChunks().size(),
                        "§7你的身份: " + identity,
                        moduleSummary(here)));
    }

    private String moduleSummary(Territory t) {
        if (t.getPurchased().isEmpty()) return "§7模块: §8未购买";
        StringBuilder sb = new StringBuilder("§7模块: ");
        for (Module m : Module.values()) {
            if (!t.getPurchased().contains(m)) continue;
            sb.append(t.getEnabled().contains(m) ? "§a" : "§7").append(m.display).append(" ");
        }
        return sb.toString().trim();
    }

    private ItemStack buildClaimItem(Player p, Territory here) {
        double price = plugin.getConfig().getDouble("chunk-price", 2500);
        if (here == null) {
            return item(Material.EMERALD_BLOCK, "§a购买此区块", Arrays.asList(
                    "§7价格: §6" + plugin.getEconomy().format(price),
                    "§7余额: §f" + plugin.getEconomy().format(plugin.getEconomy().balance(p)),
                    "", "§e点击购买，相邻区块自动合并"));
        }
        if (here.isOwner(p.getUniqueId())) {
            return item(Material.LIME_DYE, "§a已是你的领地", List.of("§7无需重复购买"));
        }
        return item(Material.RED_DYE, "§c已被占用",
                List.of("§7主人: §f" + plugin.getTerritories().nameFor(here.getOwner())));
    }

    /* ========================= 保护模块 GUI ========================= */

    public void openModules(Player p, Territory t) {
        sessions.put(p.getUniqueId(), new GuiSession(GuiType.MODULES, t.getId()));
        Inventory inv = Bukkit.createInventory(null, 45, MODULES_TITLE);
        ItemStack filler = item(Material.GRAY_STAINED_GLASS_PANE, " ", null);
        for (int i = 0; i < 45; i++) inv.setItem(i, filler);
        inv.setItem(4, buildInfoItem(p, t));
        for (int i = 0; i < Module.values().length; i++) {
            inv.setItem(MODULE_SLOTS.get(i), buildModuleItem(t, Module.values()[i]));
        }
        inv.setItem(MODULES_BACK_SLOT, item(Material.ARROW, "§e返回主菜单", null));
        inv.setItem(MODULES_CLOSE_SLOT, item(Material.BARRIER, "§c关闭", null));
        p.openInventory(inv);
    }

    private ItemStack buildModuleItem(Territory t, Module m) {
        double price = m.price(plugin);
        String status;
        List<String> lore = new ArrayList<>();
        lore.add("§7" + m.desc);
        lore.add("");
        if (t.getPurchased().contains(m)) {
            status = t.getEnabled().contains(m) ? "§a✔ 已开启" : "§e○ 已关闭";
            lore.add("§7点击切换开关（无需再次付费）");
        } else {
            status = "§c✘ 未购买";
            lore.add("§7点击购买: §6" + plugin.getEconomy().format(price) + "§7（每个领地一次性）");
        }
        lore.add(0, "§7状态: " + status);
        return item(m.icon, "§6" + m.display, lore);
    }

    /* ========================= 白名单 / 黑名单 GUI ========================= */

    public void openMembers(Player p, Territory t, boolean blacklist) {
        sessions.put(p.getUniqueId(), new GuiSession(blacklist ? GuiType.BLACKLIST : GuiType.WHITELIST, t.getId()));
        Inventory inv = Bukkit.createInventory(null, 36, blacklist ? BLACKLIST_TITLE : WHITELIST_TITLE);
        ItemStack filler = item(Material.GRAY_STAINED_GLASS_PANE, " ", null);
        for (int i = 0; i < 9; i++) inv.setItem(i, filler);

        inv.setItem(4, blacklist
                ? item(Material.RED_DYE, "§c➕ 添加黑名单",
                        Arrays.asList("§7点击打开玩家选择界面", "§7直接点击玩家头像即可加入"))
                : item(Material.LIME_DYE, "§a➕ 添加白名单",
                        Arrays.asList("§7点击打开玩家选择界面", "§7直接点击玩家头像即可加入")));
        inv.setItem(8, item(Material.ARROW, "§e返回主菜单", null));

        List<UUID> members = new ArrayList<>(blacklist ? t.getBlacklist() : t.getWhitelist());
        members.sort(Comparator.comparing(u -> plugin.getTerritories().nameFor(u), String.CASE_INSENSITIVE_ORDER));
        for (int i = 0; i < members.size() && 9 + i < 36; i++) {
            UUID u = members.get(i);
            inv.setItem(9 + i, buildHead(u, "§f" + plugin.getTerritories().nameFor(u),
                    List.of(blacklist ? "§c禁止进入领地" : "§a完全信任", "", "§e点击移除")));
        }
        p.openInventory(inv);
    }

    /* ========================= 玩家选择界面（点头像直接加入） ========================= */

    public void openPicker(Player p, Territory t, boolean blacklist, int page) {
        List<UUID> candidates = pickerCandidates(t, blacklist);
        int pages = Math.max(1, (candidates.size() + PICKER_PER_PAGE - 1) / PICKER_PER_PAGE);
        int safePage = Math.max(0, Math.min(page, pages - 1));

        sessions.put(p.getUniqueId(),
                new GuiSession(blacklist ? GuiType.PICKER_B : GuiType.PICKER_W, t.getId(), safePage));
        Inventory inv = Bukkit.createInventory(null, 54,
                blacklist ? PICKER_BLACKLIST_TITLE : PICKER_WHITELIST_TITLE);
        ItemStack filler = item(Material.GRAY_STAINED_GLASS_PANE, " ", null);
        for (int i = 0; i < 54; i++) inv.setItem(i, filler);

        inv.setItem(4, item(blacklist ? Material.RED_DYE : Material.LIME_DYE,
                blacklist ? "§c添加到黑名单" : "§a添加到白名单",
                Arrays.asList("§7领主: §f" + plugin.getTerritories().nameFor(t.getOwner()),
                        "§7点击下方头像直接加入",
                        "§8在线玩家优先，其次为服务器已知玩家",
                        "§7可添加人数: §f" + candidates.size(),
                        "",
                        "§7第 §f" + (safePage + 1) + " §7/ §f" + pages + " §7页")));
        inv.setItem(PICKER_BACK_SLOT, item(Material.ARROW, "§e返回名单", null));
        inv.setItem(PICKER_CLOSE_SLOT, item(Material.BARRIER, "§c关闭", null));

        if (candidates.isEmpty()) {
            inv.setItem(22, item(Material.BARRIER, "§c没有可添加的玩家", Arrays.asList(
                    "§7在线玩家与已知玩家都已在名单中",
                    "§8从未进过服的玩家请用命令",
                    "§8/res " + (blacklist ? "ban" : "trust") + " <玩家名>")));
        }

        int start = safePage * PICKER_PER_PAGE;
        for (int i = 0; i < PICKER_PER_PAGE; i++) {
            int index = start + i;
            if (index >= candidates.size()) break;
            UUID u = candidates.get(index);
            boolean online = Bukkit.getPlayer(u) != null;
            inv.setItem(9 + i, buildHead(u, "§f" + plugin.getTerritories().nameFor(u), Arrays.asList(
                    online ? "§a在线" : "§7离线",
                    "",
                    blacklist ? "§c点击加入黑名单" : "§a点击加入白名单")));
        }

        if (safePage > 0) inv.setItem(PICKER_PREV_SLOT, item(Material.ARROW, "§e上一页", null));
        inv.setItem(PICKER_PAGE_SLOT, item(Material.PAPER, "§7第 §f" + (safePage + 1) + " §7/ §f" + pages + " §7页", null));
        if (safePage + 1 < pages) inv.setItem(PICKER_NEXT_SLOT, item(Material.ARROW, "§e下一页", null));

        p.openInventory(inv);
    }

    /** 可添加的候选玩家：在线玩家优先，其次为服务器已知玩家（名字缓存，含离线） */
    private List<UUID> pickerCandidates(Territory t, boolean blacklist) {
        List<UUID> list = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        Set<UUID> taken = blacklist ? t.getBlacklist() : t.getWhitelist();

        for (Player online : Bukkit.getOnlinePlayers()) {
            UUID id = online.getUniqueId();
            if (id.equals(t.getOwner()) || taken.contains(id)) continue;
            if (!blacklist && t.getBlacklist().contains(id)) continue; // 已拉黑者不能加白名单
            if (seen.add(id)) list.add(id);
        }

        List<UUID> offline = new ArrayList<>();
        for (UUID id : plugin.getTerritories().knownPlayerIds()) {
            if (id.equals(t.getOwner()) || taken.contains(id)) continue;
            if (!blacklist && t.getBlacklist().contains(id)) continue;
            if (Bukkit.getPlayer(id) != null) continue; // 在线已列出
            offline.add(id);
        }
        offline.sort(Comparator.comparing(u -> plugin.getTerritories().nameFor(u), String.CASE_INSENSITIVE_ORDER));
        list.addAll(offline);
        return list;
    }

    /* ========================= 传送列表 GUI ========================= */

    public void openTpList(Player p) {
        sessions.put(p.getUniqueId(), new GuiSession(GuiType.TPLIST, null));
        List<Territory> accessible = plugin.getTerritories().tpAccessibleOf(p.getUniqueId());
        int size = Math.max(27, ((accessible.size() + 8) / 9 + 1) * 9);
        Inventory inv = Bukkit.createInventory(null, size, TP_TITLE);
        for (int i = 0; i < accessible.size(); i++) {
            Territory t = accessible.get(i);
            long[] c = Actions.centerChunk(t);
            List<String> lore = new ArrayList<>();
            lore.add("§7主人: §f" + plugin.getTerritories().nameFor(t.getOwner()));
            lore.add("§7区块数: §f" + t.getChunks().size());
            lore.add("§7中心: §f" + c[0] + ", " + c[1]);
            lore.add(t.hasTp() ? "§7传送点: §a已设置" : "§7传送点: §8未设置(传到中心地表)");
            lore.add("");
            lore.add("§e点击传送");
            inv.setItem(i, item(Material.COMPASS, "§f#" + (i + 1) + " " + plugin.getTerritories().nameFor(t.getOwner()) + " 的领地", lore));
        }
        inv.setItem(size - 1, item(Material.ARROW, "§e返回主菜单", null));
        p.openInventory(inv);
    }

    /* ========================= 交互链接 GUI ========================= */

    public void openLinks(Player p, Territory t) {
        openLinks(p, t, 0);
    }

    public void openLinks(Player p, Territory t, int page) {
        if (t == null) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        Territory current = plugin.getTerritories().get(t.getId());
        if (current == null) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        if (!current.isOwner(p.getUniqueId())) {
            plugin.getMessages().send(p, "not-owner");
            return;
        }
        if (!p.hasPermission("territory.command.link")) {
            plugin.getMessages().send(p, "no-permission");
            return;
        }

        List<InteractionLink> links = current.getLinks();
        int pages = Math.max(1, (links.size() + LINK_PER_PAGE - 1) / LINK_PER_PAGE);
        int safePage = Math.max(0, Math.min(page, pages - 1));
        sessions.put(p.getUniqueId(), new GuiSession(GuiType.LINK, current.getId(), safePage));

        Inventory inv = Bukkit.createInventory(null, 54, LINKS_TITLE);
        ItemStack filler = item(Material.GRAY_STAINED_GLASS_PANE, " ", null);
        for (int i = 0; i < 54; i++) inv.setItem(i, filler);

        int max = plugin.getConfig().getInt("link.max-per-territory", 8);
        inv.setItem(4, item(Material.LEVER, "§b交互链接", Arrays.asList(
                "§7用领地外的按钮/拉杆控制领地内的门",
                "§7链接数: §f" + links.size() + " §7/ §f" + (max < 0 ? "不限" : max),
                "§7第 §f" + (safePage + 1) + " §7/ §f" + pages + " §7页",
                "",
                "§7按钮：自动关门模式下按一次开门并重新计时",
                "§7拉杆：门状态跟随拉杆开关")));
        inv.setItem(LINK_ADD_SLOT, item(Material.LIME_DYE, "§a➕ 新建绑定", Arrays.asList(
                "§7右键领地外的按钮/拉杆",
                "§7再右键领地内的门/活板门/栅栏门",
                "§7潜行右键可取消")));
        inv.setItem(LINK_BACK_SLOT, item(Material.ARROW, "§e返回主菜单", null));
        inv.setItem(LINK_CLOSE_SLOT, item(Material.BARRIER, "§c关闭", null));

        if (links.isEmpty()) {
            inv.setItem(22, item(Material.BARRIER, "§c还没有交互链接", Arrays.asList(
                    "§7点击上方绿色按钮开始绑定",
                    "§7源方块可以放在领地外")));
        }

        int start = safePage * LINK_PER_PAGE;
        for (int i = 0; i < LINK_PER_PAGE && start + i < links.size(); i++) {
            InteractionLink link = links.get(start + i);
            inv.setItem(9 + i, buildLinkItem(link, start + i + 1));
        }

        if (safePage > 0) inv.setItem(LINK_PREV_SLOT, item(Material.ARROW, "§e上一页", null));
        inv.setItem(LINK_PAGE_SLOT, item(Material.PAPER,
                "§7第 §f" + (safePage + 1) + " §7/ §f" + pages + " §7页", null));
        if (safePage + 1 < pages) inv.setItem(LINK_NEXT_SLOT, item(Material.ARROW, "§e下一页", null));

        p.openInventory(inv);
    }

    private ItemStack buildLinkItem(InteractionLink link, int index) {
        List<String> lore = new ArrayList<>();
        lore.add("§7源方块: §f" + formatKey(link.getSource()));
        lore.add("§7目标方块: §f" + formatKey(link.getTarget()));
        lore.add("§7模式: " + (link.isPublic() ? "§c公开（黑名单除外）" : "§a仅信任"));
        lore.add("§7自动关门: §f" + (link.getAutoCloseSeconds() > 0
                ? link.getAutoCloseSeconds() + " 秒" : "手动"));
        lore.add("§7状态: " + (link.isEnabled() ? "§a启用" : "§c停用"));
        lore.add("");
        lore.add("§e左键: 启用/停用");
        lore.add("§e右键: 切换公开/仅信任");
        lore.add("§cShift+左键: 删除");
        String name = "§e#" + index + " " + (link.isPublic() ? "§c公开" : "§a仅信任")
                + (link.isEnabled() ? "" : " §7[停用]");
        return item(link.isPublic() ? Material.LEVER : Material.STONE_BUTTON, name, lore);
    }

    private void linksClick(Player p, GuiSession s, int slot, ClickType click) {
        Territory t = plugin.getTerritories().get(s.territoryId);
        if (t == null) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        if (slot == LINK_BACK_SLOT) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        if (slot == LINK_CLOSE_SLOT) {
            p.closeInventory();
            return;
        }
        if (slot == LINK_ADD_SLOT) {
            p.closeInventory();
            plugin.getLinkListener().beginSelection(p, true);
            return;
        }
        if (slot == LINK_PREV_SLOT) {
            if (s.page > 0) openNextTick(p, () -> openLinks(p, t, s.page - 1));
            return;
        }
        if (slot == LINK_NEXT_SLOT) {
            openNextTick(p, () -> openLinks(p, t, s.page + 1));
            return;
        }
        if (slot < 9 || slot >= 9 + LINK_PER_PAGE) return;

        List<InteractionLink> links = t.getLinks();
        int index = s.page * LINK_PER_PAGE + (slot - 9);
        if (index >= links.size()) return;
        InteractionLink link = links.get(index);

        if (click == ClickType.SHIFT_LEFT) {
            String label = formatLink(link);
            plugin.getTerritories().removeLink(link);
            plugin.getMessages().send(p, "link-removed", "%link%", label);
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.8f);
            openNextTick(p, () -> openLinks(p, t, s.page));
        } else if (click == ClickType.RIGHT) {
            link.setMode(link.isPublic() ? InteractionLink.Mode.TRUSTED : InteractionLink.Mode.PUBLIC);
            plugin.getTerritories().markDirty(t);
            plugin.getMessages().send(p, link.isPublic() ? "link-mode-public" : "link-mode-trusted");
            if (link.isPublic()) warnPublicLink(p, link);
            openNextTick(p, () -> openLinks(p, t, s.page));
        } else if (click == ClickType.LEFT) {
            link.setEnabled(!link.isEnabled());
            plugin.getTerritories().markDirty(t);
            plugin.getMessages().send(p, link.isEnabled() ? "link-enabled" : "link-disabled-state",
                    "%link%", formatLink(link));
            openNextTick(p, () -> openLinks(p, t, s.page));
        }
    }

    private void warnPublicLink(Player p, InteractionLink link) {
        plugin.getMessages().send(p, "link-public-warn");
        Location loc = link.getSource().toLocation();
        if (loc != null && plugin.getTerritories().getAt(loc) != null) {
            plugin.getMessages().send(p, "link-public-source-claimed");
        }
    }

    private static String formatKey(BlockKey key) {
        return key.getWorld() + " " + key.getX() + "," + key.getY() + "," + key.getZ();
    }

    private static String formatLink(InteractionLink link) {
        return formatKey(link.getSource()) + " -> " + formatKey(link.getTarget());
    }

    /* ========================= 分级进入留言 GUI ========================= */

    public void openGreetings(Player p, Territory t) {
        if (t == null) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        Territory current = plugin.getTerritories().get(t.getId());
        if (current == null) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        if (!current.isOwner(p.getUniqueId())) {
            plugin.getMessages().send(p, "not-owner");
            return;
        }
        if (!p.hasPermission("territory.command.greet")) {
            plugin.getMessages().send(p, "no-permission");
            return;
        }
        sessions.put(p.getUniqueId(), new GuiSession(GuiType.GREET, current.getId()));
        Inventory inv = Bukkit.createInventory(null, 27, GREETINGS_TITLE);
        ItemStack filler = item(Material.GRAY_STAINED_GLASS_PANE, " ", null);
        for (int i = 0; i < 27; i++) inv.setItem(i, filler);

        inv.setItem(4, item(Material.NAME_TAG, "§d分级进入留言", Arrays.asList(
                "§7玩家进入领地时看到的内容",
                "§7按身份分别设置：白名单 / 普通访客 / 黑名单",
                "§8支持 & 颜色码，\\n 换行",
                "§8占位符：%owner% 领主，%player% 玩家")));
        GreetingTier[] tiers = GreetingTier.values();
        for (int i = 0; i < tiers.length && i < GREETING_SLOTS.length; i++) {
            inv.setItem(GREETING_SLOTS[i], buildGreetingItem(current, tiers[i]));
        }
        inv.setItem(GREETING_BACK_SLOT, item(Material.ARROW, "§e返回主菜单", null));
        inv.setItem(GREETING_CLOSE_SLOT, item(Material.BARRIER, "§c关闭", null));
        p.openInventory(inv);
    }

    private ItemStack buildGreetingItem(Territory t, GreetingTier tier) {
        String text = t.getGreeting(tier);
        List<String> lore = new ArrayList<>();
        lore.add("§7" + tier.desc);
        lore.add("");
        if (text == null) {
            lore.add("§8未设置（使用默认进入提示）");
        } else {
            lore.add("§7当前留言:");
            for (String line : text.split("\\\\n|\\n")) {
                if (!line.isEmpty()) {
                    lore.add("  " + ChatColor.translateAlternateColorCodes('&', line));
                }
            }
        }
        lore.add("");
        lore.add("§e左键设置（聊天栏输入）");
        if (text != null) lore.add("§cShift+左键清除");
        return item(tier.icon, tier.color + tier.display + "留言", lore);
    }

    private void greetingsClick(Player p, GuiSession s, int slot, ClickType click) {
        Territory t = plugin.getTerritories().get(s.territoryId);
        if (t == null) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        if (slot == GREETING_BACK_SLOT) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        if (slot == GREETING_CLOSE_SLOT) {
            p.closeInventory();
            return;
        }
        GreetingTier tier = greetingTierAtSlot(slot);
        if (tier == null) return;

        if (click == ClickType.SHIFT_LEFT || click == ClickType.SHIFT_RIGHT) {
            if (!t.hasGreeting(tier)) {
                plugin.getMessages().send(p, "greet-not-set", "%tier%", tier.display);
                return;
            }
            t.setGreeting(tier, null);
            plugin.getTerritories().markDirty(t);
            plugin.getMessages().send(p, "greet-cleared", "%tier%", tier.display);
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.9f);
            openNextTick(p, () -> openGreetings(p, t));
            return;
        }

        int max = plugin.getConfig().getInt("greeting.max-length", 160);
        p.closeInventory();
        plugin.getMessages().send(p, "greet-prompt",
                "%tier%", tier.display, "%max%", String.valueOf(max));
        plugin.getChatInput().request(p, (player, input) -> handleGreetingInput(player, t.getId(), tier, input));
    }

    private void handleGreetingInput(Player p, UUID territoryId, GreetingTier tier, String input) {
        Territory t = plugin.getTerritories().get(territoryId);
        if (t == null) {
            plugin.getMessages().send(p, "not-in-territory");
            return;
        }
        if (!t.isOwner(p.getUniqueId())) {
            plugin.getMessages().send(p, "not-owner");
            return;
        }
        String text = input == null ? "" : input.trim();
        if (text.equalsIgnoreCase("cancel") || text.equals("取消")) {
            plugin.getMessages().send(p, "greet-edit-cancelled");
        } else if (text.isEmpty() || text.equals("-")) {
            t.setGreeting(tier, null);
            plugin.getTerritories().markDirty(t);
            plugin.getMessages().send(p, "greet-cleared", "%tier%", tier.display);
        } else {
            int max = plugin.getConfig().getInt("greeting.max-length", 160);
            if (text.length() > max) {
                plugin.getMessages().send(p, "greet-too-long", "%max%", String.valueOf(max));
                openGreetings(p, t);
                return;
            }
            t.setGreeting(tier, text);
            plugin.getTerritories().markDirty(t);
            plugin.getMessages().send(p, "greet-saved", "%tier%", tier.display);
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.5f);
        }
        openGreetings(p, t);
    }

    private GreetingTier greetingTierAtSlot(int slot) {
        GreetingTier[] tiers = GreetingTier.values();
        for (int i = 0; i < GREETING_SLOTS.length && i < tiers.length; i++) {
            if (GREETING_SLOTS[i] == slot) return tiers[i];
        }
        return null;
    }

    /* ========================= 单方块交互权限 GUI ========================= */

    public void openBlocks(Player p, Territory t) {
        openBlocks(p, t, 0);
    }

    public void openBlocks(Player p, Territory t, int page) {
        if (t == null) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        Territory current = plugin.getTerritories().get(t.getId());
        if (current == null) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        if (!current.isOwner(p.getUniqueId())) {
            plugin.getMessages().send(p, "not-owner");
            return;
        }
        if (!p.hasPermission("territory.command.block")) {
            plugin.getMessages().send(p, "no-permission");
            return;
        }
        if (!plugin.getConfig().getBoolean("block-rules.enabled", true)) {
            plugin.getMessages().send(p, "block-disabled");
            return;
        }

        List<BlockRule> rules = new ArrayList<>(current.getBlockRules().values());
        int pages = Math.max(1, (rules.size() + BLOCK_PER_PAGE - 1) / BLOCK_PER_PAGE);
        int safePage = Math.max(0, Math.min(page, pages - 1));
        sessions.put(p.getUniqueId(), new GuiSession(GuiType.BLOCK, current.getId(), safePage));

        Inventory inv = Bukkit.createInventory(null, 54, BLOCKS_TITLE);
        ItemStack filler = item(Material.GRAY_STAINED_GLASS_PANE, " ", null);
        for (int i = 0; i < 54; i++) inv.setItem(i, filler);

        int max = plugin.getConfig().getInt("block-rules.max-per-territory", 16);
        inv.setItem(4, item(Material.OAK_TRAPDOOR, "§6方块交互权限", Arrays.asList(
                "§7给单个交互方块单独设置右键权限",
                "§7条目数: §f" + rules.size() + " §7/ §f" + (max < 0 ? "不限" : max),
                "§7第 §f" + (safePage + 1) + " §7/ §f" + pages + " §7页",
                "",
                "§7没有单独设置的方块沿用领地默认保护")));
        inv.setItem(BLOCK_ADD_SLOT, item(Material.LIME_DYE, "§a➕ 新增方块权限", Arrays.asList(
                "§7先选择权限等级，再右键目标方块",
                "§7目标必须位于自己的领地内",
                "§7潜行右键可取消")));
        inv.setItem(BLOCK_BACK_SLOT, item(Material.ARROW, "§e返回主菜单", null));
        inv.setItem(BLOCK_CLOSE_SLOT, item(Material.BARRIER, "§c关闭", null));

        if (rules.isEmpty()) {
            inv.setItem(22, item(Material.BARRIER, "§c还没有单独设置的方块", Arrays.asList(
                    "§7点击上方绿色按钮开始设置",
                    "§7例如：公共按钮、访客可开的门、共享箱子")));
        }

        int start = safePage * BLOCK_PER_PAGE;
        for (int i = 0; i < BLOCK_PER_PAGE && start + i < rules.size(); i++) {
            inv.setItem(9 + i, buildBlockRuleItem(rules.get(start + i), start + i + 1));
        }

        if (safePage > 0) inv.setItem(BLOCK_PREV_SLOT, item(Material.ARROW, "§e上一页", null));
        inv.setItem(BLOCK_PAGE_SLOT, item(Material.PAPER,
                "§7第 §f" + (safePage + 1) + " §7/ §f" + pages + " §7页", null));
        if (safePage + 1 < pages) inv.setItem(BLOCK_NEXT_SLOT, item(Material.ARROW, "§e下一页", null));

        p.openInventory(inv);
    }

    private ItemStack buildBlockRuleItem(BlockRule rule, int index) {
        BlockAccess access = rule.getAccess();
        List<String> lore = new ArrayList<>();
        lore.add("§7坐标: §f" + formatKey(rule.getBlock()));
        lore.add("§7权限: " + access.color + access.display);
        lore.add("§8" + access.desc);
        lore.add("");
        lore.add("§e左键切换权限");
        lore.add("§cShift+左键删除");
        return item(iconOf(rule), "§e#" + index + " " + access.color + access.display, lore);
    }

    /** 列表图标优先使用方块本身（仅当区块已加载，避免为了显示图标加载区块） */
    private Material iconOf(BlockRule rule) {
        Location loc = rule.getBlock().toLocation();
        if (loc != null) {
            World world = loc.getWorld();
            if (world != null && world.isChunkLoaded(rule.getBlock().getChunkX(), rule.getBlock().getChunkZ())) {
                Material type = world.getBlockAt(loc).getType();
                if (type.isItem()) return type;
            }
        }
        return Material.OAK_TRAPDOOR;
    }

    private void blocksClick(Player p, GuiSession s, int slot, ClickType click) {
        Territory t = plugin.getTerritories().get(s.territoryId);
        if (t == null) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        if (slot == BLOCK_BACK_SLOT) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        if (slot == BLOCK_CLOSE_SLOT) {
            p.closeInventory();
            return;
        }
        if (slot == BLOCK_ADD_SLOT) {
            openNextTick(p, () -> openBlockModePicker(p, t));
            return;
        }
        if (slot == BLOCK_PREV_SLOT) {
            if (s.page > 0) openNextTick(p, () -> openBlocks(p, t, s.page - 1));
            return;
        }
        if (slot == BLOCK_NEXT_SLOT) {
            openNextTick(p, () -> openBlocks(p, t, s.page + 1));
            return;
        }
        if (slot < 9 || slot >= 9 + BLOCK_PER_PAGE) return;

        List<BlockRule> rules = new ArrayList<>(t.getBlockRules().values());
        int index = s.page * BLOCK_PER_PAGE + (slot - 9);
        if (index >= rules.size()) return;
        BlockRule rule = rules.get(index);

        if (click == ClickType.SHIFT_LEFT || click == ClickType.SHIFT_RIGHT) {
            plugin.getTerritories().removeBlockRule(t, rule);
            plugin.getMessages().send(p, "block-removed", "%block%", formatKey(rule.getBlock()));
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.8f);
        } else if (click.isLeftClick() || click.isRightClick()) {
            BlockAccess next = rule.getAccess().next();
            rule.setAccess(next);
            plugin.getTerritories().markDirty(t);
            plugin.getMessages().send(p, "block-access-changed",
                    "%block%", formatKey(rule.getBlock()), "%access%", next.display);
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.6f, 1.4f);
        }
        openNextTick(p, () -> openBlocks(p, t, s.page));
    }

    public void openBlockModePicker(Player p, Territory t) {
        if (t == null) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        Territory current = plugin.getTerritories().get(t.getId());
        if (current == null) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        if (!current.isOwner(p.getUniqueId())) {
            plugin.getMessages().send(p, "not-owner");
            return;
        }
        sessions.put(p.getUniqueId(), new GuiSession(GuiType.BLOCK_MODE, current.getId()));
        Inventory inv = Bukkit.createInventory(null, 27, BLOCK_MODE_TITLE);
        ItemStack filler = item(Material.GRAY_STAINED_GLASS_PANE, " ", null);
        for (int i = 0; i < 27; i++) inv.setItem(i, filler);

        inv.setItem(4, item(Material.OAK_TRAPDOOR, "§6选择交互权限", Arrays.asList(
                "§7选定等级后，右键自己领地内的方块",
                "§7即可只对这个方块生效")));
        BlockAccess[] accesses = BlockAccess.values();
        for (int i = 0; i < accesses.length && i < GREETING_SLOTS.length; i++) {
            inv.setItem(GREETING_SLOTS[i], buildAccessItem(accesses[i]));
        }
        inv.setItem(GREETING_BACK_SLOT, item(Material.ARROW, "§e返回方块列表", null));
        inv.setItem(GREETING_CLOSE_SLOT, item(Material.BARRIER, "§c关闭", null));
        p.openInventory(inv);
    }

    private ItemStack buildAccessItem(BlockAccess access) {
        return item(access.icon, access.color + access.display,
                Arrays.asList("§7" + access.desc, "", "§e点击选择"));
    }

    private void blockModeClick(Player p, GuiSession s, int slot) {
        Territory t = plugin.getTerritories().get(s.territoryId);
        if (t == null) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        if (slot == GREETING_BACK_SLOT) {
            openNextTick(p, () -> openBlocks(p, t));
            return;
        }
        if (slot == GREETING_CLOSE_SLOT) {
            p.closeInventory();
            return;
        }
        BlockAccess access = switch (slot) {
            case 11 -> BlockAccess.OWNER;
            case 13 -> BlockAccess.TRUSTED;
            case 15 -> BlockAccess.PUBLIC;
            default -> null;
        };
        if (access == null) return;
        p.closeInventory();
        plugin.getBlockRuleListener().beginSelection(p, access, true);
    }

    /* ========================= 访客留言 GUI ========================= */

    public void openMailbox(Player p) {
        openMailbox(p, 0);
    }

    public void openMailbox(Player p, int page) {
        if (!plugin.getConfig().getBoolean("mailbox.enabled", true)) {
            plugin.getMessages().send(p, "msg-disabled");
            return;
        }
        if (!p.hasPermission("territory.command.msg")) {
            plugin.getMessages().send(p, "no-permission");
            return;
        }
        List<VisitorMessage> messages = new ArrayList<>(
                plugin.getTerritories().mailboxOf(p.getUniqueId()));
        // 最新在前
        messages.sort(Comparator.comparingLong(VisitorMessage::getCreatedAt).reversed());
        int pages = Math.max(1, (messages.size() + MAIL_PER_PAGE - 1) / MAIL_PER_PAGE);
        int safePage = Math.max(0, Math.min(page, pages - 1));
        sessions.put(p.getUniqueId(), new GuiSession(GuiType.MAILBOX, null, safePage));

        Inventory inv = Bukkit.createInventory(null, 54, MAILBOX_TITLE);
        ItemStack filler = item(Material.GRAY_STAINED_GLASS_PANE, " ", null);
        for (int i = 0; i < 54; i++) inv.setItem(i, filler);

        int unread = plugin.getTerritories().unreadCount(p.getUniqueId());
        inv.setItem(4, item(Material.FEATHER, "§b访客留言", Arrays.asList(
                "§7别人在你的领地里留下的留言",
                "§7总数: §f" + messages.size() + "  §7未读: §c" + unread,
                "§7第 §f" + (safePage + 1) + " §7/ §f" + pages + " §7页",
                "",
                "§7上线时会自动提醒未读留言")));
        inv.setItem(MAIL_READ_ALL_SLOT, item(Material.LIME_DYE, "§a全部标为已读",
                List.of("§7点击把全部留言标为已读")));
        inv.setItem(MAIL_BACK_SLOT, item(Material.ARROW, "§e返回主菜单", null));
        inv.setItem(MAIL_CLOSE_SLOT, item(Material.BARRIER, "§c关闭", null));

        if (messages.isEmpty()) {
            inv.setItem(22, item(Material.PAPER, "§7留言箱是空的", Arrays.asList(
                    "§7访客站在你的领地里时",
                    "§7可以用 /res msg <留言> 给你留言")));
        }

        int start = safePage * MAIL_PER_PAGE;
        for (int i = 0; i < MAIL_PER_PAGE && start + i < messages.size(); i++) {
            inv.setItem(9 + i, buildMailItem(messages.get(start + i), start + i + 1));
        }

        if (safePage > 0) inv.setItem(MAIL_PREV_SLOT, item(Material.ARROW, "§e上一页", null));
        inv.setItem(MAIL_PAGE_SLOT, item(Material.PAPER,
                "§7第 §f" + (safePage + 1) + " §7/ §f" + pages + " §7页", null));
        if (safePage + 1 < pages) inv.setItem(MAIL_NEXT_SLOT, item(Material.ARROW, "§e下一页", null));

        p.openInventory(inv);
    }

    private ItemStack buildMailItem(VisitorMessage message, int index) {
        List<String> lore = new ArrayList<>();
        lore.add("§7来自: §f" + message.getSenderName());
        lore.add("§7时间: §f" + message.timeText());
        lore.add("§7地点: §f" + message.territoryLabel());
        lore.add("§7状态: " + (message.isRead() ? "§a已读" : "§c未读"));
        lore.add("");
        for (String line : message.getText().split("\\\\n|\\n")) {
            if (!line.isEmpty()) {
                lore.add("§f" + ChatColor.translateAlternateColorCodes('&', line));
            }
        }
        lore.add("");
        lore.add("§e左键: 标记" + (message.isRead() ? "未读" : "已读"));
        lore.add("§cShift+左键: 删除");
        return buildHead(message.getSender(),
                (message.isRead() ? "§7" : "§e") + "#" + index + " " + message.getSenderName(), lore);
    }

    private void mailboxClick(Player p, GuiSession s, int slot, ClickType click) {
        UUID owner = p.getUniqueId();
        if (slot == MAIL_READ_ALL_SLOT) {
            int changed = plugin.getTerritories().markAllRead(owner);
            plugin.getMessages().send(p, "msg-marked-read", "%count%", String.valueOf(changed));
            openNextTick(p, () -> openMailbox(p, s.page));
            return;
        }
        if (slot == MAIL_BACK_SLOT) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        if (slot == MAIL_CLOSE_SLOT) {
            p.closeInventory();
            return;
        }
        if (slot == MAIL_PREV_SLOT) {
            if (s.page > 0) openNextTick(p, () -> openMailbox(p, s.page - 1));
            return;
        }
        if (slot == MAIL_NEXT_SLOT) {
            openNextTick(p, () -> openMailbox(p, s.page + 1));
            return;
        }
        if (slot < 9 || slot >= 9 + MAIL_PER_PAGE) return;

        List<VisitorMessage> messages = new ArrayList<>(plugin.getTerritories().mailboxOf(owner));
        messages.sort(Comparator.comparingLong(VisitorMessage::getCreatedAt).reversed());
        int index = s.page * MAIL_PER_PAGE + (slot - 9);
        if (index >= messages.size()) return;
        VisitorMessage message = messages.get(index);

        if (click == ClickType.SHIFT_LEFT || click == ClickType.SHIFT_RIGHT) {
            if (plugin.getTerritories().deleteMessage(owner, message)) {
                plugin.getMessages().send(p, "msg-deleted");
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.8f);
            }
        } else if (click.isLeftClick() || click.isRightClick()) {
            boolean target = !message.isRead();
            if (plugin.getTerritories().setMessageRead(owner, message, target)) {
                plugin.getMessages().send(p, target ? "msg-marked-one-read" : "msg-marked-one-unread");
            }
        }
        openNextTick(p, () -> openMailbox(p, s.page));
    }

    /** 访客留言：只给出命令提示，留言内容通过 /res msg <留言> 写入（不在聊天栏直接输入） */
    private void promptMailCommand(Player p, Territory t) {
        if (!plugin.getConfig().getBoolean("mailbox.enabled", true)) {
            plugin.getMessages().send(p, "msg-disabled");
            return;
        }
        if (!p.hasPermission("territory.command.msg")) {
            plugin.getMessages().send(p, "no-permission");
            return;
        }
        if (t == null) {
            plugin.getMessages().send(p, "msg-need-other-territory");
            return;
        }
        if (t.isOwner(p.getUniqueId())) {
            plugin.getMessages().send(p, "msg-self");
            return;
        }
        if (t.isBlacklisted(p.getUniqueId())) {
            plugin.getMessages().send(p, "msg-blacklisted");
            return;
        }
        p.closeInventory();
        plugin.getMessages().send(p, "msg-use-command",
                "%owner%", plugin.getTerritories().nameFor(t.getOwner()),
                "%max%", String.valueOf(plugin.getConfig().getInt("mailbox.max-length", 120)));
    }

    /* ========================= 点击分发 ========================= */

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player p)) return;
        String title = event.getView().getTitle();
        if (!isOurGui(title)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != event.getView().getTopInventory()) return;

        GuiSession s = sessions.get(p.getUniqueId());
        if (s == null) return;

        int slot = event.getSlot();
        switch (s.type) {
            case MAIN -> mainClick(p, slot);
            case MODULES -> modulesClick(p, s, slot);
            case WHITELIST, BLACKLIST -> membersClick(p, s, slot, s.type == GuiType.BLACKLIST);
            case PICKER_W, PICKER_B -> pickerClick(p, s, slot, s.type == GuiType.PICKER_B);
            case TPLIST -> tpListClick(p, slot);
            case LINK -> linksClick(p, s, slot, event.getClick());
            case GREET -> greetingsClick(p, s, slot, event.getClick());
            case BLOCK -> blocksClick(p, s, slot, event.getClick());
            case BLOCK_MODE -> blockModeClick(p, s, slot);
            case MAILBOX -> mailboxClick(p, s, slot, event.getClick());
        }
    }

    private void mainClick(Player p, int slot) {
        Territory here = plugin.getTerritories().getAt(p.getLocation());
        boolean owner = here != null && here.isOwner(p.getUniqueId());
        switch (slot) {
            case 10 -> {
                if (here == null) Actions.claim(plugin, p);
                else if (!here.isOwner(p.getUniqueId())) {
                    plugin.getMessages().send(p, "owned-by-other",
                            "%owner%", plugin.getTerritories().nameFor(here.getOwner()));
                    return;
                } else {
                    plugin.getMessages().send(p, "already-own");
                    return;
                }
                refresh(p);
            }
            case 11 -> {
                if (!owner) return;
                Actions.unclaim(plugin, p);
                refresh(p);
            }
            case 12 -> {
                if (!owner) return;
                openNextTick(p, () -> openModules(p, here));
            }
            case 13 -> {
                if (!owner) return;
                openNextTick(p, () -> openMembers(p, here, false));
            }
            case 14 -> {
                if (!owner) return;
                openNextTick(p, () -> openMembers(p, here, true));
            }
            case 15 -> {
                if (!owner) return;
                Actions.setTp(plugin, p);
                refresh(p);
            }
            case 16 -> {
                if (here != null) Actions.view(plugin, p);
            }
            case 17 -> {
                if (owner && p.hasPermission("territory.command.greet")) {
                    openNextTick(p, () -> openGreetings(p, here));
                }
            }
            case 18 -> {
                if (owner && plugin.getConfig().getBoolean("block-rules.enabled", true)
                        && p.hasPermission("territory.command.block")) {
                    openNextTick(p, () -> openBlocks(p, here));
                }
            }
            case 19 -> {
                boolean mailEnabled = plugin.getConfig().getBoolean("mailbox.enabled", true);
                if (!mailEnabled || !p.hasPermission("territory.command.msg")) return;
                if (owner) {
                    openNextTick(p, () -> openMailbox(p));
                } else if (here != null) {
                    promptMailCommand(p, here);
                }
            }
            case 20 -> openNextTick(p, () -> openTpList(p));
            case 24 -> {
                if (owner && plugin.getConfig().getBoolean("link.enabled", true)
                        && p.hasPermission("territory.command.link")) {
                    openNextTick(p, () -> openLinks(p, here));
                }
            }
            case 22 -> p.closeInventory();
            case 26 -> {
                if (plugin.getTerritories().isAdmin(p)) {
                    p.sendMessage("§6管理命令: /res admin <whoami|reload|list|info|delete|deletechunk>");
                }
            }
            default -> {
            }
        }
    }

    private void modulesClick(Player p, GuiSession s, int slot) {
        Territory t = plugin.getTerritories().get(s.territoryId);
        if (t == null) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        if (slot == MODULES_BACK_SLOT) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        if (slot == MODULES_CLOSE_SLOT) {
            p.closeInventory();
            return;
        }
        Module m = moduleAtSlot(slot);
        if (m == null) return;
        Inventory inv = eventTopInventory(p);
        if (inv == null) return;
        handleModuleAction(p, t, m, inv);
    }

    /** 模块购买/开关：来源可以是主菜单打开的模块 GUI */
    private void handleModuleAction(Player p, Territory t, Module m, Inventory inv) {
        double price = m.price(plugin);
        if (t.getPurchased().contains(m)) {
            if (t.getEnabled().contains(m)) {
                t.getEnabled().remove(m);
                plugin.getMessages().send(p, "module-toggle-off", "%module%", m.display);
            } else {
                t.getEnabled().add(m);
                plugin.getMessages().send(p, "module-toggle-on", "%module%", m.display);
            }
            plugin.getTerritories().markDirty(t);
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.6f, 1.4f);
            inv.setItem(slotOf(m), buildModuleItem(t, m));
            inv.setItem(4, buildInfoItem(p, t));
            return;
        }
        if (!plugin.getEconomy().available()) {
            plugin.getMessages().send(p, "no-economy");
            return;
        }
        if (!plugin.getEconomy().has(p, price) || !plugin.getEconomy().take(p, price)) {
            plugin.getMessages().send(p, "not-enough-money", "%need%", plugin.getEconomy().format(price));
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
            return;
        }
        t.getPurchased().add(m);
        t.getEnabled().add(m);
        plugin.getTerritories().markDirty(t);
        plugin.getMessages().send(p, "module-buy-success",
                "%module%", m.display, "%price%", plugin.getEconomy().format(price));
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.9f, 1.2f);
        inv.setItem(slotOf(m), buildModuleItem(t, m));
        inv.setItem(4, buildInfoItem(p, t));
    }

    private void membersClick(Player p, GuiSession s, int slot, boolean blacklist) {
        Territory t = plugin.getTerritories().get(s.territoryId);
        if (t == null) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        if (slot == 8) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        if (slot == 4) {
            openNextTick(p, () -> openPicker(p, t, blacklist, 0));
            return;
        }
        if (slot < 9) return;
        List<UUID> members = new ArrayList<>(blacklist ? t.getBlacklist() : t.getWhitelist());
        members.sort(Comparator.comparing(u -> plugin.getTerritories().nameFor(u), String.CASE_INSENSITIVE_ORDER));
        int index = slot - 9;
        if (index >= members.size()) return;
        UUID target = members.get(index);
        Actions.modifyList(plugin, p, t, plugin.getTerritories().nameFor(target), false, blacklist);
        openNextTick(p, () -> openMembers(p, t, blacklist));
    }

    private void pickerClick(Player p, GuiSession s, int slot, boolean blacklist) {
        Territory t = plugin.getTerritories().get(s.territoryId);
        if (t == null) {
            openNextTick(p, () -> openMain(p));
            return;
        }
        if (slot == PICKER_BACK_SLOT) {
            openNextTick(p, () -> openMembers(p, t, blacklist));
            return;
        }
        if (slot == PICKER_CLOSE_SLOT) {
            p.closeInventory();
            return;
        }
        if (slot == PICKER_PREV_SLOT) {
            if (s.page > 0) openNextTick(p, () -> openPicker(p, t, blacklist, s.page - 1));
            return;
        }
        if (slot == PICKER_NEXT_SLOT) {
            openNextTick(p, () -> openPicker(p, t, blacklist, s.page + 1));
            return;
        }
        if (slot < 9 || slot >= 9 + PICKER_PER_PAGE) return;

        List<UUID> candidates = pickerCandidates(t, blacklist);
        int index = s.page * PICKER_PER_PAGE + (slot - 9);
        if (index >= candidates.size()) return;

        UUID target = candidates.get(index);
        Actions.modifyList(plugin, p, t, plugin.getTerritories().nameFor(target), true, blacklist);
        // 停在当前页并刷新候选列表，方便连续添加多人
        openNextTick(p, () -> openPicker(p, t, blacklist, s.page));
    }

    private void tpListClick(Player p, int slot) {
        List<Territory> accessible = plugin.getTerritories().tpAccessibleOf(p.getUniqueId());
        if (slot >= accessible.size()) {
            if (slot == accessible.size()) {
                // 返回按钮所在槽位
            }
            openNextTick(p, () -> openMain(p));
            return;
        }
        Territory t = accessible.get(slot);
        p.closeInventory();
        Actions.teleport(plugin, p, t);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        sessions.remove(event.getPlayer().getUniqueId());
    }

    /* ========================= 拖拽与通用 ========================= */

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (isOurGui(event.getView().getTitle()) && event.getView().getTopInventory() != null) {
            int size = event.getView().getTopInventory().getSize();
            for (int raw : event.getRawSlots()) {
                if (raw < size) {
                    event.setCancelled(true);
                    return;
                }
            }
        }
    }

    private boolean isOurGui(String title) {
        return MAIN_TITLE.equals(title) || MODULES_TITLE.equals(title)
                || WHITELIST_TITLE.equals(title) || BLACKLIST_TITLE.equals(title)
                || TP_TITLE.equals(title)
                || LINKS_TITLE.equals(title)
                || GREETINGS_TITLE.equals(title)
                || BLOCKS_TITLE.equals(title)
                || BLOCK_MODE_TITLE.equals(title)
                || MAILBOX_TITLE.equals(title)
                || PICKER_WHITELIST_TITLE.equals(title) || PICKER_BLACKLIST_TITLE.equals(title);
    }

    /** 操作后刷新主菜单（下一 tick 重开，避免在点击事件内直接 openInventory 造成闪烁） */
    private void refresh(Player p) {
        openNextTick(p, () -> openMain(p));
    }

    private void openNextTick(Player p, Runnable open) {
        Bukkit.getScheduler().runTask(plugin, open);
    }

    private Inventory eventTopInventory(Player p) {
        if (p.getOpenInventory() != null) return p.getOpenInventory().getTopInventory();
        return null;
    }

    private Module moduleAtSlot(int slot) {
        int index = MODULE_SLOTS.indexOf(slot);
        Module[] values = Module.values();
        if (index >= 0 && index < values.length) return values[index];
        return null;
    }

    private int slotOf(Module m) {
        return MODULE_SLOTS.get(m.ordinal());
    }

    /** 玩家头颅物品（在线/离线均可显示） */
    private ItemStack buildHead(UUID uuid, String displayName, List<String> lore) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        if (meta != null) {
            meta.setOwningPlayer(Bukkit.getOfflinePlayer(uuid));
            meta.setDisplayName(displayName);
            meta.setLore(lore);
            head.setItemMeta(meta);
        }
        return head;
    }

    private ItemStack item(Material mat, String name, List<String> lore) {
        ItemStack stack = new ItemStack(mat);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            if (lore != null) meta.setLore(lore);
            stack.setItemMeta(meta);
        }
        return stack;
    }
}

