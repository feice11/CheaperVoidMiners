package com.jdz.vmd.mixin;

import static bwcrossmod.galacticgreg.MTEVoidMinerBase.COPIED_DATA_IDENTIFIER;
import static net.minecraftforge.common.util.Constants.NBT.TAG_BYTE;
import static net.minecraftforge.common.util.Constants.NBT.TAG_COMPOUND;
import static net.minecraftforge.common.util.Constants.NBT.TAG_INT;
import static net.minecraftforge.common.util.Constants.NBT.TAG_LIST;
import static net.minecraftforge.common.util.Constants.NBT.TAG_SHORT;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.cleanroommc.modularui.utils.item.ItemStackHandler;

import bwcrossmod.galacticgreg.VoidMinerUtility.DropMap;
import gregtech.api.util.GTUtility.ItemId;

/** 普通矿机的行身份、有效矿表及 GT 数据棒格式。槽号只对一次排序后的面板有效。 */
public final class OrdinaryMinerFilter {

    private OrdinaryMinerFilter() {}

    /** 空表的分布未初始化，不能交给 GT 或 GTNL 的 nextOre。 */
    public static boolean usable(DropMap map) {
        return map != null && map.getOres() != null && map.getOres().length > 0 && map.getTotalWeight() > 0;
    }

    /** 实际注册表身份优先于槽位预览；不为未知、歧义或空表签发数据棒。 */
    public static <T> String dimension(Map<String, T> registry, T active) {
        if (active == null) return null;
        String name = null;
        for (Map.Entry<String, T> entry : registry.entrySet()) {
            if (entry.getValue() != active) continue;
            if (name != null) return null;
            name = entry.getKey();
        }
        return valid(name) ? name : null;
    }

    /** GT 与 GTNL 未解析维度时使用的哨兵不是唯一身份。 */
    private static boolean valid(String name) {
        return name != null && !name.isEmpty() && !"unknown".equals(name) && !"iiznotdefined".equals(name);
    }

    /** getStacks 每次创建新列表；逐槽检查原引用才能识别同一个 handler 上的 setSize 重置。 */
    public static boolean changed(List<ItemStack> saved, ItemStackHandler current) {
        if (saved.size() != current.getSlots()) return true;
        for (int i = 0; i < saved.size(); i++) {
            if (saved.get(i) != current.getStackInSlot(i)) return true;
        }
        return false;
    }

    /** 与 GT GUI 相同的稳定 metadata 排序；同 meta 仍按物品与 NBT 区分，绝不改动抽样数组。 */
    public static ItemStackHandler remap(List<ItemStack> selected, ItemId[] ores) {
        if (ores == null) return new ItemStackHandler(0);
        ItemId[] rows = ores.clone();
        Arrays.sort(rows, Comparator.comparingInt(ItemId::metaData));
        Set<ItemId> keys = new HashSet<>();
        for (ItemStack stack : selected) {
            if (stack != null) keys.add(ItemId.create(stack.getItem(), stack.getItemDamage(), stack.getTagCompound()));
        }
        ItemStackHandler result = new ItemStackHandler(rows.length);
        for (int i = 0; i < rows.length; i++) {
            ItemId row = rows[i];
            if (keys.contains(ItemId.create(row.item(), row.metaData(), row.nbt()))) {
                result.setStackInSlot(i, row.getItemStack());
            }
        }
        return result;
    }

    /** GT 允许复制空勾选和黑白名单模式；仅在确有生效表时写入。 */
    public static NBTTagCompound copy(String name, ItemStackHandler selected, boolean blacklist) {
        if (!valid(name)) return null;
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("type", COPIED_DATA_IDENTIFIER);
        tag.setString("dimension", name);
        tag.setTag(
            "selected",
            selected.serializeNBT()
                .copy());
        tag.setBoolean("blacklist", blacklist);
        return tag;
    }

    /** 只接收本表注册名或其旧 GT 标识，逐条解析，不按不可信 Size 分配内存。 */
    public static ItemStackHandler read(NBTTagCompound tag, String name, String legacy, ItemId[] ores) {
        if (!valid(name) || tag == null
            || !COPIED_DATA_IDENTIFIER.equals(tag.getString("type"))
            || !tag.hasKey("blacklist", TAG_BYTE)) return null;
        String source = tag.getString("dimension");
        if (!name.equals(source) && !(valid(legacy) && legacy.equals(source))) return null;
        NBTTagCompound data = tag.getCompoundTag("selected");
        int size = data.getInteger("Size");
        if (!data.hasKey("Size", TAG_INT) || size < 0 || !data.hasKey("Items", TAG_LIST)) return null;
        NBTTagList items = data.getTagList("Items", TAG_COMPOUND);
        if (items.tagCount() != ((NBTTagList) data.getTag("Items")).tagCount() || items.tagCount() > size) return null;
        Set<Integer> slots = new HashSet<>();
        ItemStackHandler decoded = new ItemStackHandler(items.tagCount());
        for (int i = 0; i < items.tagCount(); i++) {
            NBTTagCompound item = items.getCompoundTagAt(i);
            int slot = item.getInteger("Slot");
            if (!item.hasKey("Slot", TAG_INT) || slot < 0
                || slot >= size
                || !slots.add(slot)
                || !item.hasKey("id", TAG_SHORT)
                || !item.hasKey("Damage", TAG_SHORT)
                || item.getInteger("Count") <= 0) return null;
            ItemStack stack = ItemStack.loadItemStackFromNBT(item);
            if (stack == null) return null;
            decoded.setStackInSlot(i, stack);
        }
        ItemStackHandler result = remap(decoded.getStacks(), ores);
        if (items.tagCount() > 0 && result.getStacks()
            .stream()
            .allMatch(stack -> stack == null)) return null;
        return result;
    }
}
