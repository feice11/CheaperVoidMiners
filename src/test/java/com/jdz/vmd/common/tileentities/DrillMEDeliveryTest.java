package com.jdz.vmd.common.tileentities;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import gregtech.api.enums.VoltageIndex;

/** 模拟 ME 输出仓，检查三种输出方式。 */
public class DrillMEDeliveryTest {

    /** UHV 下装无尽钻头的 V 型，一批 312.5 亿，远超 int 上限。 */
    @Test
    public void plainHatchTakesTheWholeBatchAtOnceWithOrWithoutProtection() {
        long batch = DrillProduction.fluidAmount(DrillProduction.INFINITY_RUNG, VoltageIndex.UHV, 4);
        assertEquals(31_250_000_000L, batch);
        for (boolean protect : new boolean[] { false, true }) {
            Hatch hatch = new Hatch();
            hatch.mode = protect ? DrillMEDelivery.PROTECTED : DrillMEDelivery.UNPROTECTED;
            DrillDelivery output = new DrillDelivery(batch);
            output.finish(protect);
            assertTrue(output.drain(hatch::deliver));
            assertEquals(batch, hatch.cached);
            assertEquals(0, output.remaining());
            assertEquals(1, hatch.transactions);
        }
    }

    @Test
    public void fullPlainHatchTakesNothingMoreUntilItFlushes() {
        Hatch hatch = new Hatch();
        hatch.mode = DrillMEDelivery.PROTECTED;
        long batch = 3L * Integer.MAX_VALUE;
        assertEquals(batch, hatch.deliver(batch));
        DrillDelivery next = new DrillDelivery(batch);
        next.finish(true);
        assertFalse(next.drain(hatch::deliver));
        assertEquals(batch, next.remaining());
        assertEquals(batch, hatch.cached);
        hatch.cached = 0;
        assertTrue(next.drain(hatch::deliver));
        assertEquals(batch, hatch.cached);
        assertEquals(0, next.remaining());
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
    public void checkedOrCellHatchesNeverExceedTheirSpace() {
        Hatch hatch = new Hatch();
        hatch.checkMode = true;
        assertEquals(128_000, hatch.deliver(256_000));
        hatch.cached = 0;
        hatch.checkMode = false;
        hatch.hasCell = true;
        assertEquals(128_000, hatch.deliver(256_000));
        for (boolean checkMode : new boolean[] { false, true }) {
            hatch.cached = 0;
            hatch.checkMode = checkMode;
            hatch.hasCell = !checkMode;
            hatch.mode = DrillMEDelivery.PROTECTED;
            assertEquals(128_000, hatch.deliver(5_000_000_000L));
            assertEquals(0, hatch.deliver(1));
        }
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

    /** 普通规则允许同一 tick 继续放入，只有配方规则才检查 Check + Cache 的元件。 */
    private static final class Hatch {

        private DrillMEDelivery mode = DrillMEDelivery.UNPROTECTED;
        private boolean checkMode;
        private boolean hasCell;
        private boolean matchesFilter = true;
        private long cellSpace = Long.MAX_VALUE;
        private int transactions;
        private long cached;

        private long deliver(long amount) {
            return mode.deliver(amount, 128_000 - cached, checkMode, hasCell, (offered, recipeCheck, commit) -> {
                transactions++;
                if (!matchesFilter) return 0;
                long accepted = recipeCheck && checkMode && hasCell ? Math.min(offered, cellSpace) : offered;
                if (commit) {
                    cached += accepted;
                    if (hasCell && checkMode) cellSpace -= accepted;
                }
                return accepted;
            });
        }
    }
}
