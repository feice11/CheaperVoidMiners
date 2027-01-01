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

/** EX 数据棒的读写，字段和槽位格式与 GT 相同。 */
final class ExFilterData {

    /** 勾选含贫矿时使用的类型。普通矿机只认 voidMiner，会拒绝粘贴并保留原有设置。 */
    static final String EX_DATA_IDENTIFIER = "cheapervoidminers.exVoidMiner";

    private ExFilterData() {}

    /** 写入的维度是矿表注册名。exclusive 表示勾选里有普通矿机没有的条目（贫矿）。 */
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

    /** GT 和 GTNL 会给不同的矿表写入这两个占位名，不能用来判断是不是同一张表。 */
    private static boolean validDimension(String dimension) {
        return dimension != null && !dimension.isEmpty()
            && !"unknown".equals(dimension)
            && !"iiznotdefined".equals(dimension);
    }

    /** 旧版 EX 只写 voidMiner，所以两种类型都能读。 */
    private static boolean isFilterType(String type) {
        return COPIED_DATA_IDENTIFIER.equals(type) || EX_DATA_IDENTIFIER.equals(type);
    }

    /**
     * 旧 GT 写 getDimIdentifier，GTNL 写矿表名，两种都接受。槽位有任何错误就返回 null。
     * EX 不看槽号，因此把空槽压紧，避免按外部给的 Size 分配内存。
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
