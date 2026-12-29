package com.jdz.vmd.mixin.mixins;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import gregtech.common.tileentities.machines.multi.drone.production.RecordUtil;
import gregtech.common.tileentities.machines.multi.drone.production.StatsBundle;

public class DroneFluidStatsMixinTest {

    private static final long FLUID_KEY = 0x1000000100000000L;
    /** 旧版 V 型 MAX 档装无尽钻头的单周期产量，用于回归验证历史累计值溢出。 */
    private static final long LEGACY_MAX_DRILL_CYCLE = 35_184_372_088_832_000L;

    private final StatsBundle stats = new StatsBundle();
    private final DroneFluidStatsMixin mixin = new DroneFluidStatsMixin() {};

    @Test
    public void fluidTotalSaturatesOnThe263rdLegacyMaxCycle() {
        for (int cycles = 0; cycles < 262; cycles++) merge(FLUID_KEY, LEGACY_MAX_DRILL_CYCLE);
        assertEquals(262 * LEGACY_MAX_DRILL_CYCLE, stats.data.get(FLUID_KEY));

        merge(FLUID_KEY, LEGACY_MAX_DRILL_CYCLE);
        assertEquals(Long.MAX_VALUE, stats.data.get(FLUID_KEY));
        merge(FLUID_KEY, 1);
        assertEquals(Long.MAX_VALUE, stats.data.get(FLUID_KEY));
    }

    @Test
    public void wrappedLegacyTotalsSaturateWhenMerged() {
        stats.data.put(FLUID_KEY, Long.MIN_VALUE);
        merge(FLUID_KEY, 1);
        assertEquals(Long.MAX_VALUE, stats.data.get(FLUID_KEY));

        stats.clear();
        merge(FLUID_KEY, Long.MIN_VALUE);
        assertEquals(Long.MAX_VALUE, stats.data.get(FLUID_KEY));
    }

    @Test
    public void normalFluidTotalsAndSignedEnergyStillUseGregTechMerge() {
        merge(FLUID_KEY, Long.MAX_VALUE - 1);
        merge(FLUID_KEY, 1);
        assertEquals(Long.MAX_VALUE, stats.data.get(FLUID_KEY));

        long energyKey = RecordUtil.packEnergy();
        merge(energyKey, -100);
        merge(energyKey, -200);
        assertEquals(-300, stats.data.get(energyKey));
    }

    /** JUnit 不加载 Mixin 转换器，直接运行注入回调和未取消时的原生合并。 */
    private void merge(long key, long amount) {
        mixin.data = stats.data;
        CallbackInfo callback = new CallbackInfo("merge", true);
        mixin.vmd$saturateFluidTotal(key, amount, callback);
        if (!callback.isCancelled()) stats.merge(key, amount);
    }
}
