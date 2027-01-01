package com.jdz.vmd.common.tileentities;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.fluids.FluidStack;

import org.junit.Test;

/**
 * 产物队列中不需要真实流体的部分。
 * 流体注册表在 JUnit 里无法加载，用到 FluidStack 的部分只能在游戏里验证。
 */
public class PendingDrillOutputsTest {

    private static final String IN_FLIGHT_KEY = "vmdDrillerInFlight";
    private static final String PENDING_KEY = "vmdDrillerPending";

    @Test
    public void idleAccountExposesNoInFlightAndFinishYieldsNothing() {
        PendingDrillOutputs outputs = new PendingDrillOutputs(IN_FLIGHT_KEY, PENDING_KEY);
        assertNull(outputs.inFlight());
        assertFalse(outputs.hasInFlight());
        assertTrue(outputs.isEmpty());
        // 由 GT 统计的产物不能再统计一次。
        for (boolean protect : new boolean[] { true, false }) {
            assertNull(outputs.finish(protect));
        }
        assertNull(outputs.inFlight());
    }

    @Test
    public void saveDropsAStaleInFlightKeySoReloadKeepsNativeOutputs() {
        PendingDrillOutputs outputs = new PendingDrillOutputs(IN_FLIGHT_KEY, PENDING_KEY);
        // 模拟标签里残留着上一次的数据，停机后存档必须清掉。
        NBTTagCompound tag = new NBTTagCompound();
        tag.setTag(IN_FLIGHT_KEY, new NBTTagCompound());
        outputs.cancel();
        assertNull(outputs.inFlight());
        outputs.save(tag);
        assertFalse(tag.hasKey(IN_FLIGHT_KEY));
        assertEquals(0, pendingCount(tag));

        PendingDrillOutputs reloaded = new PendingDrillOutputs(IN_FLIGHT_KEY, PENDING_KEY);
        reloaded.load(tag);
        assertFalse(reloaded.hasInFlight());
        assertNull(reloaded.inFlight());
        assertTrue(reloaded.isEmpty());
    }

    @Test
    public void legacyNativeOutputsWithoutFluidsLeaveTheAccountEmpty() {
        PendingDrillOutputs outputs = new PendingDrillOutputs(IN_FLIGHT_KEY, PENDING_KEY);
        // GT 的输出数组可能为空，或含有 null。
        outputs.complete(new FluidStack[] { null }, true);
        outputs.complete(new FluidStack[0], false);
        assertTrue(outputs.isEmpty());
        assertEquals(0, outputs.remaining());
        assertFalse(outputs.hasInFlight());
        assertNull(outputs.inFlight());
    }

    private static int pendingCount(NBTTagCompound tag) {
        NBTTagList pending = tag.getTagList(PENDING_KEY, Constants.NBT.TAG_COMPOUND);
        return pending.tagCount();
    }
}
