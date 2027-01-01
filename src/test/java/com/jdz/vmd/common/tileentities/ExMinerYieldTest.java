package com.jdz.vmd.common.tileentities;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import gregtech.api.enums.VoltageIndex;

/** EX 三种机型的产量倍率。 */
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

    /** 普通模式下，每 41 tick 才清空一次的 ME 输出总线会积压 5 轮，不能因此停机。 */
    @Test
    public void backlogLimitAllowsSixteenRoundsEvenAtTheOutputCap() {
        int round = ExMinerYield.amount(4, VoltageIndex.LV, VoltageIndex.LV);
        assertEquals(16L * round, ExMinerYield.backlogLimit(round));
        assertEquals(16L * Integer.MAX_VALUE, ExMinerYield.backlogLimit(Integer.MAX_VALUE));
    }
}
