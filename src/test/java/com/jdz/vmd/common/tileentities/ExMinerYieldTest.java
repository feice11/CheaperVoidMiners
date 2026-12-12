package com.jdz.vmd.common.tileentities;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import gregtech.api.enums.VoltageIndex;

/** 核验 EX 三机型的基础、机器、电压和气体乘区。 */
public class ExMinerYieldTest {

    @Test
    public void baseRateAndVoltageStepsMatchEachMachine() {
        assertEquals(128, 2 * ExMinerYield.amount(4, VoltageIndex.LV, VoltageIndex.LV));
        assertEquals(8192, 2 * ExMinerYield.amount(8, VoltageIndex.HV, VoltageIndex.HV));
        assertEquals(524288, 2 * ExMinerYield.amount(16, VoltageIndex.IV, VoltageIndex.IV));
        assertEquals(64 * 4 * 4, ExMinerYield.amount(4, VoltageIndex.LV, VoltageIndex.HV));
        assertEquals(4096 * 4, ExMinerYield.amount(8, VoltageIndex.HV, VoltageIndex.EV));
        assertEquals(262144 * 6 * 64, ExMinerYield.amount(16 * 64, VoltageIndex.IV, VoltageIndex.LuV));
        assertEquals(Integer.MAX_VALUE, ExMinerYield.amount(16 * 64, VoltageIndex.IV, VoltageIndex.MAX));
    }
}
