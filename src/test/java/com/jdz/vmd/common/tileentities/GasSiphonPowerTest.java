package com.jdz.vmd.common.tileentities;

import static gregtech.api.enums.GTValues.V;
import static gregtech.api.enums.GTValues.VP;
import static gregtech.api.enums.VoltageIndex.HV;
import static gregtech.api.enums.VoltageIndex.LV;
import static gregtech.api.enums.VoltageIndex.MV;
import static gregtech.api.enums.VoltageIndex.UV;
import static gregtech.api.enums.VoltageIndex.ZPM;
import static gtnhintergalactic.recipe.GasSiphonRecipes.calculateEUt;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.junit.Test;

/** 核对配方功耗下限、行星所需电压档、能源仓合计功率、线损余量和维护效率对单次无损超频的影响。 */
public class GasSiphonPowerTest {

    @Test
    public void currentCheapestAndCostliestRecipesBothRequireFourZpmAmps() {
        // 当前 GT 配方的两个端点分别是木星深度 1 和海王星深度 4。
        assertEquals(1_024, calculateEUt(1, 3));
        assertEquals(262_144, calculateEUt(4, 6));
        int jupiter = GasSiphonPower.baseEuPerTick(1, 3);
        int neptune = GasSiphonPower.baseEuPerTick(4, 6);
        assertEquals(524_288, jupiter);
        assertEquals(524_288, neptune);

        GasSiphonPower fourZpmAmps = GasSiphonPower.fromVoltageGroups(Collections.singletonMap(V[ZPM], 4L));
        assertEquals(0L, new GasSiphonPower(ZPM, 524_287).selectBaseEuPerTick(jupiter, 10_000));
        assertEquals(524_288L, fourZpmAmps.selectBaseEuPerTick(neptune, 10_000));
        assertEquals(0L, fourZpmAmps.selectBaseEuPerTick(neptune, 9_000));
    }

    @Test
    public void recipesAtOrAboveTheFloorKeepTheirOriginalPower() {
        // 用假设的 Tier 7 配方覆盖当前气体表尚未达到的功耗。
        assertEquals(524_288, GasSiphonPower.baseEuPerTick(2, 7));
        assertEquals(786_432, GasSiphonPower.baseEuPerTick(3, 7));
    }

    @Test
    public void twoUvAmpsRunAtBasePowerAndFourUvAmpsOverclockOnce() {
        int base = GasSiphonPower.baseEuPerTick(4, 6);
        GasSiphonPower twoUvAmps = GasSiphonPower.fromVoltageGroups(Collections.singletonMap(V[UV], 2L));
        GasSiphonPower fourUvAmps = GasSiphonPower.fromVoltageGroups(Collections.singletonMap(V[UV], 4L));

        assertEquals(524_288L, twoUvAmps.selectBaseEuPerTick(base, 10_000));
        assertEquals(524_288L, new GasSiphonPower(UV, 2_097_151).selectBaseEuPerTick(base, 10_000));
        assertEquals(2_097_152L, fourUvAmps.selectBaseEuPerTick(base, 10_000));
        assertEquals(524_288L, fourUvAmps.selectBaseEuPerTick(base, 9_000));
        assertEquals(524_288L, twoUvAmps.selectBaseEuPerTick(base, 5_000));
        assertEquals(0L, twoUvAmps.selectBaseEuPerTick(base, 4_000));
    }

    @Test
    public void maintenanceScalesTheFlooredBaseAndOverclockBeforeRoundingDown() {
        int base = GasSiphonPower.baseEuPerTick(1, 3);
        assertEquals(582_542L, GasSiphonPower.actualEuPerTick(base, 9_000));
        assertEquals(2_330_168L, GasSiphonPower.actualEuPerTick(4L * base, 9_000));
        assertEquals(0L, new GasSiphonPower(UV, 582_541).selectBaseEuPerTick(base, 9_000));
        assertEquals(524_288L, new GasSiphonPower(UV, 582_542).selectBaseEuPerTick(base, 9_000));
        assertEquals(524_288L, new GasSiphonPower(UV, 2_330_167).selectBaseEuPerTick(base, 9_000));
        assertEquals(2_097_152L, new GasSiphonPower(UV, 2_330_168).selectBaseEuPerTick(base, 9_000));
    }

    @Test
    public void fullEfficiencySelectsTheBaseOrOneOverclockAtExactThresholds() {
        assertEquals(0L, new GasSiphonPower(MV, 99).selectBaseEuPerTick(100, 10_000));
        assertEquals(100L, new GasSiphonPower(MV, 100).selectBaseEuPerTick(100, 10_000));
        assertEquals(100L, new GasSiphonPower(MV, 399).selectBaseEuPerTick(100, 10_000));
        assertEquals(400L, new GasSiphonPower(MV, 400).selectBaseEuPerTick(100, 10_000));
        assertEquals(400L, new GasSiphonPower(MV, 1_600).selectBaseEuPerTick(100, 10_000));
    }

    @Test
    public void maintenanceAdjustsBothThresholdsWhileSelectionReturnsNominalDraw() {
        assertEquals(114L, GasSiphonPower.actualEuPerTick(103, 9_000));
        assertEquals(457L, GasSiphonPower.actualEuPerTick(412, 9_000));
        assertEquals(0L, new GasSiphonPower(MV, 113).selectBaseEuPerTick(103, 9_000));
        assertEquals(103L, new GasSiphonPower(MV, 114).selectBaseEuPerTick(103, 9_000));
        assertEquals(103L, new GasSiphonPower(MV, 456).selectBaseEuPerTick(103, 9_000));
        assertEquals(412L, new GasSiphonPower(MV, 457).selectBaseEuPerTick(103, 9_000));
    }

    @Test
    public void maintenanceEfficiencyHasATenPercentFloor() {
        assertEquals(1_030L, GasSiphonPower.actualEuPerTick(103, 1_000));
        assertEquals(1_030L, GasSiphonPower.actualEuPerTick(103, 999));
        assertEquals(1_030L, GasSiphonPower.actualEuPerTick(103, 0));
        assertEquals(103L, new GasSiphonPower(MV, 4_119).selectBaseEuPerTick(103, 0));
        assertEquals(412L, new GasSiphonPower(MV, 4_120).selectBaseEuPerTick(103, 0));
    }

    @Test
    public void actualDrawLeavesTwoThirtySecondsOfTheThresholdForCableLoss() {
        int base = GasSiphonPower.baseEuPerTick(4, 6);
        assertEquals(4L * VP[ZPM], GasSiphonPower.drawEuPerTick(base));
        assertEquals(491_520L, GasSiphonPower.drawEuPerTick(base));
        assertEquals(4L * VP[UV], GasSiphonPower.drawEuPerTick(4L * base));
        assertEquals(1_966_080L, GasSiphonPower.drawEuPerTick(4L * base));
        // 高于下限的配方同样留出余量。
        assertEquals(737_280L, GasSiphonPower.drawEuPerTick(GasSiphonPower.baseEuPerTick(3, 7)));
        assertEquals(8_053_063_676L, GasSiphonPower.drawEuPerTick(4L * Integer.MAX_VALUE));
    }

    @Test
    public void exactlyEnoughOrdinaryHatchesSurviveCableLoss() {
        int base = GasSiphonPower.baseEuPerTick(4, 6);
        // 两个 ZPM 普通仓刚好够开工，两个 UV 普通仓刚好够超频，按每安损失 64 EU 连续运行 3 小时。
        assertRunsWithCableLoss(V[ZPM], 2, 10_000, base);
        assertRunsWithCableLoss(V[UV], 2, 10_000, 4L * base);
        // 三个维护问题未修时（效率 70%），三个 ZPM 普通仓够开工但不够超频。
        assertRunsWithCableLoss(V[ZPM], 3, 7_000, base);
    }

    /** 模拟普通能源仓：缓存 512 + 8V，每 tick 最多收 2A，每安到仓电压为标称值减线损。 */
    private static void assertRunsWithCableLoss(long voltage, int hatches, int efficiency, long expectedNominal) {
        final long lossPerAmp = 64;
        final long capacity = 512 + 8 * voltage;
        final GasSiphonPower power = GasSiphonPower
            .fromVoltageGroups(Collections.singletonMap(voltage, 2L * hatches));
        final long nominal = power.selectBaseEuPerTick(GasSiphonPower.baseEuPerTick(4, 6), efficiency);
        assertEquals(expectedNominal, nominal);

        final long draw = GasSiphonPower.actualEuPerTick(GasSiphonPower.drawEuPerTick(nominal), efficiency);
        final long[] stored = new long[hatches];
        Arrays.fill(stored, capacity);
        for (int tick = 0; tick < 3 * 60 * 60 * 20; tick++) {
            long remaining = draw;
            for (int i = 0; i < hatches; i++) {
                final long drained = Math.min(stored[i], remaining);
                stored[i] -= drained;
                remaining -= drained;
            }
            assertEquals("第 " + tick + " tick 断电", 0L, remaining);
            for (int i = 0; i < hatches; i++) {
                for (int amp = 0; amp < 2 && stored[i] < capacity; amp++) stored[i] += voltage - lossPerAmp;
            }
        }
    }

    @Test
    public void mixedVoltageGroupsSupplyTheSamePowerAsAnEquivalentSingleGroup() {
        GasSiphonPower mvOneAmp = GasSiphonPower.fromVoltageGroups(Collections.singletonMap(V[MV], 1L));
        GasSiphonPower mvFourAmps = GasSiphonPower.fromVoltageGroups(Collections.singletonMap(V[MV], 4L));
        Map<Long, Long> mixedGroups = new HashMap<>();
        mixedGroups.put(V[MV], 1L);
        mixedGroups.put(V[LV], 12L);
        GasSiphonPower mixed = GasSiphonPower.fromVoltageGroups(mixedGroups);

        assertEquals(128L, mvOneAmp.availableEuPerTick());
        assertEquals(128L, mvOneAmp.selectBaseEuPerTick(128, 10_000));
        assertEquals(512L, mvFourAmps.availableEuPerTick());
        assertEquals(512L, mixed.availableEuPerTick());
        assertEquals(512L, mvFourAmps.selectBaseEuPerTick(128, 10_000));
        assertEquals(512L, mixed.selectBaseEuPerTick(128, 10_000));
        assertEquals(MV, mvFourAmps.voltageTier());
        assertEquals(MV, mixed.voltageTier());
        assertTrue(mixed.supportsPlanet(MV));
        assertFalse(mixed.supportsPlanet(HV));
    }

    @Test
    public void abundantLowVoltagePowerDoesNotUnlockAHigherTierPlanet() {
        GasSiphonPower power = GasSiphonPower.fromVoltageGroups(Collections.singletonMap(V[LV], 64L));

        assertEquals(2_048L, power.availableEuPerTick());
        assertEquals(512L, power.selectBaseEuPerTick(128, 10_000));
        assertEquals(LV, power.voltageTier());
        assertTrue(power.supportsPlanet(LV));
        assertFalse(power.supportsPlanet(MV));
    }

    @Test
    public void noVoltageGroupsProvideNoPowerOrPlanetAccess() {
        GasSiphonPower power = GasSiphonPower.fromVoltageGroups(Collections.emptyMap());

        assertEquals(0L, power.availableEuPerTick());
        assertEquals(0L, power.selectBaseEuPerTick(100, 10_000));
        assertFalse(power.supportsPlanet(LV));
    }

    @Test
    public void groupProductsAndTheirSumSaturateAtTheLongLimit() {
        GasSiphonPower overflowingProduct = GasSiphonPower
            .fromVoltageGroups(Collections.singletonMap(V[LV], Long.MAX_VALUE));
        Map<Long, Long> overflowingSum = new HashMap<>();
        overflowingSum.put(V[LV], Long.MAX_VALUE / V[LV]);
        overflowingSum.put(V[MV], 1L);
        GasSiphonPower mixed = GasSiphonPower.fromVoltageGroups(overflowingSum);

        assertEquals(Long.MAX_VALUE, overflowingProduct.availableEuPerTick());
        assertEquals(Long.MAX_VALUE, mixed.availableEuPerTick());
        assertEquals(MV, mixed.voltageTier());
        assertEquals(8_589_934_588L, mixed.selectBaseEuPerTick(Integer.MAX_VALUE, 10_000));
    }
}
