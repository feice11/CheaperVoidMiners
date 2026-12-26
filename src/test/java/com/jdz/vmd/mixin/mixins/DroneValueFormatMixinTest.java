package com.jdz.vmd.mixin.mixins;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import org.junit.Test;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.common.gui.modularui.multiblock.dronecentre.DroneCentreGuiUtil;
import gregtech.common.tileentities.machines.multi.drone.production.StatsBundle;

public class DroneValueFormatMixinTest {

    private static final long FLUID_KEY = 0x1000000100000000L;
    private static final long MAX_DRILL_CYCLE = 35_184_372_088_832_000L;
    /** V 型 @ MAX 装无尽钻头后，同一流体累计 29 批的产量。 */
    private static final long TWENTY_NINE_MAX_CYCLES = 1_020_346_790_576_128_000L;
    private static final String HANDLER = "vmd$formatExaValues";

    @Test
    public void targetGregTechFormatterOverflowsOnBothBoundaryValues() {
        assertEquals(29 * MAX_DRILL_CYCLE, TWENTY_NINE_MAX_CYCLES);
        // 证明测试走的是目标版本里出问题的那条路径。
        assertThrows(StringIndexOutOfBoundsException.class, () -> gregTech(TWENTY_NINE_MAX_CYCLES));
        assertThrows(StringIndexOutOfBoundsException.class, () -> gregTech(Long.MAX_VALUE));
    }

    @Test
    public void panelFormatsTwentyNineMaxDrillCycles() {
        StatsBundle stats = new StatsBundle();
        for (int batch = 0; batch < 29; batch++) mergeFluid(stats, MAX_DRILL_CYCLE);
        assertEquals(TWENTY_NINE_MAX_CYCLES, stats.data.get(FLUID_KEY));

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
    public void valuesGregTechCanFormatAreLeftUnchanged() {
        long[] values = { Long.MIN_VALUE, 0, 999, 1000, 1500, 123_456_789, MAX_DRILL_CYCLE, 998_999_999_999_999_999L };
        for (long value : values) {
            assertFalse(String.valueOf(value), inject(value).isCancelled());
            assertEquals(gregTech(value), format(value));
        }
    }

    /** JUnit 不加载 Mixin 转换器，先运行注入回调，未取消时再走 GT 原方法。 */
    private static String format(long value) {
        CallbackInfoReturnable<String> callback = inject(value);
        return callback.isCancelled() ? callback.getReturnValue() : gregTech(value);
    }

    /** 目标版本 GT 的原方法。 */
    private static String gregTech(long value) {
        return DroneCentreGuiUtil.formatValueWithUnits(value);
    }

    private static CallbackInfoReturnable<String> inject(long value) {
        CallbackInfoReturnable<String> callback = new CallbackInfoReturnable<>("formatValueWithUnits", true);
        try {
            Class<?> callbackType = CallbackInfoReturnable.class;
            Method handler = DroneValueFormatMixin.class.getDeclaredMethod(HANDLER, long.class, callbackType);
            handler.setAccessible(true);
            handler.invoke(null, value, callback);
        } catch (InvocationTargetException e) {
            throw new AssertionError(e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        return callback;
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
