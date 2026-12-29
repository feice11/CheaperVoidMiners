package com.jdz.vmd.common.tileentities;

import static gregtech.api.enums.GTValues.V;
import static gregtech.api.enums.VoltageIndex.HV;
import static gregtech.api.enums.VoltageIndex.LV;
import static gregtech.api.enums.VoltageIndex.MAX;
import static gregtech.api.enums.VoltageIndex.MV;
import static gregtech.api.enums.VoltageIndex.ULV;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.junit.Test;

import gregtech.common.tileentities.machines.multi.drone.production.ProductionRecord;
import gregtech.common.tileentities.machines.multi.drone.production.RecordUtil;

/** 五型虚空流体钻机共用的 2A 判档、开工下限与实际耗电。 */
public class VoidFluidDrillerPowerTest {

    private static int tier(int nominal, long amps) {
        return EnergyHatchTiers.effectiveTier(Collections.singletonMap(V[nominal], amps));
    }

    @Test
    public void eachVoltageGroupAdvancesAtEightAndThirtyTwoAmpsOnly() {
        for (int nominal = LV; nominal <= MAX; nominal++) {
            assertEquals(nominal - 1, tier(nominal, 1));
            for (int amps = 2; amps <= 7; amps++) {
                assertEquals(nominal, tier(nominal, amps));
            }
            for (int amps = 8; amps <= 31; amps++) {
                assertEquals(Math.min(MAX, nominal + 1), tier(nominal, amps));
            }
            assertEquals(Math.min(MAX, nominal + 2), tier(nominal, 32));
            assertEquals(Math.min(MAX, nominal + 2), tier(nominal, Long.MAX_VALUE));
        }
    }

    @Test
    public void minimumIsTwoEffectiveLvAmps() {
        assertFalse(DrillProduction.hasPowerTier(EnergyHatchTiers.effectiveTier(Collections.emptyMap())));
        assertFalse(DrillProduction.hasPowerTier(tier(LV, 0)));
        assertFalse(DrillProduction.hasPowerTier(tier(LV, 1)));
        assertEquals(LV, tier(ULV, 8));
        assertEquals(LV, tier(LV, 2));
        assertEquals(LV, tier(MV, 1));
        assertEquals(-64L, VoidFluidDrillerPower.signedEuPerTick(LV));
    }

    @Test
    public void differentVoltagesCannotPoolPowerToReachTheNextTier() {
        Map<Long, Long> groups = new HashMap<>();
        groups.put(V[HV], 1L);
        groups.put(V[MV], 4L);
        assertEquals(MV, EnergyHatchTiers.effectiveTier(groups));
        groups.put(V[LV], 32L);
        assertEquals(HV, EnergyHatchTiers.effectiveTier(groups));
    }

    @Test
    public void allTiersStoreNegativePowerAndDrawTwoAmpsAtFullEfficiency() {
        for (int effective = LV; effective <= MAX; effective++) {
            long euPerTick = VoidFluidDrillerPower.signedEuPerTick(effective);
            assertEquals(-2L * V[effective], euPerTick);
            assertEquals(2L * V[effective], VoidFluidDrillerPower.actualEuPerTick(euPerTick, 10_000));
            assertEquals(4L * V[effective], VoidFluidDrillerPower.actualEuPerTick(euPerTick, 5_000));
            assertEquals(-200L * V[effective], VoidFluidDrillerPower.cycleEnergy(euPerTick, 100));
        }
    }

    @Test
    public void maxTierKeepsLongPrecisionWithMaintenance() {
        long euPerTick = VoidFluidDrillerPower.signedEuPerTick(tier(MAX - 2, 32));
        assertEquals(-4_294_967_280L, euPerTick);
        assertEquals(4_294_967_280L, VoidFluidDrillerPower.actualEuPerTick(euPerTick, 10_000));
        assertEquals(4_772_185_866L, VoidFluidDrillerPower.actualEuPerTick(euPerTick, 9_000));
        assertEquals(42_949_672_800L, VoidFluidDrillerPower.actualEuPerTick(euPerTick, 0));
    }

    @Test
    public void nativeCycleAddsLongEnergyOnceToTotalAndCurrentWindow() {
        ProductionRecord recorder = new ProductionRecord();
        long euPerTick = VoidFluidDrillerPower.signedEuPerTick(MAX);
        int ticks = MTEVoidFluidDrillerBase.CYCLE_TICKS;
        VoidFluidDrillerPower.recordCycle(recorder, euPerTick, ticks, null);
        assertEquals(0, recorder.getStatsInDuration(0).data.size());
        recorder.setActive(true);
        recorder.addRecord(0L, null, null);
        VoidFluidDrillerPower.recordCycle(recorder, euPerTick, ticks, null);
        for (long window : new long[] { 0, 1 }) {
            assertEquals(1, recorder.getStatsInDuration(window).data.size());
            assertEquals(-429_496_728_000L, recorder.getStatsInDuration(window).data.get(RecordUtil.packEnergy()));
        }
    }

    @Test
    public void invalidCycleCannotWrapIntoGeneration() {
        ProductionRecord recorder = new ProductionRecord();
        recorder.setActive(true);
        assertEquals(Long.MIN_VALUE, VoidFluidDrillerPower.cycleEnergy(Long.MIN_VALUE / 2, 2));
        assertThrows(
            ArithmeticException.class,
            () -> VoidFluidDrillerPower.recordCycle(recorder, Long.MIN_VALUE / 2 - 1, 2, null));
        assertEquals(0, recorder.getStatsInDuration(0).data.size());
    }
}
