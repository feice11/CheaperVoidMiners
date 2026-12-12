package com.jdz.vmd.common.tileentities;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import gregtech.api.enums.GTValues;
import gregtech.api.enums.VoltageIndex;

/** 核对 EX 能源仓折档后的 2A 基础耗电和 GT 维护效率修正。 */
public class ExMinerPowerTest {

    @Test
    public void fullEfficiencyUsesTwoAmpsAtIvAndMaxV() {
        long iv = ExMinerPower.baseEuPerTick(GTValues.V[VoltageIndex.IV]);
        long maxV = ExMinerPower.baseEuPerTick(GTValues.V[VoltageIndex.MAX]);
        assertEquals(16_384L, ExMinerPower.actualEuPerTick(iv, 10_000));
        assertEquals(4_294_967_280L, ExMinerPower.actualEuPerTick(maxV, 10_000));
    }

    @Test
    public void eightAndThirtyTwoAmpsAdvanceOneAndTwoTiers() {
        long voltage = GTValues.V[VoltageIndex.IV];
        assertEquals(VoltageIndex.IV, ExMinerPower.sustainableTier(voltage, 2));
        assertEquals(VoltageIndex.IV, ExMinerPower.sustainableTier(voltage, 4));
        assertEquals(VoltageIndex.IV, ExMinerPower.sustainableTier(voltage, 7));
        assertEquals(VoltageIndex.LuV, ExMinerPower.sustainableTier(voltage, 8));
        assertEquals(VoltageIndex.LuV, ExMinerPower.sustainableTier(voltage, 16));
        assertEquals(VoltageIndex.LuV, ExMinerPower.sustainableTier(voltage, 31));
        assertEquals(VoltageIndex.ZPM, ExMinerPower.sustainableTier(voltage, 32));
        assertEquals(VoltageIndex.ZPM, ExMinerPower.sustainableTier(voltage, 64));
    }

    @Test
    public void upgradedTierDrawsTwoAmpsAtTheNewVoltage() {
        int tier = ExMinerPower.sustainableTier(GTValues.V[VoltageIndex.IV], 32);
        assertEquals(262_144L, ExMinerPower.baseEuPerTick(GTValues.V[tier]));
    }

    @Test
    public void oneAmpCanOnlySupplyALowerTier() {
        assertEquals(VoltageIndex.EV, ExMinerPower.sustainableTier(GTValues.V[VoltageIndex.IV], 1));
        assertEquals(-1, ExMinerPower.sustainableTier(GTValues.V[VoltageIndex.ULV], 1));
        assertEquals(-1, ExMinerPower.sustainableTier(GTValues.V[VoltageIndex.IV], 0));
    }

    @Test
    public void lowerEfficiencyIncreasesActualDrawUpToTenfold() {
        long base = ExMinerPower.baseEuPerTick(GTValues.V[VoltageIndex.IV]);
        assertEquals(32_768L, ExMinerPower.actualEuPerTick(base, 5_000));
        assertEquals(163_840L, ExMinerPower.actualEuPerTick(base, 1_000));
        assertEquals(163_840L, ExMinerPower.actualEuPerTick(base, 0));
    }

    @Test
    public void nonStandardVoltageUsesCeilingTierAndNeverOverflows() {
        assertEquals(VoltageIndex.ZPM, ExMinerPower.sustainableTier(2049, Long.MAX_VALUE));
        assertEquals(VoltageIndex.MAX, ExMinerPower.sustainableTier(Long.MAX_VALUE, Long.MAX_VALUE));
        assertEquals(-1, ExMinerPower.sustainableTier(0, Long.MAX_VALUE));
    }
}
