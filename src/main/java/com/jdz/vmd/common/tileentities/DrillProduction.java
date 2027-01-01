package com.jdz.vmd.common.tileentities;

import static gregtech.api.enums.VoltageIndex.HV;
import static gregtech.api.enums.VoltageIndex.LV;
import static gregtech.api.enums.VoltageIndex.MAX;
import static gregtech.api.enums.VoltageIndex.UMV;

import com.jdz.vmd.mixin.mixins.DrillProductionRecordInvoker;

import gregtech.common.tileentities.machines.multi.drone.production.RecordUtil;

/** 两种钻机的产量计算。机器阶级从 0 开始，钻头阶级 -1 表示没有钻头。 */
final class DrillProduction {

    static final int BASE_OUTPUT_MB = 1000;
    /** 虚空流体钻机 IV。 */
    private static final int NAQUADAH_RUNG = 3;
    static final int INFINITY_RUNG = 4;

    private DrillProduction() {}

    static boolean hasPowerTier(int tier) {
        return tier >= LV && tier <= MAX;
    }

    /** IV 型的电压倍率到 UMV 就封顶，再高只会多耗电，所以最高按 UMV 运行。 */
    static int usefulTier(int machineRung, int energyTier) {
        return machineRung == NAQUADAH_RUNG ? Math.min(energyTier, UMV) : energyTier;
    }

    /** 铁钻头 ×2，之后每阶翻倍，没有钻头为 1。 */
    static long drillBonus(int rung) {
        return 1L << drillBits(rung);
    }

    private static int drillBits(int rung) {
        return rung + 1;
    }

    /** 虚空流体钻机每 100 tick 的产量。机器每阶 ×4，电压倍率用分数计算，只在最后取整。 */
    static long fluidAmount(int machineRung, int energyTier, int drillRung) {
        if (!hasPowerTier(energyTier)) return 0;
        long base = BASE_OUTPUT_MB * drillBonus(drillRung) << (2 * machineRung);
        if (machineRung == INFINITY_RUNG) {
            // V 型每档 ×5/2。最大值 1000 × 256 × 32 × 5^14 仍在 long 范围内。
            long numerator = base;
            for (int tier = LV; tier <= energyTier; tier++) numerator *= 5;
            return numerator / (1L << energyTier);
        }

        // LV 到 HV 每档 ×2，之后 I 至 III 型每档 ×3/2，IV 型每档 ×7/4。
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

    /** 气体钻机每批的产量。电压每高一档 ×2，高 6 档起固定 ×48，其余倍率没有上限。 */
    static long gasAmount(long base, int tierDifference, int drillRung, boolean overclocked, int batch) {
        long voltageMultiplier = tierDifference >= 6 ? 48L : 1L << Math.max(0, tierDifference);
        int bits = drillBits(drillRung) + (overclocked ? 1 : 0);
        long amount = saturatingShift(base, bits);
        long multiplier = voltageMultiplier * batch;
        return amount > Long.MAX_VALUE / multiplier ? Long.MAX_VALUE : amount * multiplier;
    }

    /** 一批的耗电，负数表示消耗。超出 long 时取边界值，避免变成发电。 */
    static long gasCycleEnergy(long euPerTick, int ticks) {
        if (ticks <= 0) throw new IllegalArgumentException("Invalid gas cycle duration: " + ticks);
        if (euPerTick < Long.MIN_VALUE / ticks) return Long.MIN_VALUE;
        if (euPerTick > Long.MAX_VALUE / ticks) return Long.MAX_VALUE;
        return euPerTick * ticks;
    }

    /** 补记一批气体的耗电和产量。 */
    static void recordGasCycle(DrillProductionRecordInvoker recorder, long energy, long fluidKey, long amount) {
        recorder.vmd$invokeAddValue(RecordUtil.packEnergy(), energy);
        recorder.vmd$invokeAddValue(fluidKey, amount);
    }

    /** 只补记产量，耗电由控制器另外记录。 */
    static void recordFluidCycle(DrillProductionRecordInvoker recorder, long fluidKey, long amount) {
        recorder.vmd$invokeAddValue(fluidKey, amount);
    }

    /** 左移，超出 long 时取最大值。 */
    private static long saturatingShift(long base, int bits) {
        if (base <= 0) return 0;
        if (bits >= Long.SIZE || base > (Long.MAX_VALUE >> bits)) return Long.MAX_VALUE;
        return base << bits;
    }
}
