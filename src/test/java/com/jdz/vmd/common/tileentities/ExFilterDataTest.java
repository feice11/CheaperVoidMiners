package com.jdz.vmd.common.tileentities;

import static net.minecraftforge.common.util.Constants.NBT.TAG_COMPOUND;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.junit.Test;

import bwcrossmod.galacticgreg.MTEVoidMinerBase;

/** 使用真实 NBT 验证数据棒维度、稀疏槽及无副作用的读写边界。 */
public class ExFilterDataTest {

    /** 构造一个位于稀疏槽尾部、含附加标签的 MUI 勾选。 */
    private static NBTTagCompound selection() {
        NBTTagCompound item = new NBTTagCompound();
        item.setShort("id", (short) 14);
        item.setShort("Damage", (short) 2);
        item.setInteger("Count", 1);
        item.setInteger("Slot", 9);
        item.setTag("tag", new NBTTagCompound());
        NBTTagList entries = new NBTTagList();
        entries.appendTag(item);
        NBTTagCompound selection = new NBTTagCompound();
        selection.setInteger("Size", 10);
        selection.setTag("Items", entries);
        return selection;
    }

    private static NBTTagCompound first(NBTTagCompound selection) {
        return selection.getTagList("Items", TAG_COMPOUND)
            .getCompoundTagAt(0);
    }

    @Test
    public void roundTripDoesNotAliasSourceOrStickEvenWithoutWorldDefinition() {
        NBTTagCompound original = selection();
        NBTTagCompound stick = ExFilterData.copy("Moon", original, true, false);
        assertEquals("Moon", stick.getString("dimension"));
        assertEquals("voidMiner", stick.getString("type"));
        assertTrue(stick.getBoolean("blacklist"));
        NBTTagCompound stored = stick.getCompoundTag("selected");
        first(original).getCompoundTag("tag")
            .setInteger("value", 3);
        assertEquals(selection(), stored);
        NBTTagCompound restored = ExFilterData.readSelection(stick, "Moon", null);
        assertEquals(1, restored.getInteger("Size"));
        assertEquals(0, first(restored).getInteger("Slot"));
        first(restored).getCompoundTag("tag")
            .setInteger("value", 4);
        assertEquals(selection(), stored);
    }

    /** GT 和 GTNL 的普通矿机都先比较类型，不等于 voidMiner 就在改动过滤配置前返回。 */
    @Test
    public void exclusiveStickUsesATypeOnlyExAccepts() {
        NBTTagCompound stick = ExFilterData.copy("Moon", selection(), true, true);
        assertEquals(ExFilterData.EX_DATA_IDENTIFIER, stick.getString("type"));
        assertNotEquals(MTEVoidMinerBase.COPIED_DATA_IDENTIFIER, stick.getString("type"));
        assertEquals(selection(), stick.getCompoundTag("selected"));
        assertNotNull(ExFilterData.readSelection(stick, "Moon", null));
        assertNull(ExFilterData.readSelection(stick, "Overworld", null));
        stick.setString("type", "outputBus");
        assertNull(ExFilterData.readSelection(stick, "Moon", null));
    }

    @Test
    public void onlyEffectiveTableNameOrItsLegacyIdentifierMatches() {
        NBTTagCompound stick = ExFilterData.copy("Moon", selection(), false, false);
        assertNotNull(ExFilterData.readSelection(stick, "Moon", "GC_Moon"));
        stick.setString("dimension", "GC_Moon");
        assertNotNull(ExFilterData.readSelection(stick, "Moon", "GC_Moon"));
        assertNull(ExFilterData.readSelection(stick, "Moon", null));
        for (String wrong : new String[] { "Overworld", "GT_Overworld", "", "unknown", "iiznotdefined" }) {
            stick.setString("dimension", wrong);
            assertNull(ExFilterData.readSelection(stick, "Moon", "GC_Moon"));
            assertNull(ExFilterData.readSelection(stick, "Moon", "iiznotdefined"));
        }
    }

    @Test
    public void emptyMissingAndForeignDataAreNotSelections() {
        assertNull(ExFilterData.copy(null, selection(), false, false));
        assertNull(ExFilterData.copy("Moon", new NBTTagCompound(), false, false));
        assertNull(ExFilterData.readSelection(null, "Moon", null));
        for (String key : new String[] { "type", "dimension", "selected", "blacklist" }) {
            NBTTagCompound stick = ExFilterData.copy("Moon", selection(), false, false);
            stick.removeTag(key);
            assertNull(ExFilterData.readSelection(stick, "Moon", null));
        }
        NBTTagCompound stick = ExFilterData.copy("Moon", selection(), false, false);
        stick.getCompoundTag("selected")
            .setTag("Items", new NBTTagList());
        assertNull(ExFilterData.readSelection(stick, "Moon", null));
    }

    @Test
    public void malformedSlotRejectsWholePasteAndLargeDeclaredSizeIsNotAllocated() {
        NBTTagCompound stick = ExFilterData.copy("Moon", selection(), false, false);
        NBTTagCompound data = stick.getCompoundTag("selected");
        data.setInteger("Size", Integer.MAX_VALUE);
        assertEquals(
            1,
            ExFilterData.readSelection(stick, "Moon", null)
                .getInteger("Size"));
        NBTTagCompound extra = (NBTTagCompound) first(data).copy();
        data.getTagList("Items", TAG_COMPOUND)
            .appendTag(extra);
        assertNull(ExFilterData.readSelection(stick, "Moon", null));
        extra.setInteger("Slot", -1);
        assertNull(ExFilterData.readSelection(stick, "Moon", null));
        extra.setInteger("Slot", Integer.MAX_VALUE);
        assertNull(ExFilterData.readSelection(stick, "Moon", null));
        extra.setInteger("Slot", 0);
        extra.setInteger("Count", 0);
        assertNull(ExFilterData.readSelection(stick, "Moon", null));
    }
}
