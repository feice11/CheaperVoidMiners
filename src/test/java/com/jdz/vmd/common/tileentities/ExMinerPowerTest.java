package com.jdz.vmd.common.tileentities;

import static com.jdz.vmd.common.tileentities.ExMinerPower.FULL_EFFICIENCY;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

import gregtech.api.enums.GTValues;
import gregtech.api.enums.VoltageIndex;

/** 核对 EX 能源仓折档后的 2A 实用电压耗电和 GT 维护效率修正。 */
public class ExMinerPowerTest {

    @Test
    public void fullEfficiencyUsesTwoAmpsAtIvAndMaxV() {
        long iv = ExMinerPower.baseEuPerTick(VoltageIndex.IV);
        long maxV = ExMinerPower.baseEuPerTick(VoltageIndex.MAX);
        assertEquals(15_360L, ExMinerPower.actualEuPerTick(iv, 10_000));
        assertEquals(4_026_531_824L, ExMinerPower.actualEuPerTick(maxV, 10_000));
    }

    @Test
    public void eightAndThirtyTwoAmpsAdvanceOneAndTwoTiers() {
        long voltage = GTValues.V[VoltageIndex.IV];
        assertEquals(VoltageIndex.IV, ExMinerPower.sustainableTier(voltage, 2, FULL_EFFICIENCY));
        assertEquals(VoltageIndex.IV, ExMinerPower.sustainableTier(voltage, 4, FULL_EFFICIENCY));
        assertEquals(VoltageIndex.IV, ExMinerPower.sustainableTier(voltage, 7, FULL_EFFICIENCY));
        assertEquals(VoltageIndex.LuV, ExMinerPower.sustainableTier(voltage, 8, FULL_EFFICIENCY));
        assertEquals(VoltageIndex.LuV, ExMinerPower.sustainableTier(voltage, 16, FULL_EFFICIENCY));
        assertEquals(VoltageIndex.LuV, ExMinerPower.sustainableTier(voltage, 31, FULL_EFFICIENCY));
        assertEquals(VoltageIndex.ZPM, ExMinerPower.sustainableTier(voltage, 32, FULL_EFFICIENCY));
        assertEquals(VoltageIndex.ZPM, ExMinerPower.sustainableTier(voltage, 64, FULL_EFFICIENCY));
    }

    @Test
    public void upgradedTierDrawsTwoAmpsAtTheNewVoltage() {
        int tier = ExMinerPower.sustainableTier(GTValues.V[VoltageIndex.IV], 32, FULL_EFFICIENCY);
        assertEquals(245_760L, ExMinerPower.baseEuPerTick(tier));
    }

    @Test
    public void oneAmpCanOnlySupplyALowerTier() {
        assertEquals(VoltageIndex.EV, ExMinerPower.sustainableTier(GTValues.V[VoltageIndex.IV], 1, FULL_EFFICIENCY));
        assertEquals(-1, ExMinerPower.sustainableTier(GTValues.V[VoltageIndex.ULV], 1, FULL_EFFICIENCY));
        assertEquals(-1, ExMinerPower.sustainableTier(GTValues.V[VoltageIndex.IV], 0, FULL_EFFICIENCY));
    }

    @Test
    public void lowerEfficiencyIncreasesActualDrawUpToTenfold() {
        long base = ExMinerPower.baseEuPerTick(VoltageIndex.IV);
        assertEquals(30_720L, ExMinerPower.actualEuPerTick(base, 5_000));
        assertEquals(153_600L, ExMinerPower.actualEuPerTick(base, 1_000));
        assertEquals(153_600L, ExMinerPower.actualEuPerTick(base, 0));
    }

    @Test
    public void nonStandardVoltageUsesCeilingTierAndNeverOverflows() {
        assertEquals(VoltageIndex.ZPM, ExMinerPower.sustainableTier(2049, Long.MAX_VALUE, FULL_EFFICIENCY));
        assertEquals(VoltageIndex.MAX, ExMinerPower.sustainableTier(Long.MAX_VALUE, Long.MAX_VALUE, FULL_EFFICIENCY));
        assertEquals(-1, ExMinerPower.sustainableTier(0, Long.MAX_VALUE, FULL_EFFICIENCY));
    }

    @Test
    public void maintenanceLossLowersTheTierWhenTheHatchHasNoSpareAmps() {
        long voltage = GTValues.V[VoltageIndex.IV];
        assertEquals(VoltageIndex.EV, ExMinerPower.sustainableTier(voltage, 2, 9_000));
        assertEquals(VoltageIndex.IV, ExMinerPower.sustainableTier(voltage, 4, 9_000));
        assertEquals(VoltageIndex.IV, ExMinerPower.sustainableTier(voltage, 4, 5_000));
        assertEquals(VoltageIndex.IV, ExMinerPower.sustainableTier(voltage, 8, 9_000));
        assertEquals(VoltageIndex.LuV, ExMinerPower.sustainableTier(voltage, 32, 9_000));
        assertEquals(VoltageIndex.ZPM, ExMinerPower.sustainableTier(voltage, 64, 9_000));
    }
}
