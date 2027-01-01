package com.jdz.vmd.common.tileentities;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import net.minecraft.item.ItemStack;

import gregtech.api.enums.VoltageIndex;
import gregtech.api.util.GTUtility.ItemId;

/** EX 每轮的产量、抽矿次数和合并输出。 */
final class ExMinerYield {

    /** EX 的基础倍率，乘在 GT 的机型和气体倍率之上。 */
    private static final int BASE = 16;

    private ExMinerYield() {}

    /** EX I、II、III 分别为 8、16、32 次。 */
    static int drawsPerRound(int machineMultiplier) {
        return 2 * machineMultiplier;
    }

    /** 电压每升一档的产量倍率。 */
    static int voltageBoost(int minTier) {
        return minTier == VoltageIndex.IV ? 6 : 4;
    }

    /** 每轮产量。GT 的机型倍率每级只有 ×2，这里再乘 32，凑成每级 ×64。 */
    static int amount(int raw, int minTier, int energyTier) {
        long value = (long) raw * BASE;
        for (int tier = VoltageIndex.LV; tier < minTier; tier += 2) {
            value = Math.min(Integer.MAX_VALUE, value * 32);
        }
        for (int tier = minTier; tier < energyTier; tier++) {
            value = Math.min(Integer.MAX_VALUE, value * voltageBoost(minTier));
        }
        return (int) Math.min(Integer.MAX_VALUE, value);
    }

    /** 积压超过 16 轮的产量时不开始新的一批，所以积压不会一直增加。 */
    static long backlogLimit(int amountPerRound) {
        return (long) amountPerRound * ExMinerCycle.BATCH_ROLLS;
    }

    /** 每轮产量平分给各次抽矿，余数逐个分给前几次。被过滤的份额直接丢弃。 */
    static void distribute(int amountPerRound, int rounds, int drawsPerRound, Supplier<ItemStack> nextOre,
        Predicate<ItemStack> keep, Consumer<ItemStack> output) {
        final int share = amountPerRound / drawsPerRound;
        final int remainder = amountPerRound % drawsPerRound;
        final Map<ItemId, Long> totals = new LinkedHashMap<>();
        for (int round = 0; round < rounds; round++) {
            for (int draw = 0; draw < drawsPerRound; draw++) {
                final ItemStack ore = nextOre.get();
                if (ore == null || !keep.test(ore)) continue;
                final int amount = share + (draw < remainder ? 1 : 0);
                if (amount == 0) continue;
                // 过滤时按材料归类，输出时要区分物品、元数据和 NBT。
                final ItemId id = ItemId.create(ore.getItem(), ore.getItemDamage(), ore.getTagCompound());
                totals.merge(id, (long) amount, Long::sum);
            }
        }

        // output 可能改动传入的堆叠，所以先记下数量再扣减。
        for (Map.Entry<ItemId, Long> entry : totals.entrySet()) {
            final ItemId id = entry.getKey();
            long remaining = entry.getValue();
            while (remaining > 0) {
                final int size = (int) Math.min(remaining, Integer.MAX_VALUE);
                output.accept(id.getItemStack(size));
                remaining -= size;
            }
        }
    }
}
