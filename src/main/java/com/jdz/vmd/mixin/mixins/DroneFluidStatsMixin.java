package com.jdz.vmd.mixin.mixins;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import gnu.trove.map.TLongLongMap;
import gregtech.common.tileentities.machines.multi.drone.production.RecordUtil;
import gregtech.common.tileentities.machines.multi.drone.production.StatsBundle;

/** 流体产量始终为正，累计值和各时间窗都使用同一个饱和上限。 */
@Mixin(value = StatsBundle.class, remap = false)
public abstract class DroneFluidStatsMixin {

    @Shadow
    @Final
    public TLongLongMap data;

    @Inject(method = "merge(JJ)V", at = @At("HEAD"), cancellable = true, require = 1)
    void vmd$saturateFluidTotal(long key, long amount, CallbackInfo ci) {
        if (amount == 0 || !RecordUtil.isFluid(key)) return;
        long previous = data.get(key);
        // 旧存档中回绕成负数的流体量无法还原，参与合并时视为已达到上限。
        if (previous < 0 || amount < 0 || previous > Long.MAX_VALUE - amount) {
            data.put(key, Long.MAX_VALUE);
            ci.cancel();
        }
    }
}
