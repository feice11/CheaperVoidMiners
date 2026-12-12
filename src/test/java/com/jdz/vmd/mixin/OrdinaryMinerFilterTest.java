package com.jdz.vmd.mixin;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.cleanroommc.modularui.utils.item.ItemStackHandler;

import gregtech.api.util.GTUtility.ItemId;

/** 实际执行 MUI 槽重置、行映射和普通数据棒读写。 */
public class OrdinaryMinerFilterTest {

    @Test
    public void stableHandlerAndSameSizeResetAreDistinct() {
        ItemId ore = ItemId.create(new Item(), 7, null);
        ItemId other = ItemId.create(new Item(), 7, null);
        ItemStackHandler handler = new ItemStackHandler(2);
        handler.setStackInSlot(0, ore.getItemStack());
        List<ItemStack> saved = handler.getStacks();
        assertFalse(OrdinaryMinerFilter.changed(saved, handler));
        handler.setSize(2);
        assertTrue(OrdinaryMinerFilter.changed(saved, handler));
        ItemStackHandler next = OrdinaryMinerFilter.remap(saved, new ItemId[] { other, ore });
        assertNull(next.getStackInSlot(0));
        assertSame(
            ore.item(),
            next.getStackInSlot(1)
                .getItem());
    }

    @Test
    public void onlyEffectiveTableCanCopyAndPaste() {
        Object table = new Object();
        String name = OrdinaryMinerFilter.dimension(Collections.singletonMap("actual", table), table);
        ItemStackHandler handler = new ItemStackHandler(2);
        assertNull(OrdinaryMinerFilter.copy(null, handler, true));
        NBTTagCompound tag = OrdinaryMinerFilter.copy(name, handler, true);
        assertNotNull(OrdinaryMinerFilter.read(tag, "actual", null, new ItemId[0]));
        assertNull(OrdinaryMinerFilter.read(tag, "preview", null, new ItemId[0]));
        assertNull(OrdinaryMinerFilter.read(tag, null, null, new ItemId[0]));
    }
}
