package com.jdz.vmd.common.tileentities;

import static net.minecraftforge.common.util.Constants.NBT.TAG_COMPOUND;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ObjectIntIdentityMap;
import net.minecraft.util.RegistryNamespaced;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.cleanroommc.modularui.utils.item.ItemStackHandler;
import com.jdz.vmd.common.tileentities.ExVoidMinerFilter.Operation;
import com.jdz.vmd.common.tileentities.ExVoidMinerFilter.View;

import bwcrossmod.galacticgreg.MTEVoidMinerBase;
import cpw.mods.fml.relauncher.ReflectionHelper;
import gregtech.api.util.GTUtility.ItemId;

/** 只替代游戏启动时注册的矿物分组和物品编号，实际执行 EX 索引、MUI 序列化、反序列化和数据棒读写。 */
public class ExVoidMinerFilterExportTest {

    /** Item 编号表的字段名。测试在反混淆环境运行。 */
    private static final String ITEM_IDS = "underlyingIntegerMap";

    private final ItemId stone = ore(7, "copper");
    private final ItemId small = ore(7, "smallCopper");
    private final ItemId granite = ore(9, "copper");
    private final ItemId tin = ore(2, "tin");
    private final ItemId hidden = ore(15, "otherDimension");
    private final ItemId[] ores = { granite, stone, tin, small };
    /** 共用矿表与 EX 相同，没有 EX 独有条目。含贫矿的情形见 {@link #withSharedTable}。 */
    private final ExVoidMinerFilter filter = new ExVoidMinerFilter(
        1,
        ores,
        ores,
        stack -> stack.getTagCompound()
            .getString("group"),
        item -> item == small.item() ? 1 : 2);

    private ObjectIntIdentityMap gameItemIds;

    /** 读棒要按编号找回物品。测试期间换上只含测试物品的编号表，不写入游戏的注册表。 */
    @Before
    public void useTestItemIds() {
        gameItemIds = ReflectionHelper.getPrivateValue(RegistryNamespaced.class, Item.itemRegistry, ITEM_IDS);
        ObjectIntIdentityMap testItemIds = new ObjectIntIdentityMap();
        int id = 1;
        for (ItemId ore : new ItemId[] { stone, small, granite, tin, hidden }) {
            testItemIds.func_148746_a(ore.item(), id++);
        }
        ReflectionHelper.setPrivateValue(RegistryNamespaced.class, Item.itemRegistry, testItemIds, ITEM_IDS);
    }

    @After
    public void restoreGameItemIds() {
        ReflectionHelper.setPrivateValue(RegistryNamespaced.class, Item.itemRegistry, gameItemIds, ITEM_IDS);
    }

    /** 每个矿物用独立的物品，不注册到游戏。 */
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

        NBTTagCompound stick = ExFilterData.copy("Moon", exported.serializeNBT(), true, false);
        assertSlots(stick.getCompoundTag("selected"), ores.length, 1, 3);
        assertSlots(ExFilterData.readSelection(stick, "Moon", null), 2, 0, 1);
    }

    /** 普通矿机的矿表只有普通矿，贫矿 small 是 EX 独有条目。 */
    private ExVoidMinerFilter withSharedTable() {
        return new ExVoidMinerFilter(
            1,
            ores,
            new ItemId[] { stone, granite, tin },
            stack -> stack.getTagCompound()
                .getString("group"),
            item -> item == small.item() ? 1 : 2);
    }

    /** 走一遍 EX 复制、写棒、读棒和反序列化，返回粘贴时实际收到的容器。 */
    private static ItemStackHandler throughStick(ExVoidMinerFilter ex, ItemStackHandler source, String type) {
        NBTTagCompound stick = ExFilterData.copy(
            "Moon",
            ex.copySelection(source)
                .serializeNBT(),
            false,
            ex.selectsExclusive(source));
        assertEquals(type, stick.getString("type"));
        NBTTagCompound selection = ExFilterData.readSelection(stick, "Moon", null);
        assertNotNull(selection);
        ItemStackHandler incoming = new ItemStackHandler();
        incoming.deserializeNBT(selection);
        return incoming;
    }

    /** 读出的容器粘贴到空面板后，勾选应与复制前完全一致。 */
    private static void assertExRoundTrip(ExVoidMinerFilter ex, ItemStackHandler source, String type) {
        ItemStackHandler pasted = ex.pasteSelection(new ItemStackHandler(0), throughStick(ex, source, type));
        assertNotNull(pasted);
        assertEquals(ex.view(source, false), ex.view(pasted, false));
    }

    /** 只勾普通矿：槽数和行序与普通矿机一致，类型仍是 voidMiner。 */
    @Test
    public void ordinaryOnlyExportMatchesTheOrdinaryMinerTable() {
        ExVoidMinerFilter ex = withSharedTable();
        ItemStackHandler source = compact(hidden, granite);
        assertFalse(ex.selectsExclusive(source));
        ItemStackHandler exported = ex.copySelection(source);
        assertEquals(3, exported.getSlots());
        assertNull(exported.getStackInSlot(0));
        assertStack(exported, 1, stone);
        assertStack(exported, 2, granite);
        assertExRoundTrip(ex, source, MTEVoidMinerBase.COPIED_DATA_IDENTIFIER);
    }

    /** 只勾贫矿：普通矿机面板看不到，写成 EX 专属类型，EX 之间不丢勾选。 */
    @Test
    public void poorOnlyExportIsExclusiveAndSurvivesExRoundTrip() {
        ExVoidMinerFilter ex = withSharedTable();
        ItemStackHandler source = compact(small);
        assertTrue(ex.selectsExclusive(source));
        ItemStackHandler exported = ex.copySelection(source);
        assertEquals(ores.length, exported.getSlots());
        for (int slot = 0; slot < 3; slot++) assertNull(exported.getStackInSlot(slot));
        assertStack(exported, 3, small);
        assertExRoundTrip(ex, source, ExFilterData.EX_DATA_IDENTIFIER);
    }

    /** 混选：普通矿仍在原槽位，贫矿排在其后，同样写成 EX 专属类型。 */
    @Test
    public void mixedExportIsExclusiveAndPutsPoorOresAfterOrdinarySlots() {
        ExVoidMinerFilter ex = withSharedTable();
        ItemStackHandler source = compact(granite, small);
        assertTrue(ex.selectsExclusive(source));
        ItemStackHandler exported = ex.copySelection(source);
        assertEquals(ores.length, exported.getSlots());
        assertNull(exported.getStackInSlot(0));
        assertStack(exported, 1, stone);
        assertStack(exported, 2, granite);
        assertStack(exported, 3, small);
        assertExRoundTrip(ex, source, ExFilterData.EX_DATA_IDENTIFIER);

        ItemStackHandler incoming = throughStick(ex, source, ExFilterData.EX_DATA_IDENTIFIER);
        View view = ex.view(ex.pasteSelection(compact(tin), incoming), false);
        assertFalse(view.isSelected(0));
        for (int row = 1; row < ores.length; row++) assertTrue(view.isSelected(row));
    }

    /** 其他维度留下的贫矿勾选不在当前矿表中，不影响当前维度的导出类型。 */
    @Test
    public void hiddenMarksDoNotMakeTheExportExclusive() {
        ExVoidMinerFilter ex = withSharedTable();
        assertFalse(ex.selectsExclusive(compact(hidden)));
        assertFalse(ex.selectsExclusive(compact(hidden, tin)));
    }

    @Test
    public void oldCompactAndExpandedSticksBothPasteOneRepresentativeAndKeepHiddenMarks() {
        ItemStackHandler selected = compact(tin, hidden);
        ItemStackHandler legacy = compact(granite);
        NBTTagCompound oldStick = ExFilterData.copy("Moon", legacy.serializeNBT(), false, false);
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
        assertNull(ExFilterData.copy("Moon", exported.serializeNBT(), false, false));
        assertNull(filter.pasteSelection(compact(stone), foreign));
    }
}
