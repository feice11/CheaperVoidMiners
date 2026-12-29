package com.jdz.vmd.common.tileentities;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import net.minecraft.item.ItemStack;

import gregtech.api.enums.VoltageIndex;
import gregtech.api.util.GTUtility.ItemId;

/** EX 每轮先计算封顶总量，再独立抽矿并按整批合并交付。 */
final class ExMinerYield {

    /** GT 已计入机器档和气体，EX 在此基础上统一放大每轮产量。 */
    private static final int BASE = 16;

    private ExMinerYield() {}

    /** 每轮抽数只取决于机型，气体和电压只改变产量。 */
    static int drawsPerRound(int machineMultiplier) {
        return 2 * machineMultiplier;
    }

    /** EX I/II 每升一电压档 ×4，EX III ×6。 */
    static int voltageBoost(int minTier) {
        return minTier == VoltageIndex.IV ? 6 : 4;
    }

    /** 机器每升一级已有 GT ×2，故再乘 32，使总升级倍率恰为 64。 */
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

    /** 每轮把余数逐个分给靠前的抽次，空抽和被过滤的份额直接丢弃。 */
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
                // 过滤可按材料分组，交付必须保留具体物品、元数据和 NBT。
                final ItemId id = ItemId.create(ore.getItem(), ore.getItemDamage(), ore.getTagCompound());
                totals.merge(id, (long) amount, Long::sum);
            }
        }

        // 按首次命中顺序交付。GT 可能修改传入的堆，扣减量只取本次拆分前确定的值。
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
