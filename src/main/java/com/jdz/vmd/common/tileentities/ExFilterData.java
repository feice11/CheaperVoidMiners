package com.jdz.vmd.common.tileentities;

import static bwcrossmod.galacticgreg.MTEVoidMinerBase.COPIED_DATA_IDENTIFIER;
import static net.minecraftforge.common.util.Constants.NBT.TAG_BYTE;
import static net.minecraftforge.common.util.Constants.NBT.TAG_COMPOUND;
import static net.minecraftforge.common.util.Constants.NBT.TAG_INT;
import static net.minecraftforge.common.util.Constants.NBT.TAG_SHORT;

import java.util.HashSet;
import java.util.Set;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

/** EX 数据棒沿用 GT 的字段和 MUI 槽位格式；只传递当前矿表的非空勾选。 */
final class ExFilterData {

    /** 含 EX 独有条目的数据棒类型。GT 和 GTNL 的普通矿机只认 voidMiner，会拒绝粘贴并保留原过滤配置。 */
    static final String EX_DATA_IDENTIFIER = "cheapervoidminers.exVoidMiner";

    private ExFilterData() {}

    /**
     * 用矿表注册名而非所在世界或方块缩写写棒，深拷贝以断开堆栈附加 NBT 的引用。
     * exclusive 表示勾选含普通矿机没有的条目，此时改用 EX 专属类型。
     */
    static NBTTagCompound copy(String dimension, NBTTagCompound selection, boolean blacklist, boolean exclusive) {
        if (!validDimension(dimension) || selection.getTagList("Items", TAG_COMPOUND)
            .tagCount() == 0) return null;
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("type", exclusive ? EX_DATA_IDENTIFIER : COPIED_DATA_IDENTIFIER);
        tag.setString("dimension", dimension);
        tag.setTag("selected", selection.copy());
        tag.setBoolean("blacklist", blacklist);
        return tag;
    }

    /** GTNL 的 unknown 和未注册的 GT 标识并不唯一，不能用来判断两张矿表相同。 */
    private static boolean validDimension(String dimension) {
        return dimension != null && !dimension.isEmpty()
            && !"unknown".equals(dimension)
            && !"iiznotdefined".equals(dimension);
    }

    /** EX 之间两种类型通用，旧版 EX 写的 voidMiner 数据棒仍可读取。 */
    private static boolean isFilterType(String type) {
        return COPIED_DATA_IDENTIFIER.equals(type) || EX_DATA_IDENTIFIER.equals(type);
    }

    /**
     * 旧 GT 使用目标定义的 getDimIdentifier，GTNL 使用矿表名。先验证全部槽位，再交给临时 handler；
     * EX 不按槽号匹配，因此压紧稀疏槽，避免直接按外部声明的 Size 分配内存。
     */
    static NBTTagCompound readSelection(NBTTagCompound tag, String dimension, String targetIdentifier) {
        if (tag == null || !validDimension(dimension)
            || !isFilterType(tag.getString("type"))
            || !tag.hasKey("blacklist", TAG_BYTE)) return null;
        String source = tag.getString("dimension");
        if (!dimension.equals(source) && !(validDimension(targetIdentifier) && targetIdentifier.equals(source))) {
            return null;
        }
        NBTTagCompound selection = tag.getCompoundTag("selected");
        NBTTagList items = selection.getTagList("Items", TAG_COMPOUND);
        int size = selection.getInteger("Size");
        if (!selection.hasKey("Size", TAG_INT) || items.tagCount() == 0 || items.tagCount() > size) return null;
        Set<Integer> slots = new HashSet<>();
        NBTTagList compact = new NBTTagList();
        for (int i = 0; i < items.tagCount(); i++) {
            NBTTagCompound item = items.getCompoundTagAt(i);
            int slot = item.getInteger("Slot");
            if (!item.hasKey("Slot", TAG_INT) || slot < 0
                || slot >= size
                || !slots.add(slot)
                || !item.hasKey("id", TAG_SHORT)
                || !item.hasKey("Damage", TAG_SHORT)
                || !(item.hasKey("Count", TAG_INT) || item.hasKey("Count", TAG_BYTE))
                || item.getInteger("Count") <= 0) {
                return null;
            }
            NBTTagCompound entry = (NBTTagCompound) item.copy();
            entry.setInteger("Slot", i);
            compact.appendTag(entry);
        }
        NBTTagCompound result = new NBTTagCompound();
        result.setInteger("Size", items.tagCount());
        result.setTag("Items", compact);
        return result;
    }
}
