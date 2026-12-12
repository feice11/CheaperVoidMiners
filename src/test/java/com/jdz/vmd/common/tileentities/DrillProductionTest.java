package com.jdz.vmd.common.tileentities;

import static gregtech.api.enums.VoltageIndex.LV;
import static gregtech.api.enums.VoltageIndex.MAX;
import static gregtech.api.enums.VoltageIndex.MV;
import static gregtech.api.enums.VoltageIndex.ULV;
import static gregtech.api.enums.VoltageIndex.UV;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import gregtech.common.tileentities.machines.multi.drone.production.RecordUtil;

/** 对照实际周期公式，分离机器阶、电压档、钻头、超频与批量的影响。 */
public class DrillProductionTest {

    @Test
    public void droneRecordsFullGasAndLongEnergyOnceEvenAtTheLimit() {
        long fluidKey = 0x1000000100000000L;
        long euPerTick = -4_294_967_300L;
        long energy = DrillProduction.gasCycleEnergy(euPerTick, 200);
        Map<Long, Long> records = new HashMap<>();
        DrillProduction.recordGasCycle(
            (key, amount) -> {
                if (records.put(key, amount) != null) throw new AssertionError("Duplicate production key: " + key);
            },
            energy,
            fluidKey,
            Long.MAX_VALUE);
        assertEquals(2, records.size());
        assertEquals(
            -858_993_460_000L,
            records.get(RecordUtil.packEnergy())
                .longValue());
        assertEquals(
            Long.MAX_VALUE,
            records.get(fluidKey)
                .longValue());
    }

    @Test
    public void gasEnergyCannotWrapIntoGeneration() {
        assertEquals(Long.MIN_VALUE, DrillProduction.gasCycleEnergy(-Long.MAX_VALUE, 2));
        assertEquals(Long.MIN_VALUE, DrillProduction.gasCycleEnergy(Long.MIN_VALUE / 2, 2));
        assertEquals(-Long.MAX_VALUE, DrillProduction.gasCycleEnergy(-Long.MAX_VALUE, 1));
    }

    @Test
    public void missingOrInvalidHatchCannotStartProduction() {
        for (int tier : new int[] { -1, ULV, MAX + 1 }) {
            assertFalse(DrillProduction.hasPowerTier(tier));
            assertEquals(0, DrillProduction.fluidAmount(0, tier, 4));
        }
        assertTrue(DrillProduction.hasPowerTier(LV));
        assertTrue(DrillProduction.hasPowerTier(MAX));
    }

    @Test
    public void machineAndVoltageMultipliersAreIndependentThroughTheThreshold() {
        long machine = 1;
        for (int rung = 0; rung <= 4; rung++) {
            int voltage = rung == 4 ? 4 : 2;
            assertEquals(1000 * machine * voltage, DrillProduction.fluidAmount(rung, LV, -1));
            assertEquals(1000 * machine * voltage * voltage, DrillProduction.fluidAmount(rung, MV, -1));
            machine *= 8;
        }
    }

    @Test
    public void eachDoublingAfterSixteenAddsOneFixedStep() {
        // 无尽机在 MV 已有 12 + 4 位；升钻头和升电压均使用同一条曲线。
        assertEquals(32_768_000, DrillProduction.fluidAmount(4, LV, 0));
        assertEquals(65_536_000, DrillProduction.fluidAmount(4, MV, -1));
        assertEquals(131_072_000, DrillProduction.fluidAmount(4, MV, 0));
        assertEquals(196_608_000, DrillProduction.fluidAmount(4, MV, 1));
        assertEquals(851_968_000, DrillProduction.fluidAmount(4, UV, -1));
        assertEquals(1_179_648_000, DrillProduction.fluidAmount(4, UV, 4));
        assertEquals(1_966_080_000, DrillProduction.fluidAmount(4, MAX, 4));
    }

    @Test
    public void everyLegalFluidOutputIsExactAndStrictlyIncreasingAlongAllThreeAxes() {
        for (int machine = 0; machine <= 4; machine++) {
            for (int tier = LV; tier <= MAX; tier++) {
                for (int drill = -1; drill <= 4; drill++) {
                    int amount = Math.toIntExact(DrillProduction.fluidAmount(machine, tier, drill));
                    int bits = 3 * machine + (machine == 4 ? 2 : 1) * (tier - LV + 1) + drill + 1;
                    long expected = (1000L << Math.min(bits, 16)) + Math.max(0, bits - 16) * 65_536_000L;
                    assertEquals(expected, amount);
                    assertTrue(amount > 0 && amount <= 1_966_080_000);
                    if (machine > 0) assertTrue(amount > DrillProduction.fluidAmount(machine - 1, tier, drill));
                    if (tier > LV) assertTrue(amount > DrillProduction.fluidAmount(machine, tier - 1, drill));
                    if (drill >= 0) assertTrue(amount > DrillProduction.fluidAmount(machine, tier, drill - 1));
                }
            }
        }
    }

    @Test
    public void largestNativeCycleTransfersOnceAndOnlyTheProtectedRemainderSurvivesReload() {
        int amount = Math.toIntExact(DrillProduction.fluidAmount(4, MAX, 4));
        DrillDelivery pending = new DrillDelivery(amount);
        pending.finish(true);
        assertTrue(pending.drain(offered -> {
            assertEquals(1_966_080_000, offered);
            return 128_000;
        }));
        NBTTagCompound tag = new NBTTagCompound();
        pending.save(tag);
        DrillDelivery loaded = DrillDelivery.load(tag);
        assertTrue(loaded.isProtected());
        assertEquals(1_965_952_000, loaded.remaining());
        assertTrue(loaded.drain(offered -> {
            assertEquals(1_965_952_000, offered);
            return offered;
        }));
        assertEquals(0, loaded.remaining());
        assertFalse(loaded.drain(offered -> { throw new AssertionError("Duplicate fluid delivery"); }));
    }

    @Test
    public void eachDrillRungDoublesGasAndLowTierFluid() {
        long multiplier = 1;
        for (int rung = -1; rung <= 4; rung++) {
            assertEquals(multiplier, DrillProduction.drillBonus(rung));
            assertEquals(2000 * multiplier, DrillProduction.fluidAmount(0, LV, rung));
            assertEquals(17 * multiplier, DrillProduction.gasAmount(17, 0, rung, 0, 1));
            multiplier *= 2;
        }
    }

    @Test
    public void gasVoltageQuadruplesWithoutChangingOverclockOrBatch() {
        assertEquals(17 * 4, DrillProduction.gasAmount(17, 1, -1, 0, 1));
        assertEquals(17 * 16 * 32 * 8 * 14, DrillProduction.gasAmount(17, 2, 4, 3, 14));
        assertEquals(Long.MAX_VALUE, DrillProduction.gasAmount(Long.MAX_VALUE / 2, 1, -1, 0, 1));
        assertEquals(Long.MAX_VALUE, DrillProduction.gasAmount(Long.MAX_VALUE / 2, 0, -1, 0, 3));
        assertEquals(Long.MAX_VALUE, DrillProduction.gasAmount(1, 32, -1, 0, 1));
    }
}
