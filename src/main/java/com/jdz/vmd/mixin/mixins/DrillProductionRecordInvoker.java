package com.jdz.vmd.mixin.mixins;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import gregtech.common.tileentities.machines.multi.drone.production.ProductionRecord;

/** 直接写入 GT 的生产记录。GT 公开的方法只接受 int，钻机的产量可能超出。 */
@Mixin(value = ProductionRecord.class, remap = false)
public interface DrillProductionRecordInvoker {

    @Invoker("addValue")
    void vmd$invokeAddValue(long key, long amount);
}
