package com.jdz.vmd.mixin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.cleanroommc.modularui.utils.item.ItemStackHandler;

import gregtech.api.util.GTUtility.ItemId;

/** 直接执行普通机快照、首 tick 临时槽及 GT 按行勾选恢复，不需要启动游戏注册表。 */
public class OrdinaryMinerCycleTest {

    /** 实际执行 NBT 跨实例续跑，不共享原周期对象。 */
    private static OrdinaryMinerCycle reload(OrdinaryMinerCycle cycle, int duration) {
        NBTTagCompound tag = new NBTTagCompound();
        OrdinaryMinerCycle.save(tag, cycle, duration);
        return OrdinaryMinerCycle.load((NBTTagCompound) tag.copy(), duration, 2);
    }

    @Test
    public void changedOrRemovedMarkerOnlyAffectsNextCycle() {
        ItemStack a = new ItemStack(new Item());
        ItemStack b = new ItemStack(new Item());
        OrdinaryMinerCycle cycle = reload(OrdinaryMinerCycle.start("A", "tableA", 32, 16, true), 160);
        assertEquals(32, cycle.multiplier);
        assertEquals(16, cycle.batchMultiplier);
        assertTrue(cycle.batchMode);
        assertTrue(cycle.accepts("tableA"));
        assertFalse(cycle.accepts("tableB"));
        assertFalse(cycle.accepts(null));
        for (ItemStack actual : new ItemStack[] { b, null }) {
            ItemStack[] inventory = { null, actual };
            cycle.rebuild(inventory, 1, marker -> {
                assertEquals("A", marker);
                return a;
            }, () -> assertSame(a, inventory[1]));
            assertSame(actual, inventory[1]);
        }
    }

    @Test
    public void localCycleTemporarilyClearsSlotEvenWhenProviderThrows() {
        ItemStack b = new ItemStack(new Item());
        ItemStack[] inventory = { null, b };
        OrdinaryMinerCycle local = reload(OrdinaryMinerCycle.start(null, "local", 2, 1, false), 10);
        assertThrows(IllegalStateException.class, () -> local.rebuild(inventory, 1, marker -> b, () -> {
            assertNull(inventory[1]);
            throw new IllegalStateException("provider failed");
        }));
        assertSame(b, inventory[1]);
    }

    @Test
    public void externalBatchKeepsActualGasMultiplierAndIndependentRollCount() {
        OrdinaryMinerCycle cycle = reload(OrdinaryMinerCycle.start("A", "tableA", 128, 1, true), 128);
        assertEquals(128, cycle.multiplier);
        assertEquals(1, cycle.batchMultiplier);
        assertTrue(cycle.batchMode);
        ItemId ore = ItemId.create(new Item(), 5, null);
        ItemId other = ItemId.create(new Item(), 1, null);
        ItemStackHandler selection = new ItemStackHandler(1);
        selection.setStackInSlot(0, ore.getItemStack());
        ItemStackHandler restored = OrdinaryMinerFilter.remap(selection.getStacks(), new ItemId[] { ore, other });
        assertNull(restored.getStackInSlot(0));
        assertSame(
            ore.item(),
            restored.getStackInSlot(1)
                .getItem());
    }

    @Test
    public void invalidArraySizesNeverReachGtAndIdleClearsReusedTag() {
        NBTTagCompound tag = new NBTTagCompound();
        OrdinaryMinerCycle cycle = OrdinaryMinerCycle.start("A", "tableA", 16, 16, true);
        OrdinaryMinerCycle.save(tag, cycle, 160);
        for (int invalid : new int[] { -1, 0, 2, Integer.MAX_VALUE }) {
            tag.getCompoundTag("vmd$ordinaryCycle")
                .setInteger("batchMultiplier", invalid);
            assertEquals(16, OrdinaryMinerCycle.load(tag, 160, 2).batchMultiplier);
            assertEquals(1, OrdinaryMinerCycle.load(tag, 128, 2).batchMultiplier);
        }
        OrdinaryMinerCycle.save(tag, cycle, 0);
        assertFalse(tag.hasKey("vmd$ordinaryCycle"));
        assertNull(OrdinaryMinerCycle.load(tag, 0, 2));
        OrdinaryMinerCycle.save(tag, OrdinaryMinerCycle.start(null, null, 2, 1, false), 10);
        assertFalse(tag.hasKey("vmd$ordinaryCycle"));
    }

    @Test
    public void legacyProviderMarkerWinsAndMissingGasIsNotRecharged() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("vmd$lastDimOverride", "None");
        tag.setString("mLastDimensionOverride", "A");
        tag.setString("vmTweak$activeDropMapDimension", "tableA");
        OrdinaryMinerCycle legacy = OrdinaryMinerCycle.load(tag, 128, 3);
        assertTrue(legacy.accepts("tableA"));
        assertTrue(legacy.batchMode);
        assertEquals(3, legacy.multiplier);
        ItemStack[] inventory = { null, null };
        ItemStack a = new ItemStack(new Item());
        legacy.rebuild(inventory, 1, key -> "A".equals(key) ? a : null, () -> assertSame(a, inventory[1]));
        assertNull(inventory[1]);
        OrdinaryMinerCycle gt = OrdinaryMinerCycle.load(new NBTTagCompound(), 160, 2);
        assertEquals(16, gt.batchMultiplier);
        assertFalse(reload(gt.resolve("A", "tableA"), 160).accepts("tableB"));
    }
}
