package com.lcxws.territory;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * 一条访客留言：非领主玩家在领地内留给领主的话。
 *
 * <p>留言存放在领主（主人）名下的“留言箱”里，而不是随领地合并/拆分迁移，
 * 这样领地拆分、放弃都不会丢失留言。留言里保存发送时的领地坐标快照，方便领主定位。
 */
public class VisitorMessage {

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private final UUID id;
    private final UUID sender;
    private final String senderName;
    private final String text;
    private final long createdAt;
    private boolean read;
    private final UUID territoryId;
    private final String world;
    private final int x;
    private final int y;
    private final int z;

    public VisitorMessage(UUID id, UUID sender, String senderName, String text, long createdAt,
                          boolean read, UUID territoryId, String world, int x, int y, int z) {
        this.id = id != null ? id : UUID.randomUUID();
        this.sender = sender;
        this.senderName = senderName != null ? senderName : "未知";
        this.text = text != null ? text : "";
        this.createdAt = createdAt > 0 ? createdAt : System.currentTimeMillis();
        this.read = read;
        this.territoryId = territoryId;
        this.world = world != null ? world : "?";
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /** 在领地 t 内由 sender 发送的新留言（带发送坐标） */
    public static VisitorMessage create(Territory t, UUID sender, String senderName, String text,
                                        int x, int y, int z) {
        return new VisitorMessage(UUID.randomUUID(), sender, senderName, text,
                System.currentTimeMillis(), false, t.getId(), t.getWorld(), x, y, z);
    }

    public UUID getId() {
        return id;
    }

    public UUID getSender() {
        return sender;
    }

    public String getSenderName() {
        return senderName;
    }

    public String getText() {
        return text;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public boolean isRead() {
        return read;
    }

    public void setRead(boolean read) {
        this.read = read;
    }

    public UUID getTerritoryId() {
        return territoryId;
    }

    public String getWorld() {
        return world;
    }

    public int getX() {
        return x;
    }

    public int getY() {
        return y;
    }

    public int getZ() {
        return z;
    }

    /** 留言时间，格式 MM-dd HH:mm */
    public String timeText() {
        return TIME_FORMAT.format(Instant.ofEpochMilli(createdAt));
    }

    /** 留言地点，例如 "world 120,64,-30" */
    public String territoryLabel() {
        return world + " " + x + "," + y + "," + z;
    }
}
