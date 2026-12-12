package com.jdz.vmd.common.tileentities;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

/** 以实际可接收量模拟仓容量变化，验证分片、保护策略和存档守恒。 */
public class DrillDeliveryTest {

    @Test
    public void fullAtCompletionThenPartialAndReloadPreservesOnlyRejectedAmount() {
        long amount = 268_435_456_000L;
        DrillDelivery output = new DrillDelivery(amount);
        output.finish(true);
        assertFalse(output.drain(offered -> 0));
        assertEquals(amount, output.remaining());
        AtomicInteger calls = new AtomicInteger();
        assertTrue(output.drain(offered -> calls.incrementAndGet() == 1 ? offered : 213));
        assertEquals(2, calls.get());
        long rejected = amount - Integer.MAX_VALUE - 213;
        assertEquals(rejected, output.remaining());

        NBTTagCompound tag = new NBTTagCompound();
        output.save(tag);
        DrillDelivery restored = DrillDelivery.load(tag);
        assertTrue(restored.isProtected());
        assertFalse(restored.drain(offered -> 0));
        assertEquals(rejected, restored.remaining());
        AtomicLong received = new AtomicLong();
        for (int tick = 0; tick < 2; tick++) {
            assertTrue(restored.drain(offered -> {
                received.addAndGet(offered);
                return offered;
            }));
        }
        assertEquals(rejected, received.get());
        assertEquals(0, restored.remaining());
        assertFalse(restored.drain(offered -> { throw new AssertionError("Completed output delivered twice"); }));
    }

    @Test
    public void hugeOutputIsBoundedAndBudgetExhaustionDoesNotVoid() {
        for (boolean protect : new boolean[] { true, false }) {
            DrillDelivery output = new DrillDelivery(Long.MAX_VALUE);
            output.finish(protect);
            AtomicInteger calls = new AtomicInteger();
            assertTrue(output.drain(offered -> {
                calls.incrementAndGet();
                return offered;
            }));
            assertEquals(64, calls.get());
            assertEquals(Long.MAX_VALUE - 64L * Integer.MAX_VALUE, output.remaining());
        }
    }

    @Test
    public void voidingOnlyDiscardsOverflowWhenHatchesActuallyRejectIt() {
        DrillDelivery output = new DrillDelivery(3L * Integer.MAX_VALUE);
        output.finish(false);
        AtomicInteger calls = new AtomicInteger();
        assertTrue(output.drain(offered -> calls.incrementAndGet() == 1 ? offered : 1));
        assertEquals(2, calls.get());
        assertEquals(0, output.remaining());
    }

    @Test
    public void legacySiphonTagRetainsProtectionAndLongRemainder() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setLong("Remaining", 5_000_000_000L);
        tag.setBoolean("Protected", true);
        DrillDelivery legacy = DrillDelivery.load(tag);
        assertTrue(legacy.drain(offered -> 1200));
        assertEquals(4_999_998_800L, legacy.remaining());
        assertFalse(legacy.drain(offered -> 0));
        assertEquals(4_999_998_800L, legacy.remaining());
    }

    @Test
    public void exactFinalSliceDoesNotRoundUpToIntLimit() {
        DrillDelivery output = new DrillDelivery(2L * Integer.MAX_VALUE + 7);
        output.finish(true);
        AtomicInteger calls = new AtomicInteger();
        output.drain(offered -> {
            assertEquals(calls.incrementAndGet() == 3 ? 7 : Integer.MAX_VALUE, offered);
            return offered;
        });
        assertEquals(3, calls.get());
        assertEquals(0, output.remaining());
    }
}
