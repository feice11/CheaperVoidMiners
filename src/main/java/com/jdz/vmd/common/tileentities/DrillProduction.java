package com.jdz.vmd.common.tileentities;

import static gregtech.api.enums.VoltageIndex.LV;
import static gregtech.api.enums.VoltageIndex.MAX;

import com.jdz.vmd.mixin.mixins.DrillProductionRecordInvoker;

import gregtech.common.tileentities.machines.multi.drone.production.RecordUtil;

/** 两台钻机的产量倍率；机器阶级从 0 起，钻头阶级 -1 表示未安装。 */
final class DrillProduction {

    static final int BASE_OUTPUT_MB = 1000;
    static final int INFINITY_RUNG = 4;

    /** 流体在第 16 次翻倍后改为线性增长，使所有合法周期都能用 GT 的单个 FluidStack 表示。 */
    private static final int FLUID_DOUBLING_LIMIT = 16;
    private static final long FLUID_STEP_MB = (long) BASE_OUTPUT_MB << FLUID_DOUBLING_LIMIT;

    private DrillProduction() {}

    /** 仅有效供电档位才可索引电压表。 */
    static boolean hasPowerTier(int tier) {
        return tier >= LV && tier <= MAX;
    }

    /** 铁钻头起每阶翻倍，无钻头倍率为 1。 */
    static long drillBonus(int rung) {
        return 1L << drillBits(rung);
    }

    private static int drillBits(int rung) {
        return rung + 1;
    }

    /** 按机器、电压与钻头合计原始翻倍次数；超过阈值后，每增加一位仅增加一份阈值产量。 */
    static long fluidAmount(int machineRung, int energyTier, int drillRung) {
        if (!hasPowerTier(energyTier)) return 0;
        int voltageBits = (machineRung == INFINITY_RUNG ? 2 : 1) * (energyTier - LV + 1);
        int bits = 3 * machineRung + voltageBits + drillBits(drillRung);
        if (bits <= FLUID_DOUBLING_LIMIT) return (long) BASE_OUTPUT_MB << bits;
        return FLUID_STEP_MB * (1 + bits - FLUID_DOUBLING_LIMIT);
    }

    /** 气体电压差每档 ×4；独立叠加钻头和原有每次无损超频 ×2，最后按批量放大。 */
    static long gasAmount(long base, int tierDifference, int drillRung, int overclocks, int batch) {
        long amount = saturatingShift(base, 2 * Math.max(0, tierDifference) + overclocks + drillBits(drillRung));
        return amount > Long.MAX_VALUE / batch ? Long.MAX_VALUE : amount * batch;
    }

    /** 与 GT 的负耗能记账约定一致；极端批量超出 long 时不能回绕成发电。 */
    static long gasCycleEnergy(long euPerTick, int ticks) {
        if (ticks <= 0) throw new IllegalArgumentException("Invalid gas cycle duration: " + ticks);
        if (euPerTick < Long.MIN_VALUE / ticks) return Long.MIN_VALUE;
        if (euPerTick > Long.MAX_VALUE / ticks) return Long.MAX_VALUE;
        return euPerTick * ticks;
    }

    /** 一次完工只更新两个原生统计键，工作量不随气体数量增长。 */
    static void recordGasCycle(DrillProductionRecordInvoker recorder, long energy, long fluidKey, long amount) {
        recorder.vmd$invokeAddValue(RecordUtil.packEnergy(), energy);
        recorder.vmd$invokeAddValue(fluidKey, amount);
    }

    /** 极端倍率下饱和而不回绕；超频耗电也使用相同的饱和规则。 */
    static long saturatingShift(long base, int bits) {
        if (base <= 0) return 0;
        if (bits >= Long.SIZE || base > (Long.MAX_VALUE >> bits)) return Long.MAX_VALUE;
        return base << bits;
    }
}
