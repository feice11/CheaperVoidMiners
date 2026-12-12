package com.jdz.vmd.mixin.mixins;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import gregtech.common.tileentities.machines.multi.drone.production.ProductionRecord;

/** GT 的公开流体统计只接受 int；钻机整周期产量需一次写入累计值和当前时间窗。 */
@Mixin(value = ProductionRecord.class, remap = false)
public interface DrillProductionRecordInvoker {

    /** 复用 GT 原生的 long 记账入口，避免按产量拆分成大量 FluidStack。 */
    @Invoker("addValue")
    void vmd$invokeAddValue(long key, long amount);
}
