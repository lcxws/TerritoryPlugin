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

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

/**
 * SQL 存储（SQLite / MySQL）：
 * - 启动时一次性读入内存，运行时查询仍是 O(1) 内存索引（数据库不参与热路径）
 * - 自动保存只做增量写入：每块脏领地一条 UPDATE/INSERT + 子树重建，事务包裹，不整库重写
 * - SQLite 为默认（零运维）；MySQL 供跨服共享 / 集中管理 / 网页工具浏览
 *
 * 表结构（表名为固定常量，勿与其他插件重名；多服共用数据库时请各用独立 database）：
 *   territory_data(id, owner, owner_name, world, created, has_tp, tp_x..tp_pitch, greeting_*)
 *   territory_chunks(territory_id, chunk_x, chunk_z)
 *   territory_members(territory_id, player, role)          role: W=白名单 B=黑名单
 *   territory_modules(territory_id, module, enabled)
 *   territory_links(id, territory_id, source, target, mode, auto_close, enabled, created)
 *   territory_block_rules(id, territory_id, block, access, created)
 *   territory_mailboxes(id, owner, sender, sender_name, message, created, is_read, territory_id, world, x, y, z)
 *   territory_names(uuid, name)
 *
 * 安全说明：本类所有 SQL 语句均以字符串字面量内联在各调用点（无任何拼接与变量透传），
 * 所有来自玩家/数据的值一律通过 PreparedStatement 的 ? 占位符参数化传入。
 */
public class SqlStorage {

    /** 链接的不可变快照行（主线程构建，异步线程写库） */
    public static final class LinkRow {
        final String id;
        final String source;
        final String target;
        final String mode;
        final int autoClose;
        final boolean enabled;
        final long created;

        LinkRow(InteractionLink link) {
            this.id = link.getId().toString();
            this.source = link.getSource().serialize();
            this.target = link.getTarget().serialize();
            this.mode = link.getMode().name();
            this.autoClose = link.getAutoCloseSeconds();
            this.enabled = link.isEnabled();
            this.created = link.getCreatedAt();
        }
    }

    /** 方块交互权限的不可变快照行 */
    public static final class BlockRuleRow {
        final String id;
        final String block;
        final String access;
        final long created;

        BlockRuleRow(BlockRule rule) {
            this.id = rule.getId().toString();
            this.block = rule.getBlock().serialize();
            this.access = rule.getAccess().name();
            this.created = rule.getCreatedAt();
        }
    }

    /** 单个领地的不可变快照行（主线程构建，异步线程写库） */
    public static final class TerritoryRow {
        final UUID id;
        final UUID owner;
        final String ownerName;
        final String world;
        final long created;
        final long[] chunks;
        final UUID[] whitelist;
        final UUID[] blacklist;
        final String[] purchased;
        final String[] enabled;
        final String greetingTrusted;
        final String greetingVisitor;
        final String greetingBlacklist;
        final LinkRow[] links;
        final BlockRuleRow[] blockRules;
        final boolean hasTp;
        final double tpX, tpY, tpZ, tpYaw, tpPitch;

        private TerritoryRow(UUID id, UUID owner, String ownerName, String world, long created,
                             long[] chunks, UUID[] whitelist, UUID[] blacklist,
                             String[] purchased, String[] enabled,
                             String greetingTrusted, String greetingVisitor, String greetingBlacklist,
                             LinkRow[] links, BlockRuleRow[] blockRules,
                             boolean hasTp, double tpX, double tpY, double tpZ, double tpYaw, double tpPitch) {
            this.id = id;
            this.owner = owner;
            this.ownerName = ownerName;
            this.world = world;
            this.created = created;
            this.chunks = chunks;
            this.whitelist = whitelist;
            this.blacklist = blacklist;
            this.purchased = purchased;
            this.enabled = enabled;
            this.greetingTrusted = greetingTrusted;
            this.greetingVisitor = greetingVisitor;
            this.greetingBlacklist = greetingBlacklist;
            this.links = links;
            this.blockRules = blockRules;
            this.hasTp = hasTp;
            this.tpX = tpX;
            this.tpY = tpY;
            this.tpZ = tpZ;
            this.tpYaw = tpYaw;
            this.tpPitch = tpPitch;
        }

        public static TerritoryRow of(Territory t, String ownerName) {
            Location tp = t.getTpPoint();
            List<LinkRow> links = new ArrayList<>();
            for (InteractionLink link : t.getLinks()) links.add(new LinkRow(link));
            List<BlockRuleRow> rules = new ArrayList<>();
            for (BlockRule rule : t.getBlockRules().values()) rules.add(new BlockRuleRow(rule));
            return new TerritoryRow(t.getId(), t.getOwner(), ownerName, t.getWorld(), t.getCreated(),
                    t.getChunks().stream().mapToLong(Long::longValue).toArray(),
                    t.getWhitelist().toArray(new UUID[0]),
                    t.getBlacklist().toArray(new UUID[0]),
                    t.getPurchased().stream().map(Enum::name).toArray(String[]::new),
                    t.getEnabled().stream().map(Enum::name).toArray(String[]::new),
                    t.getGreeting(GreetingTier.TRUSTED),
                    t.getGreeting(GreetingTier.VISITOR),
                    t.getGreeting(GreetingTier.BLACKLIST),
                    links.toArray(new LinkRow[0]),
                    rules.toArray(new BlockRuleRow[0]),
                    tp != null,
                    tp != null ? tp.getX() : 0, tp != null ? tp.getY() : 0, tp != null ? tp.getZ() : 0,
                    tp != null ? tp.getYaw() : 0, tp != null ? tp.getPitch() : 0);
        }
    }

    private final TerritoryPlugin plugin;
    private final Object lock = new Object();

    private boolean mysql;
    private Connection conn;

    public SqlStorage(TerritoryPlugin plugin) {
        this.plugin = plugin;
    }

    /* ========================= 连接与建表 ========================= */

    public boolean init() {
        String type = plugin.getConfig().getString("storage.type", "sqlite").toLowerCase(Locale.ROOT);
        mysql = type.equals("mysql");
        try {
            synchronized (lock) {
                if (mysql) {
                    Class.forName("com.mysql.cj.jdbc.Driver");
                } else {
                    Class.forName("org.sqlite.JDBC");
                }
                conn = openConnection();
                createTables();
            }
            plugin.getLogger().info("数据存储已就绪: " + (mysql ? "MySQL" : "SQLite"));
            return true;
        } catch (ClassNotFoundException ex) {
            plugin.getLogger().severe("缺少数据库驱动: " + ex.getMessage());
        } catch (SQLException ex) {
            plugin.getLogger().severe("连接数据库失败: " + ex.getMessage());
        }
        return false;
    }

    private Connection openConnection() throws SQLException {
        if (mysql) {
            Properties props = new Properties();
            props.setProperty("user", plugin.getConfig().getString("storage.mysql.user", "root"));
            props.setProperty("password", plugin.getConfig().getString("storage.mysql.password", ""));
            props.setProperty("useSSL", "false");
            props.setProperty("characterEncoding", "UTF-8");
            props.setProperty("serverTimezone", "UTC");
            props.setProperty("allowPublicKeyRetrieval", "true");
            String host = plugin.getConfig().getString("storage.mysql.host", "localhost");
            if (host == null) host = "localhost";
            // 白名单消毒，防止配置被篡改时向连接串注入额外参数
            host = host.replaceAll("[^A-Za-z0-9._\\-]", "");
            String database = plugin.getConfig().getString("storage.mysql.database", "territory");
            if (database == null) database = "territory";
            database = database.replaceAll("[^A-Za-z0-9_]", "");
            int port = plugin.getConfig().getInt("storage.mysql.port", 3306);
            return DriverManager.getConnection(
                    String.join("", "jdbc:mysql://", host, ":", String.valueOf(port), "/", database), props);
        }
        File file = new File(plugin.getDataFolder(),
                plugin.getConfig().getString("storage.sqlite.file", "territories.db"));
        if (file.getParentFile() != null) file.getParentFile().mkdirs();
        String url = String.join("", "jdbc:sqlite:", file.getAbsolutePath());
        Connection c = DriverManager.getConnection(url);
        try (Statement st = c.createStatement()) {
            st.execute("PRAGMA busy_timeout=5000");
        }
        return c;
    }

    /** 连接可用性检查（MySQL 长连接超时后自动重连）；不可用返回 false */
    private boolean ensureConnection() {
        try {
            if (conn == null || conn.isClosed()) {
                conn = openConnection();
                return true;
            }
            if (mysql && !conn.isValid(3)) {
                try {
                    conn.close();
                } catch (SQLException ignored) {
                }
                conn = openConnection();
            }
            return true;
        } catch (SQLException ex) {
            plugin.getLogger().severe("数据库连接不可用: " + ex.getMessage());
            return false;
        }
    }

    private void createTables() throws SQLException {
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS territory_data (id VARCHAR(36) PRIMARY KEY, owner VARCHAR(36) NOT NULL, owner_name VARCHAR(32), world VARCHAR(64) NOT NULL, created BIGINT NOT NULL, has_tp INT NOT NULL DEFAULT 0, tp_x DOUBLE, tp_y DOUBLE, tp_z DOUBLE, tp_yaw DOUBLE, tp_pitch DOUBLE, greeting_trusted TEXT, greeting_visitor TEXT, greeting_blacklist TEXT)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS territory_chunks (territory_id VARCHAR(36) NOT NULL, chunk_x INT NOT NULL, chunk_z INT NOT NULL, PRIMARY KEY (territory_id, chunk_x, chunk_z))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS territory_members (territory_id VARCHAR(36) NOT NULL, player VARCHAR(36) NOT NULL, role VARCHAR(1) NOT NULL, PRIMARY KEY (territory_id, player, role))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS territory_modules (territory_id VARCHAR(36) NOT NULL, module VARCHAR(32) NOT NULL, enabled INT NOT NULL DEFAULT 0, PRIMARY KEY (territory_id, module))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS territory_links (id VARCHAR(36) PRIMARY KEY, territory_id VARCHAR(36) NOT NULL, source VARCHAR(160) NOT NULL, target VARCHAR(160) NOT NULL, mode VARCHAR(16) NOT NULL, auto_close INT NOT NULL DEFAULT 0, enabled INT NOT NULL DEFAULT 1, created BIGINT NOT NULL)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS territory_block_rules (id VARCHAR(36) PRIMARY KEY, territory_id VARCHAR(36) NOT NULL, block VARCHAR(160) NOT NULL, access VARCHAR(16) NOT NULL, created BIGINT NOT NULL)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS territory_mailboxes (id VARCHAR(36) PRIMARY KEY, owner VARCHAR(36) NOT NULL, sender VARCHAR(36) NOT NULL, sender_name VARCHAR(64), message TEXT NOT NULL, created BIGINT NOT NULL, is_read INT NOT NULL DEFAULT 0, territory_id VARCHAR(36), world VARCHAR(64), x INT, y INT, z INT)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS territory_names (uuid VARCHAR(36) PRIMARY KEY, name VARCHAR(32) NOT NULL)");
        }
        // 1.x/2.6 旧库升级：为 territory_data 补上分级留言列（已存在时报错直接忽略）
        addColumn("ALTER TABLE territory_data ADD COLUMN greeting_trusted TEXT");
        addColumn("ALTER TABLE territory_data ADD COLUMN greeting_visitor TEXT");
        addColumn("ALTER TABLE territory_data ADD COLUMN greeting_blacklist TEXT");

        // 辅助索引：MySQL 不支持 CREATE INDEX IF NOT EXISTS，已存在时报错直接忽略
        addIndex("CREATE INDEX territory_idx_owner ON territory_data (owner)");
        addIndex("CREATE INDEX territory_idx_chunk ON territory_chunks (chunk_x, chunk_z)");
        addIndex("CREATE INDEX territory_idx_link_territory ON territory_links (territory_id)");
        addIndex("CREATE INDEX territory_idx_rule_territory ON territory_block_rules (territory_id)");
        addIndex("CREATE INDEX territory_idx_mail_owner ON territory_mailboxes (owner)");
    }

    private void addColumn(String sql) {
        try (Statement st = conn.createStatement()) {
            st.executeUpdate(sql);
        } catch (SQLException ignored) {
        }
    }

    private void addIndex(String sql) {
        try (Statement st = conn.createStatement()) {
            st.executeUpdate(sql);
        } catch (SQLException ignored) {
        }
    }

    /* ========================= 读取 ========================= */

    public void load(List<Territory> out, Map<UUID, String> namesOut,
                     Map<UUID, List<VisitorMessage>> mailboxesOut) {
        synchronized (lock) {
            if (!ensureConnection()) return;
            try {
                Map<UUID, Territory> map = new HashMap<>();
                try (Statement st = conn.createStatement()) {
                    try (ResultSet rs = st.executeQuery("SELECT id, owner, world, created, has_tp, tp_x, tp_y, tp_z, tp_yaw, tp_pitch, greeting_trusted, greeting_visitor, greeting_blacklist FROM territory_data")) {
                        while (rs.next()) {
                            try {
                                UUID id = UUID.fromString(rs.getString("id"));
                                UUID owner = UUID.fromString(rs.getString("owner"));
                                String world = rs.getString("world");
                                if (world == null) continue;
                                Territory t = new Territory(id, owner, world);
                                t.setCreated(rs.getLong("created"));
                                t.setGreeting(GreetingTier.TRUSTED, rs.getString("greeting_trusted"));
                                t.setGreeting(GreetingTier.VISITOR, rs.getString("greeting_visitor"));
                                t.setGreeting(GreetingTier.BLACKLIST, rs.getString("greeting_blacklist"));
                                if (rs.getInt("has_tp") == 1) {
                                    World w = Bukkit.getWorld(world);
                                    if (w != null) {
                                        t.setTpPoint(new Location(w,
                                                rs.getDouble("tp_x"), rs.getDouble("tp_y"), rs.getDouble("tp_z"),
                                                (float) rs.getDouble("tp_yaw"), (float) rs.getDouble("tp_pitch")));
                                    }
                                }
                                map.put(id, t);
                            } catch (IllegalArgumentException ex) {
                                plugin.getLogger().warning("跳过一条非法领地记录: " + ex.getMessage());
                            }
                        }
                    }
                    try (ResultSet rs = st.executeQuery("SELECT territory_id, chunk_x, chunk_z FROM territory_chunks")) {
                        while (rs.next()) {
                            Territory t = lookup(map, rs.getString("territory_id"));
                            if (t != null) {
                                t.getChunks().add(TerritoryManager.pack(rs.getInt("chunk_x"), rs.getInt("chunk_z")));
                            }
                        }
                    }
                    try (ResultSet rs = st.executeQuery("SELECT territory_id, player, role FROM territory_members")) {
                        while (rs.next()) {
                            Territory t = lookup(map, rs.getString("territory_id"));
                            if (t == null) continue;
                            try {
                                UUID u = UUID.fromString(rs.getString("player"));
                                if ("W".equals(rs.getString("role"))) {
                                    t.getWhitelist().add(u);
                                } else {
                                    t.getBlacklist().add(u);
                                }
                            } catch (IllegalArgumentException ignored) {
                            }
                        }
                    }
                    try (ResultSet rs = st.executeQuery("SELECT territory_id, module, enabled FROM territory_modules")) {
                        while (rs.next()) {
                            Territory t = lookup(map, rs.getString("territory_id"));
                            if (t == null) continue;
                            try {
                                Module m = Module.valueOf(rs.getString("module"));
                                t.getPurchased().add(m);
                                if (rs.getInt("enabled") == 1) t.getEnabled().add(m);
                            } catch (IllegalArgumentException ignored) {
                            }
                        }
                    }
                    try (ResultSet rs = st.executeQuery("SELECT id, territory_id, source, target, mode, auto_close, enabled, created FROM territory_links")) {
                        while (rs.next()) {
                            Territory t = lookup(map, rs.getString("territory_id"));
                            if (t == null) continue;
                            BlockKey source = BlockKey.parse(rs.getString("source"));
                            BlockKey target = BlockKey.parse(rs.getString("target"));
                            if (source == null || target == null) continue;
                            if (!t.getWorld().equals(source.getWorld()) || !t.getWorld().equals(target.getWorld())) continue;
                            if (!t.getChunks().contains(TerritoryManager.pack(target.getChunkX(), target.getChunkZ()))) continue;
                            UUID linkId = parseUuid(rs.getString("id"));
                            if (linkId == null) linkId = UUID.randomUUID();
                            InteractionLink.Mode mode = InteractionLink.Mode.byName(rs.getString("mode"));
                            t.getLinks().add(new InteractionLink(linkId, t.getId(), source, target, mode,
                                    rs.getInt("auto_close"), rs.getInt("enabled") == 1, rs.getLong("created")));
                        }
                    }
                    try (ResultSet rs = st.executeQuery("SELECT id, territory_id, block, access, created FROM territory_block_rules")) {
                        while (rs.next()) {
                            Territory t = lookup(map, rs.getString("territory_id"));
                            if (t == null) continue;
                            BlockKey key = BlockKey.parse(rs.getString("block"));
                            if (key == null || !t.getWorld().equals(key.getWorld())) continue;
                            if (!t.getChunks().contains(TerritoryManager.pack(key.getChunkX(), key.getChunkZ()))) continue;
                            UUID ruleId = parseUuid(rs.getString("id"));
                            if (ruleId == null) ruleId = UUID.randomUUID();
                            BlockAccess access = BlockAccess.byName(rs.getString("access"));
                            t.getBlockRules().put(key, new BlockRule(ruleId, t.getId(), key, access, rs.getLong("created")));
                        }
                    }
                    try (ResultSet rs = st.executeQuery("SELECT id, owner, sender, sender_name, message, created, is_read, territory_id, world, x, y, z FROM territory_mailboxes")) {
                        while (rs.next()) {
                            UUID owner = parseUuid(rs.getString("owner"));
                            UUID sender = parseUuid(rs.getString("sender"));
                            String text = rs.getString("message");
                            if (owner == null || sender == null || text == null || text.isEmpty()) continue;
                            UUID messageId = parseUuid(rs.getString("id"));
                            if (messageId == null) messageId = UUID.randomUUID();
                            String senderName = rs.getString("sender_name");
                            if (senderName == null) senderName = namesOut.getOrDefault(sender, "未知");
                            String world = rs.getString("world");
                            if (world == null) world = "?";
                            VisitorMessage message = new VisitorMessage(messageId, sender, senderName, text,
                                    rs.getLong("created"), rs.getInt("is_read") == 1,
                                    parseUuid(rs.getString("territory_id")), world,
                                    rs.getInt("x"), rs.getInt("y"), rs.getInt("z"));
                            mailboxesOut.computeIfAbsent(owner, k -> new ArrayList<>()).add(message);
                        }
                    }
                    try (ResultSet rs = st.executeQuery("SELECT uuid, name FROM territory_names")) {
                        while (rs.next()) {
                            try {
                                namesOut.put(UUID.fromString(rs.getString("uuid")), rs.getString("name"));
                            } catch (IllegalArgumentException ignored) {
                            }
                        }
                    }
                }
                int maxMail = plugin.getConfig().getInt("mailbox.max-per-owner", 50);
                for (Map.Entry<UUID, List<VisitorMessage>> e : mailboxesOut.entrySet()) {
                    List<VisitorMessage> box = e.getValue();
                    box.sort(Comparator.comparingLong(VisitorMessage::getCreatedAt));
                    if (maxMail > 0 && box.size() > maxMail) {
                        e.setValue(new ArrayList<>(box.subList(box.size() - maxMail, box.size())));
                    }
                }
                for (Territory t : map.values()) {
                    if (t.getChunks().isEmpty()) {
                        plugin.getLogger().warning("领地 " + t.getId() + " 没有区块记录，已跳过。");
                        continue;
                    }
                    out.add(t);
                }
            } catch (SQLException ex) {
                plugin.getLogger().severe("读取领地数据失败: " + ex.getMessage());
            }
        }
    }

    private static Territory lookup(Map<UUID, Territory> map, String idStr) {
        return map.get(parseUuid(idStr));
    }

    private static UUID parseUuid(String text) {
        if (text == null) return null;
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    /* ========================= 增量写入 ========================= */

    /** 异步线程调用：事务内完成删除 + 脏领地 upsert + 脏留言箱重建 + 名字 upsert */
    public void save(Collection<TerritoryRow> rows, Set<UUID> removed,
                     Map<UUID, String> names, Map<UUID, List<VisitorMessage>> mailboxes) {
        synchronized (lock) {
            if (!ensureConnection()) return;
            try {
                boolean auto = conn.getAutoCommit();
                conn.setAutoCommit(false);
                try {
                    for (UUID id : removed) deleteTerritory(id);
                    for (TerritoryRow row : rows) {
                        upsertTerritory(row);
                        replaceChunks(row);
                        replaceMembers(row);
                        replaceModules(row);
                        replaceLinks(row);
                        replaceBlockRules(row);
                    }
                    for (Map.Entry<UUID, List<VisitorMessage>> e : mailboxes.entrySet()) {
                        replaceMailbox(e.getKey(), e.getValue());
                    }
                    for (Map.Entry<UUID, String> e : names.entrySet()) {
                        upsertName(e.getKey(), e.getValue());
                    }
                    conn.commit();
                } catch (SQLException ex) {
                    try {
                        conn.rollback();
                    } catch (SQLException ignored) {
                    }
                    plugin.getLogger().severe("写入领地数据失败（已回滚）: " + ex.getMessage());
                } finally {
                    try {
                        conn.setAutoCommit(auto);
                    } catch (SQLException ignored) {
                    }
                }
            } catch (SQLException ex) {
                plugin.getLogger().severe("写入领地数据失败: " + ex.getMessage());
            }
        }
    }

    private void upsertTerritory(TerritoryRow r) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("UPDATE territory_data SET owner=?, owner_name=?, world=?, created=?, has_tp=?, tp_x=?, tp_y=?, tp_z=?, tp_yaw=?, tp_pitch=?, greeting_trusted=?, greeting_visitor=?, greeting_blacklist=? WHERE id=?")) {
            ps.setString(1, r.owner.toString());
            ps.setString(2, r.ownerName);
            ps.setString(3, r.world);
            ps.setLong(4, r.created);
            ps.setInt(5, r.hasTp ? 1 : 0);
            ps.setDouble(6, r.tpX);
            ps.setDouble(7, r.tpY);
            ps.setDouble(8, r.tpZ);
            ps.setDouble(9, r.tpYaw);
            ps.setDouble(10, r.tpPitch);
            ps.setString(11, r.greetingTrusted);
            ps.setString(12, r.greetingVisitor);
            ps.setString(13, r.greetingBlacklist);
            ps.setString(14, r.id.toString());
            if (ps.executeUpdate() > 0) return;
        }
        try (PreparedStatement ps = conn.prepareStatement("INSERT INTO territory_data (id, owner, owner_name, world, created, has_tp, tp_x, tp_y, tp_z, tp_yaw, tp_pitch, greeting_trusted, greeting_visitor, greeting_blacklist) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, r.id.toString());
            ps.setString(2, r.owner.toString());
            ps.setString(3, r.ownerName);
            ps.setString(4, r.world);
            ps.setLong(5, r.created);
            ps.setInt(6, r.hasTp ? 1 : 0);
            ps.setDouble(7, r.tpX);
            ps.setDouble(8, r.tpY);
            ps.setDouble(9, r.tpZ);
            ps.setDouble(10, r.tpYaw);
            ps.setDouble(11, r.tpPitch);
            ps.setString(12, r.greetingTrusted);
            ps.setString(13, r.greetingVisitor);
            ps.setString(14, r.greetingBlacklist);
            ps.executeUpdate();
        }
    }

    private void replaceChunks(TerritoryRow r) throws SQLException {
        try (PreparedStatement del = conn.prepareStatement("DELETE FROM territory_chunks WHERE territory_id=?")) {
            del.setString(1, r.id.toString());
            del.executeUpdate();
        }
        if (r.chunks.length == 0) return;
        try (PreparedStatement ins = conn.prepareStatement("INSERT INTO territory_chunks (territory_id, chunk_x, chunk_z) VALUES (?,?,?)")) {
            for (long packed : r.chunks) {
                ins.setString(1, r.id.toString());
                ins.setInt(2, TerritoryManager.unpackX(packed));
                ins.setInt(3, TerritoryManager.unpackZ(packed));
                ins.addBatch();
            }
            ins.executeBatch();
        }
    }

    private void replaceMembers(TerritoryRow r) throws SQLException {
        try (PreparedStatement del = conn.prepareStatement("DELETE FROM territory_members WHERE territory_id=?")) {
            del.setString(1, r.id.toString());
            del.executeUpdate();
        }
        if (r.whitelist.length == 0 && r.blacklist.length == 0) return;
        try (PreparedStatement ins = conn.prepareStatement("INSERT INTO territory_members (territory_id, player, role) VALUES (?,?,?)")) {
            for (UUID u : r.whitelist) {
                ins.setString(1, r.id.toString());
                ins.setString(2, u.toString());
                ins.setString(3, "W");
                ins.addBatch();
            }
            for (UUID u : r.blacklist) {
                ins.setString(1, r.id.toString());
                ins.setString(2, u.toString());
                ins.setString(3, "B");
                ins.addBatch();
            }
            ins.executeBatch();
        }
    }

    private void replaceModules(TerritoryRow r) throws SQLException {
        try (PreparedStatement del = conn.prepareStatement("DELETE FROM territory_modules WHERE territory_id=?")) {
            del.setString(1, r.id.toString());
            del.executeUpdate();
        }
        if (r.purchased.length == 0) return;
        try (PreparedStatement ins = conn.prepareStatement("INSERT INTO territory_modules (territory_id, module, enabled) VALUES (?,?,?)")) {
            for (String m : r.purchased) {
                ins.setString(1, r.id.toString());
                ins.setString(2, m);
                ins.setInt(3, contains(r.enabled, m) ? 1 : 0);
                ins.addBatch();
            }
            ins.executeBatch();
        }
    }

    private void replaceLinks(TerritoryRow r) throws SQLException {
        try (PreparedStatement del = conn.prepareStatement("DELETE FROM territory_links WHERE territory_id=?")) {
            del.setString(1, r.id.toString());
            del.executeUpdate();
        }
        if (r.links.length == 0) return;
        try (PreparedStatement ins = conn.prepareStatement("INSERT INTO territory_links (id, territory_id, source, target, mode, auto_close, enabled, created) VALUES (?,?,?,?,?,?,?,?)")) {
            for (LinkRow link : r.links) {
                ins.setString(1, link.id);
                ins.setString(2, r.id.toString());
                ins.setString(3, link.source);
                ins.setString(4, link.target);
                ins.setString(5, link.mode);
                ins.setInt(6, link.autoClose);
                ins.setInt(7, link.enabled ? 1 : 0);
                ins.setLong(8, link.created);
                ins.addBatch();
            }
            ins.executeBatch();
        }
    }

    private void replaceBlockRules(TerritoryRow r) throws SQLException {
        try (PreparedStatement del = conn.prepareStatement("DELETE FROM territory_block_rules WHERE territory_id=?")) {
            del.setString(1, r.id.toString());
            del.executeUpdate();
        }
        if (r.blockRules.length == 0) return;
        try (PreparedStatement ins = conn.prepareStatement("INSERT INTO territory_block_rules (id, territory_id, block, access, created) VALUES (?,?,?,?,?)")) {
            for (BlockRuleRow rule : r.blockRules) {
                ins.setString(1, rule.id);
                ins.setString(2, r.id.toString());
                ins.setString(3, rule.block);
                ins.setString(4, rule.access);
                ins.setLong(5, rule.created);
                ins.addBatch();
            }
            ins.executeBatch();
        }
    }

    /** 留言箱按主人整体重建（每个主人最多几十条，代价很小） */
    private void replaceMailbox(UUID owner, List<VisitorMessage> messages) throws SQLException {
        try (PreparedStatement del = conn.prepareStatement("DELETE FROM territory_mailboxes WHERE owner=?")) {
            del.setString(1, owner.toString());
            del.executeUpdate();
        }
        if (messages == null || messages.isEmpty()) return;
        try (PreparedStatement ins = conn.prepareStatement("INSERT INTO territory_mailboxes (id, owner, sender, sender_name, message, created, is_read, territory_id, world, x, y, z) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)")) {
            for (VisitorMessage message : messages) {
                ins.setString(1, message.getId().toString());
                ins.setString(2, owner.toString());
                ins.setString(3, message.getSender().toString());
                ins.setString(4, message.getSenderName());
                ins.setString(5, message.getText());
                ins.setLong(6, message.getCreatedAt());
                ins.setInt(7, message.isRead() ? 1 : 0);
                ins.setString(8, message.getTerritoryId() != null ? message.getTerritoryId().toString() : null);
                ins.setString(9, message.getWorld());
                ins.setInt(10, message.getX());
                ins.setInt(11, message.getY());
                ins.setInt(12, message.getZ());
                ins.addBatch();
            }
            ins.executeBatch();
        }
    }

    private void deleteTerritory(UUID id) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM territory_chunks WHERE territory_id=?")) {
            ps.setString(1, id.toString());
            ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM territory_members WHERE territory_id=?")) {
            ps.setString(1, id.toString());
            ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM territory_modules WHERE territory_id=?")) {
            ps.setString(1, id.toString());
            ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM territory_links WHERE territory_id=?")) {
            ps.setString(1, id.toString());
            ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM territory_block_rules WHERE territory_id=?")) {
            ps.setString(1, id.toString());
            ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM territory_data WHERE id=?")) {
            ps.setString(1, id.toString());
            ps.executeUpdate();
        }
    }

    private void upsertName(UUID uuid, String name) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("UPDATE territory_names SET name=? WHERE uuid=?")) {
            ps.setString(1, name);
            ps.setString(2, uuid.toString());
            if (ps.executeUpdate() > 0) return;
        }
        try (PreparedStatement ps = conn.prepareStatement("INSERT INTO territory_names (uuid, name) VALUES (?,?)")) {
            ps.setString(1, uuid.toString());
            ps.setString(2, name);
            ps.executeUpdate();
        }
    }

    private static boolean contains(String[] arr, String value) {
        for (String s : arr) {
            if (s.equals(value)) return true;
        }
        return false;
    }

    /* ========================= 关闭 ========================= */

    public void close() {
        synchronized (lock) {
            if (conn == null) return;
            try {
                conn.close();
            } catch (SQLException ignored) {
            }
            conn = null;
        }
    }
}
