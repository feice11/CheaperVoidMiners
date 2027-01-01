package com.jdz.vmd.common.tileentities;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.ToIntFunction;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import gregtech.api.util.GTUtility.ItemId;

/** EX 已经采出、还没放进输出总线的矿石。过滤在放进来之前完成，这里的每一个都要交给玩家。 */
final class ExOreBacklog {

    private static final Logger LOG = LogManager.getLogger("CheaperVoidMiners");

    private static final String ORES = "vmd$exPendingOres";
    /** 不能叫 Count，那是物品堆叠自己的键，只有一个字节。 */
    private static final String AMOUNT = "Amount";

    /** 两次尝试的间隔。GT 的输出总线每 8 tick 向外送一次。 */
    static final int RETRY_INTERVAL_TICKS = 8;

    private final Map<ItemId, Long> ores = new LinkedHashMap<>();
    private long nextAttempt = Long.MIN_VALUE;

    void add(ItemStack ore) {
        add(ore, ore.stackSize);
    }

    private void add(ItemStack ore, long amount) {
        if (amount > 0) ores.merge(ItemId.create(ore), amount, ExOreBacklog::saturatedAdd);
    }

    long total() {
        long total = 0;
        for (long amount : ores.values()) total = saturatedAdd(total, amount);
        return total;
    }

    boolean isEmpty() {
        return ores.isEmpty();
    }

    boolean isDue(long tick) {
        return !ores.isEmpty() && tick >= nextAttempt;
    }

    /**
     * 依次交出每种矿石，只扣减实际收下的数量。
     *
     * @param bus 尝试放入一组，返回收下的数量，可能改动传入的堆叠
     * @return 是否放进了至少一个
     */
    boolean drain(long tick, ToIntFunction<ItemStack> bus) {
        nextAttempt = tick + RETRY_INTERVAL_TICKS;
        boolean moved = false;
        for (Iterator<Map.Entry<ItemId, Long>> it = ores.entrySet()
            .iterator(); it.hasNext();) {
            final Map.Entry<ItemId, Long> ore = it.next();
            long remaining = ore.getValue();
            while (remaining > 0) {
                final int offered = (int) Math.min(remaining, Integer.MAX_VALUE);
                final int accepted = bus.applyAsInt(
                    ore.getKey()
                        .getItemStack(offered));
                if (accepted < 0 || accepted > offered) {
                    throw new IllegalStateException("Invalid ore transfer: " + accepted + "/" + offered);
                }
                remaining -= accepted;
                moved |= accepted > 0;
                if (accepted < offered) break;
            }
            if (remaining == 0) it.remove();
            else ore.setValue(remaining);
        }
        return moved;
    }

    /** 没有积压时不留标签，拆下的控制器才能正常堆叠。 */
    void save(NBTTagCompound tag) {
        if (ores.isEmpty()) {
            tag.removeTag(ORES);
            return;
        }
        final NBTTagList list = new NBTTagList();
        for (Map.Entry<ItemId, Long> ore : ores.entrySet()) {
            final NBTTagCompound entry = ore.getKey()
                .getItemStack(1)
                .writeToNBT(new NBTTagCompound());
            entry.setLong(AMOUNT, ore.getValue());
            list.appendTag(entry);
        }
        tag.setTag(ORES, list);
    }

    void load(NBTTagCompound tag) {
        ores.clear();
        nextAttempt = Long.MIN_VALUE;
        final NBTTagList list = tag.getTagList(ORES, Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < list.tagCount(); i++) {
            final NBTTagCompound entry = list.getCompoundTagAt(i);
            final ItemStack ore = ItemStack.loadItemStackFromNBT(entry);
            if (ore == null) LOG.error("Saved EX ore no longer exists: {}", entry);
            else add(ore, entry.getLong(AMOUNT));
        }
    }

    /** 物品提示用，不需要还原物品。tag 可以为 null。 */
    static long savedTotal(NBTTagCompound tag) {
        if (tag == null) return 0;
        long total = 0;
        final NBTTagList list = tag.getTagList(ORES, Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < list.tagCount(); i++) {
            total = saturatedAdd(
                total,
                Math.max(
                    0,
                    list.getCompoundTagAt(i)
                        .getLong(AMOUNT)));
        }
        return total;
    }

    /** 两个加数都不为负。 */
    private static long saturatedAdd(long a, long b) {
        return a > Long.MAX_VALUE - b ? Long.MAX_VALUE : a + b;
    }
}
