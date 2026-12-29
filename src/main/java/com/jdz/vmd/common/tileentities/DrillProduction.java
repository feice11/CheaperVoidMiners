package com.jdz.vmd.common.tileentities;

import static gregtech.api.enums.VoltageIndex.HV;
import static gregtech.api.enums.VoltageIndex.LV;
import static gregtech.api.enums.VoltageIndex.MAX;
import static gregtech.api.enums.VoltageIndex.UMV;

import com.jdz.vmd.mixin.mixins.DrillProductionRecordInvoker;

import gregtech.common.tileentities.machines.multi.drone.production.RecordUtil;

/** 两台钻机的产量倍率；机器阶级从 0 起，钻头阶级 -1 表示未安装。 */
final class DrillProduction {

    static final int BASE_OUTPUT_MB = 1000;
    /** IV 型从 HV 之后使用独立的电压增长率和上限。 */
    private static final int NAQUADAH_RUNG = 3;
    static final int INFINITY_RUNG = 4;

    private DrillProduction() {}

    /** 仅有效供电档位才可索引电压表。 */
    static boolean hasPowerTier(int tier) {
        return tier >= LV && tier <= MAX;
    }

    /** IV 型的电压倍率到 UMV 已封顶，更高档只增加耗电，因此最高按 UMV 运行。 */
    static int usefulTier(int machineRung, int energyTier) {
        return machineRung == NAQUADAH_RUNG ? Math.min(energyTier, UMV) : energyTier;
    }

    /** 铁钻头起每阶翻倍，无钻头倍率为 1。 */
    static long drillBonus(int rung) {
        return 1L << drillBits(rung);
    }

    private static int drillBits(int rung) {
        return rung + 1;
    }

    /** 每 100 tick 产量。机器每阶 ×4，电压倍率保留为分数，计入钻头后仅在最后做一次整数除法。 */
    static long fluidAmount(int machineRung, int energyTier, int drillRung) {
        if (!hasPowerTier(energyTier)) return 0;
        long base = BASE_OUTPUT_MB * drillBonus(drillRung) << (2 * machineRung);
        if (machineRung == INFINITY_RUNG) {
            // V 型每档 ×5/2。满配时分子为 1000 × 256 × 32 × 5^14，仍在 long 范围内。
            long numerator = base;
            for (int tier = LV; tier <= energyTier; tier++) numerator *= 5;
            return numerator / (1L << energyTier);
        }

        // I~IV 型到 HV 每档翻倍，之后 I~III 型每档 ×3/2，IV 型每档 ×7/4。
        boolean naquadah = machineRung == NAQUADAH_RUNG;
        long numerator = 1L << Math.min(energyTier, HV);
        long denominator = 1;
        for (int tier = HV; tier < energyTier; tier++) {
            numerator *= naquadah ? 7 : 3;
            denominator *= naquadah ? 4 : 2;
        }
        long cap = naquadah ? 1024 : 512;
        return base * Math.min(numerator, cap * denominator) / denominator;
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

    /** long 供电下 GT 原生不统计能耗，控制器另行记入能耗，此处只补记流体产量。 */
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
