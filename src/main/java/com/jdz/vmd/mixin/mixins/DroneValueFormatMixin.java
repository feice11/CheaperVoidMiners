package com.jdz.vmd.mixin.mixins;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.jdz.vmd.mixin.DroneValueFormat;

import gregtech.common.gui.modularui.multiblock.dronecentre.DroneCentreGuiUtil;

/** 让生产面板能显示很大的数字，见 {@link DroneValueFormat}。 */
@Mixin(value = DroneCentreGuiUtil.class, remap = false)
public abstract class DroneValueFormatMixin {

    @Inject(method = "formatValueWithUnits(J)Ljava/lang/String;", at = @At("HEAD"), cancellable = true, require = 1)
    private static void vmd$formatExaValues(long value, CallbackInfoReturnable<String> cir) {
        if (DroneValueFormat.exceedsGtUnits(value)) {
            cir.setReturnValue(DroneValueFormat.formatExa(value));
        }
    }
}
