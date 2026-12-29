package com.jdz.vmd.common.tileentities;

import org.jetbrains.annotations.Nullable;

import com.jdz.vmd.mixin.mixins.DrillProductionRecordInvoker;

import gregtech.api.enums.GTValues;
import gregtech.common.tileentities.machines.multi.drone.production.ProductionRecord;

/** 五型流体钻机共用的额定功率与无人机完工统计。 */
final class VoidFluidDrillerPower {

    private VoidFluidDrillerPower() {}

    /** 按 GT 的 lEUt 约定，消耗有效档的 2A 记为负数。 */
    static long signedEuPerTick(int tier) {
        return -ExMinerPower.baseEuPerTick(GTValues.V[tier]);
    }

    /** 从本周期保存的负功率计算能源仓应扣的正值，保留 GT 原有的整数维护公式。 */
    static long actualEuPerTick(long signedEuPerTick, int efficiency) {
        return ExMinerPower.actualEuPerTick(-signedEuPerTick, efficiency);
    }

    /** 无人机按额定功率统计，拒绝将溢出的耗电记成发电。 */
    static long cycleEnergy(long signedEuPerTick, int ticks) {
        return Math.multiplyExact(signedEuPerTick, (long) ticks);
    }

    /** GT 的 int 能耗字段保持为零。两条路径均补记负的额定能耗，仅自管周期另记流体。 */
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
