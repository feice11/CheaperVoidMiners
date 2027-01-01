package com.jdz.vmd.common.tileentities;

import static gregtech.api.enums.VoltageIndex.HV;
import static gregtech.api.enums.VoltageIndex.LV;
import static gregtech.api.enums.VoltageIndex.MAX;
import static gregtech.api.enums.VoltageIndex.UEV;
import static gregtech.api.enums.VoltageIndex.UIV;
import static gregtech.api.enums.VoltageIndex.ULV;
import static gregtech.api.enums.VoltageIndex.UMV;
import static gregtech.api.enums.VoltageIndex.UV;
import static gregtech.api.enums.VoltageIndex.UXV;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongUnaryOperator;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import gregtech.common.tileentities.machines.multi.drone.production.RecordUtil;

/** 两种钻机的产量公式和统计。 */
public class DrillProductionTest {

    /** V 型、MAX 电压、无尽钻头，需要多个 tick 才能排完。 */
    private static final long MULTI_SLICE_CYCLE_MB = 3_051_757_812_500L;

    /** 1421 份 Integer.MAX_VALUE，加一份 183550113 mB。 */
    private static final int MULTI_SLICE_COUNT = 1422;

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

    /** 流体产量不能记到耗电上。 */
    @Test
    public void fluidCycleRecordsOnlyFluidBecauseControllerRecordsEnergySeparately() {
        long fluidKey = 0x1000000100000000L;
        Map<Long, Long> records = new HashMap<>();
        DrillProduction.recordFluidCycle(
            (key, amount) -> {
                if (records.put(key, amount) != null) throw new AssertionError("Duplicate production key: " + key);
            },
            fluidKey,
            MULTI_SLICE_CYCLE_MB);
        assertEquals(1, records.size());
        assertFalse(records.containsKey(RecordUtil.packEnergy()));
        assertEquals(
            MULTI_SLICE_CYCLE_MB,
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
    public void everyFluidOutputMatchesTheExactDecimalFormula() {
        int[] machines = { 1, 4, 16, 64, 256 };
        int[] drills = { 1, 2, 4, 8, 16, 32 };
        for (int machine = 0; machine < machines.length; machine++) {
            for (int tier = LV; tier <= MAX; tier++) {
                BigDecimal voltage = expectedVoltageMultiplier(machine, tier);
                for (int drill = -1; drill < drills.length - 1; drill++) {
                    long expected = voltage.multiply(BigDecimal.valueOf(1000L * machines[machine] * drills[drill + 1]))
                        .setScale(0, RoundingMode.FLOOR)
                        .longValueExact();
                    assertEquals(
                        "machine=" + machine + ", tier=" + tier + ", drill=" + drill,
                        expected,
                        DrillProduction.fluidAmount(machine, tier, drill));
                }
            }
        }
    }

    /** 用另一种算法核对产量公式。 */
    private static BigDecimal expectedVoltageMultiplier(int machine, int tier) {
        if (machine == 4) return new BigDecimal("2.5").pow(tier);
        BigDecimal growth = new BigDecimal(machine == 3 ? "1.75" : "1.5");
        return BigDecimal.valueOf(2)
            .pow(Math.min(tier, HV))
            .multiply(growth.pow(Math.max(0, tier - HV)))
            .min(BigDecimal.valueOf(machine == 3 ? 1024 : 512));
    }

    @Test
    public void voltageCapsApplyBeforeMachineAndDrillBonuses() {
        assertEquals(461_320L, DrillProduction.fluidAmount(0, UXV, -1));
        assertEquals(512_000L, DrillProduction.fluidAmount(0, MAX, -1));
        assertEquals(262_144_000L, DrillProduction.fluidAmount(2, MAX, 4));
        assertEquals(1_441_200_250L, DrillProduction.fluidAmount(3, UIV, 4));
        assertEquals(2_097_152_000L, DrillProduction.fluidAmount(3, UMV, 4));
        assertEquals(2_097_152_000L, DrillProduction.fluidAmount(3, MAX, 4));
        assertEquals(12_500_000_000L, DrillProduction.fluidAmount(4, UV, 4));
        assertEquals(MULTI_SLICE_CYCLE_MB, DrillProduction.fluidAmount(4, MAX, 4));
    }

    @Test
    public void onlyModelFourStopsAtTheTierWhereItsOutputIsCapped() {
        for (int machine = 0; machine <= 4; machine++) {
            for (int tier = LV; tier <= MAX; tier++) {
                int useful = DrillProduction.usefulTier(machine, tier);
                assertEquals(machine == 3 ? Math.min(tier, UMV) : tier, useful);
                long amount = DrillProduction.fluidAmount(machine, useful, 4);
                assertEquals(DrillProduction.fluidAmount(machine, tier, 4), amount);
                // 再低一档就会减产，说明封顶没有少算产量。
                assertTrue(DrillProduction.fluidAmount(machine, useful - 1, 4) < amount);
            }
            assertEquals(-1, DrillProduction.usefulTier(machine, -1));
        }
    }

    @Test
    public void fractionalOutputIsFlooredOnlyAfterApplyingTheDrill() {
        // 实际为 136687.5 mB，装铁钻头后刚好是整数。
        assertEquals(136_687L, DrillProduction.fluidAmount(0, UEV, -1));
        assertEquals(273_375L, DrillProduction.fluidAmount(0, UEV, 0));
        // 实际为 95367431640.625 mB。
        assertEquals(95_367_431_640L, DrillProduction.fluidAmount(4, MAX, -1));
        assertEquals(190_734_863_281L, DrillProduction.fluidAmount(4, MAX, 0));
    }

    /** 每次最多收 int 上限，与 GT 的普通输出仓相同。 */
    private static long slice(long offered) {
        return Math.min(offered, Integer.MAX_VALUE);
    }

    @Test
    public void multiSliceCycleTransfersOnceAndOnlyTheProtectedRemainderSurvivesReload() {
        long amount = DrillProduction.fluidAmount(4, MAX, 4);
        assertEquals(MULTI_SLICE_CYCLE_MB, amount);
        DrillDelivery pending = new DrillDelivery(amount);
        pending.finish(true);
        AtomicInteger slices = new AtomicInteger();
        assertTrue(pending.drain(offered -> {
            // 第一份全部收下，之后装满。
            return slices.incrementAndGet() == 1 ? slice(offered) : 0;
        }));
        assertEquals(2, slices.get());
        long remainder = amount - Integer.MAX_VALUE;
        assertEquals(remainder, pending.remaining());

        NBTTagCompound tag = new NBTTagCompound();
        pending.save(tag);
        DrillDelivery loaded = DrillDelivery.load(tag);
        assertTrue(loaded.isProtected());
        // 仍然装不下，要保留。
        assertFalse(loaded.drain(offered -> 0));
        assertEquals(remainder, loaded.remaining());
        // 第一份已经输出，还剩 1420 份整的和 1 份零头。
        AtomicLong received = new AtomicLong();
        AtomicLong lastOffered = new AtomicLong();
        slices.set(0);
        int drains = 0;
        while (loaded.remaining() > 0) {
            assertTrue(loaded.drain(offered -> {
                slices.incrementAndGet();
                lastOffered.set(offered);
                received.addAndGet(slice(offered));
                return slice(offered);
            }));
            drains++;
        }
        assertEquals(23, drains);
        assertEquals(MULTI_SLICE_COUNT - 1, slices.get());
        assertEquals(183_550_113, lastOffered.get());
        assertEquals(remainder, received.get());
        assertEquals(0, loaded.remaining());
        assertFalse(loaded.drain(offered -> { throw new AssertionError("Duplicate fluid delivery"); }));
    }

    @Test
    public void perTickSliceBudgetCarriesTheUndeliveredRemainderIntoLaterTicks() {
        for (boolean protect : new boolean[] { true, false }) {
            DrillDelivery output = new DrillDelivery(MULTI_SLICE_CYCLE_MB);
            output.finish(protect);
            AtomicLong received = new AtomicLong();
            AtomicInteger slices = new AtomicInteger();
            LongUnaryOperator acceptAll = offered -> {
                slices.incrementAndGet();
                received.addAndGet(slice(offered));
                return slice(offered);
            };
            // 每次最多输出 64 份。没轮到的部分不算装不下，不能销毁。
            int budgetDrains = MULTI_SLICE_COUNT / DrillDelivery.PASSES_PER_TICK;
            for (int drain = 1; drain <= budgetDrains; drain++) {
                assertTrue(output.drain(acceptAll));
                assertEquals(DrillDelivery.PASSES_PER_TICK * drain, slices.get());
                assertEquals(MULTI_SLICE_CYCLE_MB - received.get(), output.remaining());
            }
            // 最后一次输出剩下的 14 份。
            assertTrue(output.drain(acceptAll));
            assertEquals(MULTI_SLICE_COUNT, slices.get());
            assertEquals(MULTI_SLICE_CYCLE_MB, received.get());
            assertEquals(0, output.remaining());
            assertFalse(output.drain(offered -> { throw new AssertionError("Budget exhaustion voided fluid"); }));
        }
    }

    @Test
    public void eachDrillRungDoublesGasAndLowTierFluid() {
        long multiplier = 1;
        for (int rung = -1; rung <= 4; rung++) {
            assertEquals(multiplier, DrillProduction.drillBonus(rung));
            assertEquals(2000 * multiplier, DrillProduction.fluidAmount(0, LV, rung));
            assertEquals(17 * multiplier, DrillProduction.gasAmount(17, 0, rung, false, 1));
            multiplier *= 2;
        }
    }

    /** 电压不够时不减产，高 6 档起封顶，差距再大也不能溢出。 */
    @Test
    public void gasVoltageDoublesUntilCappedAtFortyEight() {
        assertEquals(17L, DrillProduction.gasAmount(17, Integer.MIN_VALUE, -1, false, 1));
        assertEquals(17L, DrillProduction.gasAmount(17, -1, -1, false, 1));
        long[] multipliers = { 1, 2, 4, 8, 16, 32, 48 };
        for (int difference = 0; difference < multipliers.length; difference++) {
            assertEquals(17 * multipliers[difference], DrillProduction.gasAmount(17, difference, -1, false, 1));
        }
        for (int difference : new int[] { 7, 32, 63, 64, Integer.MAX_VALUE }) {
            assertEquals(48L, DrillProduction.gasAmount(1, difference, -1, false, 1));
        }
    }

    /** 电压封顶后，其他倍率仍然有效。 */
    @Test
    public void gasVoltageAndSingleOverclockMultiplyIndependentlyOfDrillAndBatch() {
        assertEquals(17L * 2, DrillProduction.gasAmount(17, 0, -1, true, 1));
        assertEquals(17L * 2 * 32 * 14, DrillProduction.gasAmount(17, 1, 4, false, 14));
        assertEquals(17L * 2 * 32 * 14 * 2, DrillProduction.gasAmount(17, 1, 4, true, 14));
        assertEquals(17L * 4 * 32 * 14, DrillProduction.gasAmount(17, 2, 4, false, 14));
        assertEquals(17L * 4 * 32 * 14 * 2, DrillProduction.gasAmount(17, 2, 4, true, 14));
        assertEquals(17L * 48 * 32 * 14, DrillProduction.gasAmount(17, 6, 4, false, 14));
        assertEquals(17L * 48 * 32 * 14 * 2, DrillProduction.gasAmount(17, 6, 4, true, 14));
        // 氘 111111 mB，高 3 档 ×8，硅岩钻头 ×16。
        assertEquals(14_222_208L, DrillProduction.gasAmount(111_111, 3, 3, false, 1));
    }

    /** 检查刚好不溢出和刚好溢出的两个值。 */
    @Test
    public void cappedGasVoltageSaturatesOnlyBeyondTheLastExactProduct() {
        long limit = Long.MAX_VALUE / 48;
        assertEquals(limit * 48, DrillProduction.gasAmount(limit, 6, -1, false, 1));
        assertEquals(Long.MAX_VALUE, DrillProduction.gasAmount(limit + 1, 6, -1, false, 1));

        long multiplier = 48L * 32 * 2 * 14;
        long stackedLimit = Long.MAX_VALUE / multiplier;
        assertEquals(stackedLimit * multiplier, DrillProduction.gasAmount(stackedLimit, 7, 4, true, 14));
        assertEquals(Long.MAX_VALUE, DrillProduction.gasAmount(stackedLimit + 1, 7, 4, true, 14));
    }

    @Test
    public void gasAmountClipsAtTheLongLimit() {
        long halfLimit = Long.MAX_VALUE / 2;
        assertEquals(Long.MAX_VALUE - 1, DrillProduction.gasAmount(halfLimit, 0, -1, true, 1));
        assertEquals(Long.MAX_VALUE, DrillProduction.gasAmount(halfLimit + 1, 0, -1, true, 1));
        assertEquals(Long.MAX_VALUE - 1, DrillProduction.gasAmount(halfLimit, 1, -1, false, 1));
        assertEquals(Long.MAX_VALUE, DrillProduction.gasAmount(halfLimit + 1, 1, -1, false, 1));
        assertEquals(Long.MAX_VALUE, DrillProduction.gasAmount(halfLimit, 0, -1, false, 3));
    }
}
