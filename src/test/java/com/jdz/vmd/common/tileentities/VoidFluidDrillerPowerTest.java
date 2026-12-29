package com.jdz.vmd.common.tileentities;

import static com.jdz.vmd.common.tileentities.ExMinerPower.FULL_EFFICIENCY;
import static gregtech.api.enums.GTValues.V;
import static gregtech.api.enums.GTValues.VP;
import static gregtech.api.enums.VoltageIndex.HV;
import static gregtech.api.enums.VoltageIndex.LV;
import static gregtech.api.enums.VoltageIndex.MAX;
import static gregtech.api.enums.VoltageIndex.MV;
import static gregtech.api.enums.VoltageIndex.ULV;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.junit.Test;

import gregtech.common.tileentities.machines.multi.drone.production.ProductionRecord;
import gregtech.common.tileentities.machines.multi.drone.production.RecordUtil;

/** 五型虚空流体钻机共用的 2A 判档、开工下限与实际耗电。 */
public class VoidFluidDrillerPowerTest {

    private static int tier(int nominal, long amps) {
        return tier(nominal, amps, FULL_EFFICIENCY);
    }

    private static int tier(int nominal, long amps, int efficiency) {
        return EnergyHatchTiers.effectiveTier(Collections.singletonMap(V[nominal], amps), efficiency);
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
        assertFalse(
            DrillProduction.hasPowerTier(EnergyHatchTiers.effectiveTier(Collections.emptyMap(), FULL_EFFICIENCY)));
        assertFalse(DrillProduction.hasPowerTier(tier(LV, 0)));
        assertFalse(DrillProduction.hasPowerTier(tier(LV, 1)));
        assertEquals(LV, tier(ULV, 8));
        assertEquals(LV, tier(LV, 2));
        assertEquals(LV, tier(MV, 1));
        assertEquals(-60L, VoidFluidDrillerPower.signedEuPerTick(LV));
    }

    @Test
    public void differentVoltagesCannotPoolPowerToReachTheNextTier() {
        Map<Long, Long> groups = new HashMap<>();
        groups.put(V[HV], 1L);
        groups.put(V[MV], 4L);
        assertEquals(MV, EnergyHatchTiers.effectiveTier(groups, FULL_EFFICIENCY));
        groups.put(V[LV], 32L);
        assertEquals(HV, EnergyHatchTiers.effectiveTier(groups, FULL_EFFICIENCY));
    }

    @Test
    public void allTiersStoreNegativePowerAndDrawTwoPracticalAmpsAtFullEfficiency() {
        for (int effective = LV; effective <= MAX; effective++) {
            long euPerTick = VoidFluidDrillerPower.signedEuPerTick(effective);
            assertEquals(-2L * VP[effective], euPerTick);
            assertEquals(2L * VP[effective], VoidFluidDrillerPower.actualEuPerTick(euPerTick, 10_000));
            assertEquals(4L * VP[effective], VoidFluidDrillerPower.actualEuPerTick(euPerTick, 5_000));
            assertEquals(-200L * VP[effective], VoidFluidDrillerPower.cycleEnergy(euPerTick, 100));
        }
    }

    @Test
    public void maxTierKeepsLongPrecisionWithMaintenance() {
        long euPerTick = VoidFluidDrillerPower.signedEuPerTick(tier(MAX - 2, 32));
        assertEquals(-4_026_531_824L, euPerTick);
        assertEquals(4_026_531_824L, VoidFluidDrillerPower.actualEuPerTick(euPerTick, 10_000));
        assertEquals(4_473_924_248L, VoidFluidDrillerPower.actualEuPerTick(euPerTick, 9_000));
        assertEquals(40_265_318_240L, VoidFluidDrillerPower.actualEuPerTick(euPerTick, 0));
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
            assertEquals(-402_653_182_400L, recorder.getStatsInDuration(window).data.get(RecordUtil.packEnergy()));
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

    @Test
    public void singleOrdinaryHatchSurvivesCableLoss() {
        // LV 线损 1 EU：按标称电压扣电约 350 tick 后停机，按实用电压可持续运行。
        assertTrue(survives(LV, 1, 2, 2, V[LV] - 1, 512 + 8 * V[LV], FULL_EFFICIENCY, LV));
        for (int nominal = LV; nominal < MAX; nominal++) {
            // 实用电压为 LV 留 2 EU，更高档每档 ×4。
            assertTrue(survives(nominal, 1, 2, 2, VP[nominal], 512 + 8 * V[nominal], FULL_EFFICIENCY, nominal));
        }
        // LV 单仓线损超过 2 EU 仍不够，加第二个仓即可。
        assertFalse(survives(LV, 1, 2, 2, V[LV] - 3, 512 + 8 * V[LV], FULL_EFFICIENCY, LV));
        assertTrue(survives(LV, 2, 2, 2, V[LV] - 3, 512 + 8 * V[LV], FULL_EFFICIENCY, LV));
    }

    @Test
    public void maintenanceIssueFoldsDownInsteadOfPowerLoss() {
        // HV 单仓有一项维护问题：旧规则约 31 tick 后停机，现在按 MV 运行。
        assertTrue(survives(HV, 1, 2, 2, V[HV] - 1, 512 + 8 * V[HV], 9_000, MV));
        assertFalse(DrillProduction.hasPowerTier(tier(LV, 2, 9_000)));
        assertEquals(71L, ExMinerPower.requiredEuPerTick(LV, 9_000));
        // 从满维护到有五项维护问题，任意档位和仓数都不会耗尽存电。
        for (int nominal = LV; nominal < MAX; nominal++) {
            for (int hatches = 1; hatches <= 5; hatches++) {
                for (int efficiency = 5_000; efficiency <= FULL_EFFICIENCY; efficiency += 1_000) {
                    int effective = tier(nominal, 2L * hatches, efficiency);
                    if (!DrillProduction.hasPowerTier(effective)) continue;
                    long capacity = 512 + 8 * V[nominal];
                    assertTrue(survives(nominal, hatches, 2, 2, VP[nominal], capacity, efficiency, effective));
                }
            }
        }
    }

    @Test
    public void multiAmpHatchesKeepTheirTiersAndSurviveLoss() {
        int[] amps = { 4, 16, 64 };
        int[] tiers = { HV, HV + 1, HV + 2 };
        for (int i = 0; i < amps.length; i++) {
            int accepted = amps[i] + (amps[i] >> 2);
            long capacity = 512 + 4 * V[HV] * amps[i];
            assertTrue(survives(HV, 1, amps[i], accepted, VP[HV], capacity, FULL_EFFICIENCY, tiers[i]));
            assertTrue(survives(HV, 1, amps[i], accepted, VP[HV], capacity, 9_000, tiers[i]));
        }
    }

    /**
     * 按 GT 收电规则逐 tick 模拟：仓未满时每 tick 收入不超过收电安培上限，机器按本档扣电。
     * 从满仓运行一小时，供电净亏时必定耗尽。
     */
    private static boolean survives(int nominal, int hatches, long workingAmps, long acceptedAmps, long packet,
        long capacity, int efficiency, int expectedTier) {
        int effective = tier(nominal, hatches * workingAmps, efficiency);
        assertEquals(expectedTier, effective);
        long draw = VoidFluidDrillerPower.actualEuPerTick(VoidFluidDrillerPower.signedEuPerTick(effective), efficiency);
        long[] stored = new long[hatches];
        Arrays.fill(stored, capacity);
        for (int tick = 0; tick < 72_000; tick++) {
            long remaining = draw;
            for (int i = 0; i < hatches; i++) {
                long drained = Math.min(stored[i], remaining);
                stored[i] -= drained;
                remaining -= drained;
                if (stored[i] < capacity) {
                    stored[i] += packet * Math.min(acceptedAmps, 1 + (capacity - stored[i]) / packet);
                }
            }
            if (remaining > 0) return false;
        }
        return true;
    }
}
