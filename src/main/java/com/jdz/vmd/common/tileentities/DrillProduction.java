package com.jdz.vmd.common.tileentities;

import static gregtech.api.enums.VoltageIndex.LV;
import static gregtech.api.enums.VoltageIndex.MAX;

import com.jdz.vmd.mixin.mixins.DrillProductionRecordInvoker;

import gregtech.common.tileentities.machines.multi.drone.production.RecordUtil;

/** 两台钻机的产量倍率；机器阶级从 0 起，钻头阶级 -1 表示未安装。 */
final class DrillProduction {

    static final int BASE_OUTPUT_MB = 1000;
    static final int INFINITY_RUNG = 4;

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

    /**
     * 按机器、电压与钻头合计原始翻倍次数。满配（无尽机 MAX + 无尽钻头）为 2^45 × 1000，仍在 long 范围内；
     * 超过单个 FluidStack 上限的周期由控制器自管并分片交付。
     */
    static long fluidAmount(int machineRung, int energyTier, int drillRung) {
        if (!hasPowerTier(energyTier)) return 0;
        int voltageBits = (machineRung == INFINITY_RUNG ? 2 : 1) * (energyTier - LV + 1);
        int bits = 3 * machineRung + voltageBits + drillBits(drillRung);
        return (long) BASE_OUTPUT_MB << bits;
    }

    /** 气体电压差每档翻倍，第 6 档起封顶 ×48。钻头、一次无损超频和批量另行乘算。 */
    static long gasAmount(long base, int tierDifference, int drillRung, boolean overclocked, int batch) {
        long voltageMultiplier = tierDifference >= 6 ? 48L : 1L << Math.max(0, tierDifference);
        int bits = drillBits(drillRung) + (overclocked ? 1 : 0);
        long amount = saturatingShift(base, bits);
        long multiplier = voltageMultiplier * batch;
        return amount > Long.MAX_VALUE / multiplier ? Long.MAX_VALUE : amount * multiplier;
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

    /** 自管 long 周期完工时只记流体产量；周期能耗已由 GT 原生统计，不再重复写入。 */
    static void recordFluidCycle(DrillProductionRecordInvoker recorder, long fluidKey, long amount) {
        recorder.vmd$invokeAddValue(fluidKey, amount);
    }

    /** 极端产量倍率下饱和而不回绕。 */
    private static long saturatingShift(long base, int bits) {
        if (base <= 0) return 0;
        if (bits >= Long.SIZE || base > (Long.MAX_VALUE >> bits)) return Long.MAX_VALUE;
        return base << bits;
    }
}
