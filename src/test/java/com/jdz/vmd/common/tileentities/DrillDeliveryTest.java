package com.jdz.vmd.common.tileentities;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

/** 分份输出、保留或销毁，以及存档。 */
public class DrillDeliveryTest {

    /** 每次最多收 int 上限，与 GT 的普通输出仓相同。 */
    private static long oneSlice(long offered) {
        return Math.min(offered, Integer.MAX_VALUE);
    }

    @Test
    public void fullAtCompletionThenPartialAndReloadPreservesOnlyRejectedAmount() {
        long amount = 268_435_456_000L;
        DrillDelivery output = new DrillDelivery(amount);
        output.finish(true);
        assertFalse(output.drain(offered -> 0));
        assertEquals(amount, output.remaining());
        long[] accepted = { Integer.MAX_VALUE, 213, 0 };
        AtomicInteger calls = new AtomicInteger();
        assertTrue(output.drain(offered -> accepted[calls.getAndIncrement()]));
        assertEquals(3, calls.get());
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
                received.addAndGet(oneSlice(offered));
                return oneSlice(offered);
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
                return oneSlice(offered);
            }));
            assertEquals(64, calls.get());
            assertEquals(Long.MAX_VALUE - 64L * Integer.MAX_VALUE, output.remaining());
        }
    }

    @Test
    public void voidingOnlyDiscardsOverflowWhenHatchesActuallyRejectIt() {
        DrillDelivery output = new DrillDelivery(3L * Integer.MAX_VALUE);
        output.finish(false);
        long[] accepted = { Integer.MAX_VALUE, 1, 0 };
        AtomicInteger calls = new AtomicInteger();
        assertTrue(output.drain(offered -> accepted[calls.getAndIncrement()]));
        assertEquals(3, calls.get());
        assertEquals(0, output.remaining());
    }

    @Test
    public void legacySiphonTagRetainsProtectionAndLongRemainder() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setLong("Remaining", 5_000_000_000L);
        tag.setBoolean("Protected", true);
        DrillDelivery legacy = DrillDelivery.load(tag);
        AtomicLong space = new AtomicLong(1200);
        assertTrue(legacy.drain(offered -> space.getAndSet(0)));
        assertEquals(4_999_998_800L, legacy.remaining());
        assertFalse(legacy.drain(offered -> 0));
        assertEquals(4_999_998_800L, legacy.remaining());
    }

    @Test
    public void everyOfferIsExactlyWhatRemains() {
        DrillDelivery output = new DrillDelivery(2L * Integer.MAX_VALUE + 7);
        output.finish(true);
        AtomicInteger calls = new AtomicInteger();
        output.drain(offered -> {
            assertEquals((2L - calls.getAndIncrement()) * Integer.MAX_VALUE + 7, offered);
            return oneSlice(offered);
        });
        assertEquals(3, calls.get());
        assertEquals(0, output.remaining());
    }
}
