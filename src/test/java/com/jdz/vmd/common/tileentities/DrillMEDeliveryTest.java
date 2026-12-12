package com.jdz.vmd.common.tileentities;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 在真实的交付分片循环中模拟 GT 的整笔缓存、配方检查和元件部分拒收。 */
public class DrillMEDeliveryTest {

    @Test
    public void ordinaryUncheckedHatchCanTakeAWholeSliceButNotEverySliceInTheSameTick() {
        Hatch hatch = new Hatch();
        DrillDelivery output = new DrillDelivery(256_000);
        output.finish(false);
        assertTrue(output.drain(hatch::deliver));
        assertEquals(256_000, hatch.cached);
        assertEquals(0, output.remaining());
        assertEquals(1, hatch.transactions);

        hatch.cached = 0;
        DrillDelivery huge = new DrillDelivery(Long.MAX_VALUE);
        huge.finish(false);
        assertTrue(huge.drain(hatch::deliver));
        assertEquals(Integer.MAX_VALUE, hatch.cached);
        assertEquals(2, hatch.transactions);
        assertEquals(0, huge.remaining());
    }

    @Test
    public void oneFreeMillibucketAllowsTheWholeOfferButZeroDoesNot() {
        Hatch hatch = new Hatch();
        hatch.cached = 128_000;
        assertEquals(0, hatch.deliver(256_000));
        assertEquals(0, hatch.transactions);
        hatch.cached--;
        assertEquals(256_000, hatch.deliver(256_000));
        assertEquals(383_999, hatch.cached);
        assertEquals(1, hatch.transactions);
    }

    @Test
    public void wholeSliceExceptionDoesNotApplyToCheckedCellOrProtectedOutputs() {
        Hatch hatch = new Hatch();
        hatch.checkMode = true;
        assertEquals(128_000, hatch.deliver(256_000));
        hatch.cached = 0;
        hatch.checkMode = false;
        hatch.hasCell = true;
        assertEquals(128_000, hatch.deliver(256_000));
        hatch.cached = 0;
        hatch.hasCell = false;
        hatch.mode = DrillMEDelivery.PROTECTED;
        assertEquals(128_000, hatch.deliver(256_000));
    }

    @Test
    public void probeChecksCellAndFilterWithoutCommittingAndProtectedOutputKeepsRejections() {
        Hatch hatch = new Hatch();
        hatch.checkMode = true;
        hatch.hasCell = true;
        hatch.mode = DrillMEDelivery.PROBE;
        hatch.cellSpace = 0;
        assertEquals(0, hatch.deliver(1));
        hatch.cellSpace = 320;
        hatch.matchesFilter = false;
        assertEquals(0, hatch.deliver(1));
        hatch.matchesFilter = true;
        assertEquals(1, hatch.deliver(1));
        assertEquals(0, hatch.cached);

        hatch.mode = DrillMEDelivery.PROTECTED;
        DrillDelivery output = new DrillDelivery(1000);
        output.finish(true);
        assertTrue(output.drain(hatch::deliver));
        assertEquals(320, hatch.cached);
        assertEquals(680, output.remaining());
        assertFalse(output.drain(hatch::deliver));
        hatch.cellSpace = 680;
        assertTrue(output.drain(hatch::deliver));
        assertEquals(1000, hatch.cached);
        assertEquals(0, output.remaining());
    }

    /** 非配方事务允许同 tick 继续塞入；只有配方事务才会查询 Check+Cache 元件。 */
    private static final class Hatch {

        private DrillMEDelivery mode = DrillMEDelivery.UNPROTECTED;
        private boolean checkMode;
        private boolean hasCell;
        private boolean matchesFilter = true;
        private int cellSpace = Integer.MAX_VALUE;
        private int transactions;
        private long cached;

        private int deliver(int amount) {
            return mode.deliver(amount, 128_000 - cached, checkMode, hasCell, (offered, recipeCheck, commit) -> {
                transactions++;
                if (!matchesFilter) return 0;
                int accepted = recipeCheck && checkMode && hasCell ? Math.min(offered, cellSpace) : offered;
                if (commit) {
                    cached += accepted;
                    if (hasCell && checkMode) cellSpace -= accepted;
                }
                return accepted;
            });
        }
    }
}
