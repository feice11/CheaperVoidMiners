package com.jdz.vmd.common.tileentities;

import org.jetbrains.annotations.Nullable;

import com.jdz.vmd.mixin.mixins.DrillProductionRecordInvoker;

import gregtech.common.tileentities.machines.multi.drone.production.ProductionRecord;

/** 虚空流体钻机的耗电和无人机中心统计。 */
final class VoidFluidDrillerPower {

    private VoidFluidDrillerPower() {}

    /** GT 的 lEUt 用负数表示耗电。 */
    static long signedEuPerTick(int tier) {
        return -ExMinerPower.baseEuPerTick(tier);
    }

    static long actualEuPerTick(long signedEuPerTick, int efficiency) {
        return ExMinerPower.actualEuPerTick(-signedEuPerTick, efficiency);
    }

    /** 溢出时抛出异常，避免记成发电。 */
    static long cycleEnergy(long signedEuPerTick, int ticks) {
        return Math.multiplyExact(signedEuPerTick, (long) ticks);
    }

    /** 补记一次运行的耗电，不含维护损耗。completed 不为 null 时再补记产量，否则 GT 已经统计过。 */
    static void recordCycle(ProductionRecord recorder, long signedEuPerTick, int ticks,
        @Nullable DrillFluidOutput completed) {
        if (!recorder.isActive()) return;
        recorder.addEnergy(cycleEnergy(signedEuPerTick, ticks));
        if (completed == null) return;
        DrillProduction.recordFluidCycle(
            (DrillProductionRecordInvoker) recorder,
            completed.productionKey(),
            completed.remaining());
    }
}
