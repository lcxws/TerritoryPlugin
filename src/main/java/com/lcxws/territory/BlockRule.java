package com.lcxws.territory;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Openable;
import org.bukkit.block.data.type.Bed;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.Switch;
import org.bukkit.inventory.InventoryHolder;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/**
 * 一条“单方块交互权限”：把某个可交互方块（门/按钮/箱子/工作台等）的右键权限
 * 从领地默认规则中单独拿出来设置。
 *
 * <p>数据只保存方块坐标，不持有 Block/World 引用；方块被破坏时规则会被清理。
 */
public class BlockRule {

    /** 明确可交互、但不属于 Openable/Switch/InventoryHolder 的方块（按 1.20 名称） */
    private static final Set<Material> INTERACTABLE = EnumSet.of(
            Material.CRAFTING_TABLE, Material.ENCHANTING_TABLE,
            Material.ANVIL, Material.CHIPPED_ANVIL, Material.DAMAGED_ANVIL,
            Material.BEACON, Material.NOTE_BLOCK, Material.JUKEBOX,
            Material.CAKE, Material.CAULDRON, Material.WATER_CAULDRON,
            Material.LAVA_CAULDRON, Material.POWDER_SNOW_CAULDRON,
            Material.BELL, Material.LECTERN, Material.ENDER_CHEST,
            Material.RESPAWN_ANCHOR, Material.DAYLIGHT_DETECTOR,
            Material.COMPARATOR, Material.REPEATER, Material.COMPOSTER,
            Material.SMITHING_TABLE, Material.GRINDSTONE, Material.STONECUTTER,
            Material.LOOM, Material.CARTOGRAPHY_TABLE, Material.FLETCHING_TABLE,
            Material.BREWING_STAND, Material.CAMPFIRE, Material.SOUL_CAMPFIRE,
            Material.CHISELED_BOOKSHELF, Material.DECORATED_POT,
            Material.FLOWER_POT, Material.TRIPWIRE_HOOK, Material.TRIPWIRE,
            Material.DRAGON_EGG, Material.BEEHIVE, Material.BEE_NEST,
            Material.FARMLAND, Material.TNT, Material.END_PORTAL_FRAME);

    private final UUID id;
    private UUID territoryId;
    private final BlockKey block;
    private BlockAccess access;
    private final long createdAt;

    public BlockRule(UUID id, UUID territoryId, BlockKey block, BlockAccess access, long createdAt) {
        if (block == null) throw new IllegalArgumentException("block 不能为空");
        this.id = id != null ? id : UUID.randomUUID();
        this.territoryId = territoryId;
        this.block = block;
        this.access = access != null ? access : BlockAccess.TRUSTED;
        this.createdAt = createdAt > 0 ? createdAt : System.currentTimeMillis();
    }

    public static BlockRule create(UUID territoryId, BlockKey block, BlockAccess access) {
        return new BlockRule(UUID.randomUUID(), territoryId, block, access, System.currentTimeMillis());
    }

    public UUID getId() {
        return id;
    }

    public UUID getTerritoryId() {
        return territoryId;
    }

    public void setTerritoryId(UUID territoryId) {
        this.territoryId = territoryId;
    }

    public BlockKey getBlock() {
        return block;
    }

    public BlockAccess getAccess() {
        return access;
    }

    public void setAccess(BlockAccess access) {
        this.access = access != null ? access : BlockAccess.TRUSTED;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    /**
     * 规则使用的规范坐标：门的上下两半统一记在下半，床的头尾统一记在脚部。
     * 否则玩家右键上半门时查不到下半门设置的规则。
     */
    public static BlockKey keyOf(Block block) {
        if (block == null) return null;
        BlockData data = block.getBlockData();
        if (data instanceof Door door && door.getHalf() == Bisected.Half.TOP) {
            return BlockKey.of(block.getRelative(BlockFace.DOWN));
        }
        if (data instanceof Bed bed && bed.getPart() == Bed.Part.HEAD) {
            return BlockKey.of(block.getRelative(bed.getFacing().getOppositeFace()));
        }
        return BlockKey.of(block);
    }

    /**
     * 这个方块能否设置交互权限。只接受真正有右键行为的方块，
     * 避免把普通建筑方块误当成“交互方块”。
     */
    public static boolean isInteractable(Block block) {
        if (block == null) return false;
        BlockData data = block.getBlockData();
        if (data instanceof Openable || data instanceof Switch) return true;
        if (block.getState() instanceof InventoryHolder) return true;
        Material type = block.getType();
        if (INTERACTABLE.contains(type)) return true;
        String name = type.name();
        return name.endsWith("_BED")
                || name.endsWith("_CANDLE")
                || name.endsWith("_CANDLE_CAKE")
                || name.endsWith("_PRESSURE_PLATE");
    }
}
