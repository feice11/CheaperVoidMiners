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
    /** 旧版 V 型 MAX 档装无尽钻头的单周期产量，用于回归验证历史数据的显示。 */
    private static final long LEGACY_MAX_DRILL_CYCLE = 35_184_372_088_832_000L;
    /** 旧版满配下同一流体累计 29 批，触发 GT 格式化越界。 */
    private static final long TWENTY_NINE_LEGACY_MAX_CYCLES = 1_020_346_790_576_128_000L;

    @Test
    public void targetGregTechFormatterOverflowsOnBothBoundaryValues() {
        assertEquals(29 * LEGACY_MAX_DRILL_CYCLE, TWENTY_NINE_LEGACY_MAX_CYCLES);
        // 证明测试走的是目标版本里出问题的那条路径。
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
        // 都在 P 档内（指数 5），GT 自己能格式化，不应被接管。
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

    /** 与 DroneValueFormatMixin 的注入逻辑相同：越界时用 E 档，否则走 GT 原方法。 */
    private static String format(long value) {
        return DroneValueFormat.exceedsGtUnits(value) ? DroneValueFormat.formatExa(value) : gregTech(value);
    }

    /** 目标版本 GT 的原方法。 */
    private static String gregTech(long value) {
        return DroneCentreGuiUtil.formatValueWithUnits(value);
    }

    /** 流体合并走本 PR 的饱和逻辑。 */
    private static void mergeFluid(StatsBundle stats, long amount) {
        DroneFluidStatsMixin mixin = new DroneFluidStatsMixin() {};
        mixin.data = stats.data;
        CallbackInfo callback = new CallbackInfo("merge", true);
        mixin.vmd$saturateFluidTotal(FLUID_KEY, amount, callback);
        if (!callback.isCancelled()) stats.merge(FLUID_KEY, amount);
    }
}
