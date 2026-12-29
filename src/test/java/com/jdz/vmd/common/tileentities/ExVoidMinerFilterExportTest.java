package com.jdz.vmd.common.tileentities;

import static net.minecraftforge.common.util.Constants.NBT.TAG_COMPOUND;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.junit.Test;

import com.cleanroommc.modularui.utils.item.ItemStackHandler;
import com.jdz.vmd.common.tileentities.ExVoidMinerFilter.Operation;
import com.jdz.vmd.common.tileentities.ExVoidMinerFilter.View;

import gregtech.api.util.GTUtility.ItemId;

/** 只替代游戏启动时注册的矿物分组和物品编号，实际执行 EX 索引、MUI 序列化和数据棒读写。 */
public class ExVoidMinerFilterExportTest {

    private final ItemId stone = ore(7, "copper");
    private final ItemId small = ore(7, "smallCopper");
    private final ItemId granite = ore(9, "copper");
    private final ItemId tin = ore(2, "tin");
    private final ItemId hidden = ore(15, "otherDimension");
    private final ItemId[] ores = { granite, stone, tin, small };
    private final ExVoidMinerFilter filter = new ExVoidMinerFilter(
        1,
        ores,
        null,
        stack -> stack.getTagCompound()
            .getString("group"),
        item -> item == small.item() ? 1 : 2);

    /** 不向全局注册表写入测试物品。 */
    private static ItemId ore(int meta, String group) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("group", group);
        return ItemId.create(new Item(), meta, tag);
    }

    /** 构造 EX 内部勾选或数据棒读取后已压紧的槽位。 */
    private static ItemStackHandler compact(ItemId... entries) {
        ItemStackHandler result = new ItemStackHandler(entries.length);
        for (int i = 0; i < entries.length; i++) result.setStackInSlot(i, entries[i].getItemStack());
        return result;
    }

    /** 同组堆栈也必须保留每行自己的物品、metadata 和附加标签。 */
    private static void assertStack(ItemStackHandler handler, int slot, ItemId expected) {
        ItemStack actual = handler.getStackInSlot(slot);
        assertSame(expected.item(), actual.getItem());
        assertEquals(expected.metaData(), actual.getItemDamage());
        assertEquals(expected.nbt(), actual.getTagCompound());
    }

    /** Size 是整表容量，Items 只应包含给定槽位。 */
    private static void assertSlots(NBTTagCompound selection, int size, int... slots) {
        assertEquals(size, selection.getInteger("Size"));
        NBTTagList items = selection.getTagList("Items", TAG_COMPOUND);
        assertEquals(slots.length, items.tagCount());
        for (int i = 0; i < slots.length; i++) {
            NBTTagCompound item = items.getCompoundTagAt(i);
            assertEquals(slots[i], item.getInteger("Slot"));
        }
    }

    @Test
    public void twoClicksAtOneRevisionRestoreTheSelectionWithoutAnIntermediateSnapshot() {
        ItemStackHandler initial = compact(hidden, tin, small);
        View before = filter.view(initial, false);
        ItemStackHandler first = filter.edit(initial, before.revision, 2, Operation.TOGGLE);
        assertStack(first, 3, stone);
        ItemStackHandler second = filter.edit(first, before.revision, 2, Operation.TOGGLE);
        assertEquals(before, filter.view(second, false));
        assertStack(second, 0, hidden);
        assertStack(second, 1, tin);
        assertStack(second, 2, small);
        assertNull(second.getStackInSlot(3));
    }

    @Test
    public void togglingEitherHostRockAffectsTheWholeGroupButNotSmallOre() {
        ItemStackHandler initial = compact(stone, granite, small, hidden);
        View before = filter.view(initial, false);
        ItemStackHandler first = filter.edit(initial, before.revision, 3, Operation.TOGGLE);
        View cleared = filter.view(first, false);
        assertFalse(cleared.isSelected(2));
        assertFalse(cleared.isSelected(3));
        assertTrue(cleared.isSelected(1));
        assertStack(first, 3, hidden);
        ItemStackHandler second = filter.edit(first, before.revision, 2, Operation.TOGGLE);
        assertEquals(before, filter.view(second, false));
        assertStack(second, 0, stone);
        assertNull(second.getStackInSlot(1));
    }

    @Test
    public void modeDoubleClickUsesLiveModeAndExplicitModesRemainIdempotent() {
        long revision = filter.revision();
        for (boolean initial : new boolean[] { false, true }) {
            boolean first = filter.editMode(initial, revision, -1, Operation.TOGGLE_MODE);
            assertEquals(!initial, first);
            assertEquals(initial, filter.editMode(first, revision, -1, Operation.TOGGLE_MODE));
            assertTrue(filter.editMode(initial, revision, -1, Operation.BLACKLIST));
            assertFalse(filter.editMode(initial, revision, -1, Operation.WHITELIST));
        }
    }

    @Test
    public void staleRevisionAndWrongRowShapeCannotToggleSelectionOrMode() {
        ItemStackHandler selected = compact(granite);
        long revision = filter.revision();
        long stale = revision - 1;
        assertFalse(filter.accepts(stale, 2, Operation.TOGGLE));
        assertSame(selected, filter.edit(selected, stale, 2, Operation.TOGGLE));
        assertFalse(filter.accepts(stale, -1, Operation.TOGGLE_MODE));
        assertTrue(filter.editMode(true, stale, -1, Operation.TOGGLE_MODE));
        for (int row : new int[] { -1, ores.length }) {
            assertFalse(filter.accepts(revision, row, Operation.TOGGLE));
            assertSame(selected, filter.edit(selected, revision, row, Operation.TOGGLE));
        }
        assertFalse(filter.accepts(revision, 2, Operation.TOGGLE_MODE));
        assertFalse(filter.editMode(false, revision, 2, Operation.TOGGLE_MODE));
        assertStack(selected, 0, granite);
    }

    @Test
    public void bulkAndExplicitActionsStayIdempotentWhenMixedWithToggles() {
        long revision = filter.revision();
        ItemStackHandler all = filter.edit(compact(hidden), revision, -1, Operation.SELECT_ALL);
        assertSame(all, filter.edit(all, revision, -1, Operation.SELECT_ALL));
        assertSame(all, filter.edit(all, revision, 3, Operation.SELECT));
        ItemStackHandler less = filter.edit(all, revision, 2, Operation.TOGGLE);
        assertSame(less, filter.edit(less, revision, 3, Operation.DESELECT));
        ItemStackHandler restored = filter.edit(less, revision, -1, Operation.SELECT_ALL);
        View view = filter.view(restored, false);
        for (int row = 0; row < ores.length; row++) assertTrue(view.isSelected(row));
        ItemStackHandler none = filter.edit(restored, revision, -1, Operation.DESELECT_ALL);
        assertSame(none, filter.edit(none, revision, -1, Operation.DESELECT_ALL));
        assertStack(none, 0, hidden);
        assertEquals(filter.view(compact(hidden), false), filter.view(none, false));
    }

    @Test
    public void exportUsesFullStableMetaOrderAndExpandsSelectedStoneVariants() {
        ItemStackHandler selected = compact(hidden, granite);
        View view = filter.view(selected, true);
        assertSame(small, view.rows.get(1));
        assertFalse(view.isSelected(1));
        assertTrue(view.isSelected(2));
        assertTrue(view.isSelected(3));

        ItemStackHandler exported = filter.copySelection(selected);
        assertArrayEquals(new ItemId[] { granite, stone, tin, small }, ores);
        assertEquals(ores.length, exported.getSlots());
        assertNull(exported.getStackInSlot(0));
        assertStack(exported, 1, stone);
        assertNull(exported.getStackInSlot(2));
        assertStack(exported, 3, granite);
        assertEquals(2, selected.getSlots());
        assertStack(selected, 0, hidden);

        NBTTagCompound stick = ExFilterData.copy("Moon", exported.serializeNBT(), true);
        assertSlots(stick.getCompoundTag("selected"), ores.length, 1, 3);
        assertSlots(ExFilterData.readSelection(stick, "Moon", null), 2, 0, 1);
    }

    /** 贫矿只在 EX 的矿表中。普通矿机按共用矿表的行显示，贫矿不能挤占这些槽位。 */
    @Test
    public void exportKeepsOrdinaryMinerSlotsAndPutsPoorOresAfterThem() {
        ItemId[] shared = { stone, granite, tin };
        ExVoidMinerFilter ex = new ExVoidMinerFilter(
            1,
            ores,
            shared,
            stack -> stack.getTagCompound()
                .getString("group"),
            item -> item == small.item() ? 1 : 2);
        ItemStackHandler exported = ex.copySelection(compact(granite, small));
        assertEquals(ores.length, exported.getSlots());
        assertNull(exported.getStackInSlot(0));
        assertStack(exported, 1, stone);
        assertStack(exported, 2, granite);
        assertStack(exported, 3, small);

        View view = ex.view(ex.pasteSelection(compact(tin), compactCopy(exported)), false);
        assertFalse(view.isSelected(0));
        for (int row = 1; row < ores.length; row++) assertTrue(view.isSelected(row));
    }

    /** 与读取数据棒时相同，只保留非空槽。 */
    private static ItemStackHandler compactCopy(ItemStackHandler source) {
        List<ItemStack> stacks = new ArrayList<>();
        for (int i = 0; i < source.getSlots(); i++) {
            if (source.getStackInSlot(i) != null) stacks.add(source.getStackInSlot(i));
        }
        return new ItemStackHandler(stacks);
    }

    @Test
    public void oldCompactAndExpandedSticksBothPasteOneRepresentativeAndKeepHiddenMarks() {
        ItemStackHandler selected = compact(tin, hidden);
        ItemStackHandler legacy = compact(granite);
        NBTTagCompound oldStick = ExFilterData.copy("Moon", legacy.serializeNBT(), false);
        assertSlots(ExFilterData.readSelection(oldStick, "Moon", null), 1, 0);
        ItemStackHandler expanded = compact(stone, granite);
        for (ItemStackHandler incoming : new ItemStackHandler[] { legacy, expanded }) {
            ItemStackHandler pasted = filter.pasteSelection(selected, incoming);
            assertEquals(2, pasted.getSlots());
            assertStack(pasted, 0, stone);
            assertStack(pasted, 1, hidden);
        }
    }

    @Test
    public void hiddenOnlySelectionCannotOverwriteStickOrCurrentFilter() {
        ItemStackHandler foreign = compact(hidden);
        ItemStackHandler exported = filter.copySelection(foreign);
        assertEquals(ores.length, exported.getSlots());
        assertNull(ExFilterData.copy("Moon", exported.serializeNBT(), false));
        assertNull(filter.pasteSelection(compact(stone), foreign));
    }
}
