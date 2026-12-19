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
 * 待排账目中不依赖流体注册表的契约。
 * 经 FluidStack 的生命周期（start、含有效流体的 complete、读回存档）无法在纯 JUnit 下运行：
 * FluidRegistry 的静态初始化依赖 LaunchClassLoader，这部分留给游戏内验证。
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
        // 原生周期由 GT 统计入队；没有在制产物时不得再交出一份产量，否则流体会被重复统计。
        for (boolean protect : new boolean[] { true, false }) {
            assertNull(outputs.finish(protect));
        }
        assertNull(outputs.inFlight());
    }

    @Test
    public void saveDropsAStaleInFlightKeySoReloadKeepsNativeOutputs() {
        PendingDrillOutputs outputs = new PendingDrillOutputs(IN_FLIGHT_KEY, PENDING_KEY);
        // 模拟上一份存档残留的在制键；停机取消在制后，下一次写盘不得继续携带它。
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
        // GT 的原生输出数组允许 null 项与空数组，接管旧存档时不得因此生成待排产物或在制记录。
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
