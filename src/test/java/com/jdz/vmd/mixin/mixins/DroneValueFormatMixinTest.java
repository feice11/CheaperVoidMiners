package com.jdz.vmd.mixin.mixins;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import org.junit.Test;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.jdz.vmd.mixin.DroneValueFormat;

import gregtech.common.gui.modularui.multiblock.dronecentre.DroneCentreGuiUtil;
import gregtech.common.tileentities.machines.multi.drone.production.StatsBundle;

public class DroneValueFormatMixinTest {

    private static final long FLUID_KEY = 0x1000000100000000L;
    /** 旧版满配时每次的产量。 */
    private static final long LEGACY_MAX_DRILL_CYCLE = 35_184_372_088_832_000L;
    /** 累计 29 次后，GT 的显示会越界。 */
    private static final long TWENTY_NINE_LEGACY_MAX_CYCLES = 1_020_346_790_576_128_000L;

    @Test
    public void targetGregTechFormatterOverflowsOnBothBoundaryValues() {
        assertEquals(29 * LEGACY_MAX_DRILL_CYCLE, TWENTY_NINE_LEGACY_MAX_CYCLES);
        // 确认当前 GT 版本确实有这个问题。
        assertThrows(StringIndexOutOfBoundsException.class, () -> gregTech(TWENTY_NINE_LEGACY_MAX_CYCLES));
        assertThrows(StringIndexOutOfBoundsException.class, () -> gregTech(Long.MAX_VALUE));
    }

    @Test
    public void panelFormatsTwentyNineLegacyMaxDrillCycles() {
        StatsBundle stats = new StatsBundle();
        for (int batch = 0; batch < 29; batch++) mergeFluid(stats, LEGACY_MAX_DRILL_CYCLE);
        assertEquals(TWENTY_NINE_LEGACY_MAX_CYCLES, stats.data.get(FLUID_KEY));

        assertEquals("1.0E", format(stats.data.get(FLUID_KEY)));
    }

    @Test
    public void panelFormatsSaturatedLegacyTotal() {
        StatsBundle stats = new StatsBundle();
        stats.data.put(FLUID_KEY, Long.MIN_VALUE);
        mergeFluid(stats, 1);
        assertEquals(Long.MAX_VALUE, stats.data.get(FLUID_KEY));

        assertEquals("9.2E", format(stats.data.get(FLUID_KEY)));
    }

    @Test
    public void pRangeValuesStayWithGregTech() {
        // P 以内由 GT 自己显示。
        assertEquals("1.0P", gregTech(999_999_999_999_999L));
        assertEquals("35.2P", gregTech(LEGACY_MAX_DRILL_CYCLE));
        assertEquals("999P", gregTech(998_999_999_999_999_999L));
    }

    @Test
    public void valuesGregTechCanFormatAreLeftUnchanged() {
        assertLeftUnchanged(Long.MIN_VALUE, 0, 999, 1000, 1500, 123_456_789);
        assertLeftUnchanged(999_999_999_999_999L, LEGACY_MAX_DRILL_CYCLE, 998_999_999_999_999_999L);
    }

    private static void assertLeftUnchanged(long... values) {
        for (long value : values) {
            assertFalse(String.valueOf(value), DroneValueFormat.exceedsGtUnits(value));
            assertEquals(gregTech(value), format(value));
        }
    }

    /** 与 Mixin 的判断相同。 */
    private static String format(long value) {
        return DroneValueFormat.exceedsGtUnits(value) ? DroneValueFormat.formatExa(value) : gregTech(value);
    }

    /** GT 原来的方法。 */
    private static String gregTech(long value) {
        return DroneCentreGuiUtil.formatValueWithUnits(value);
    }

    /** 使用本模组修正后的合并方法。 */
    private static void mergeFluid(StatsBundle stats, long amount) {
        DroneFluidStatsMixin mixin = new DroneFluidStatsMixin() {};
        mixin.data = stats.data;
        CallbackInfo callback = new CallbackInfo("merge", true);
        mixin.vmd$saturateFluidTotal(FLUID_KEY, amount, callback);
        if (!callback.isCancelled()) stats.merge(FLUID_KEY, amount);
    }
}
