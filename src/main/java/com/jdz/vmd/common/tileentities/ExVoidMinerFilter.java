package com.jdz.vmd.common.tileentities;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.ToIntFunction;

import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.OreDictionary;

import com.cleanroommc.modularui.utils.item.ItemStackHandler;
import com.github.bsideup.jabel.Desugar;

import gregtech.api.interfaces.IOreMaterial;
import gregtech.api.util.GTUtility.ItemId;
import gregtech.common.ores.OreInfo;
import gregtech.common.ores.OreManager;

/** 一张矿表的过滤索引。勾选仍存在 GT 的 selected 里，这里只负责匹配和编辑。 */
public final class ExVoidMinerFilter {

    /** 面板可以请求的操作。不针对某一行时，行号为 -1。 */
    public enum Operation {

        SELECT,
        DESELECT,
        SELECT_ALL,
        DESELECT_ALL,
        WHITELIST,
        BLACKLIST,
        // 序号会随网络包发送，新操作只能加在最后。
        TOGGLE,
        TOGGLE_MODE;

        /** 是否只切换黑白名单。 */
        public boolean isMode() {
            return this == WHITELIST || this == BLACKLIST || this == TOGGLE_MODE;
        }
    }

    /** 发给面板的只读状态。 */
    public static final class View {

        /** 收到服务端数据之前使用。 */
        public static final View EMPTY = new View(0, Collections.emptyList(), new BitSet(), false);

        /** 矿表版本号，发送操作时要带上。 */
        public final long revision;
        /** 矿石列表，行号只在同一个版本内有效。 */
        public final List<ItemId> rows;
        public final boolean blacklist;
        /** 已勾选的行。 */
        private final BitSet selected;

        private View(long revision, List<ItemId> rows, BitSet selected, boolean blacklist) {
            this.revision = revision;
            this.rows = rows;
            this.selected = selected;
            this.blacklist = blacklist;
        }

        /** 由客户端收到的数据创建。 */
        public static View received(long revision, List<ItemId> rows, BitSet selected, boolean blacklist) {
            return new View(
                revision,
                Collections.unmodifiableList(new ArrayList<>(rows)),
                (BitSet) selected.clone(),
                blacklist);
        }

        public boolean isSelected(int row) {
            return selected.get(row);
        }

        /** 这一行的矿石会不会保留。一个都没勾时全部保留。 */
        public boolean keepsRow(int row) {
            return keepsSelection(selected.isEmpty(), blacklist, isSelected(row));
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof View)) return false;
            View view = (View) other;
            return revision == view.revision && blacklist == view.blacklist
                && selected.equals(view.selected)
                && rows.equals(view.rows);
        }

        @Override
        public int hashCode() {
            return Objects.hash(revision, rows, selected, blacklist);
        }
    }

    /** 矿表版本号，换表后不同。 */
    private final long revision;
    /** 矿石列表，不同石头的同种矿石各占一行。 */
    private final List<ItemId> rows;
    /** 每行在数据棒里的槽号。普通矿石与普通矿机的槽号一致，贫矿排在后面。 */
    private final int[] stickSlots;
    /** 普通矿机的槽位数，槽号不小于它的就是贫矿。 */
    private final int sharedSize;
    /** 含贫矿时数据棒的槽位数。 */
    private final int stickSize;
    /** 取得矿石的分组，同种矿石不分石头。 */
    private final Function<ItemStack, ?> materialGroup;
    /** 每行的分组。认不出矿物的物品自成一组。 */
    private final List<Object> rowKeys;
    /** 每组取一个物品作代表。 */
    private final Map<Object, ItemId> representatives;

    /** cachedView 对应的勾选，用来判断缓存是否过期。 */
    private Set<ItemId> cachedMarks;
    private View cachedView;

    /** sharedOres 是普通矿机的矿表，只用来确定数据棒的槽号。 */
    public ExVoidMinerFilter(long revision, ItemId[] ores, ItemId[] sharedOres) {
        this(revision, ores, sharedOres, ExVoidMinerFilter::materialKey, Item::getIdFromItem);
    }

    /** 供测试替换矿物识别和物品编号。 */
    ExVoidMinerFilter(long revision, ItemId[] ores, ItemId[] sharedOres, Function<ItemStack, ?> materialGroup,
        ToIntFunction<Item> itemId) {
        this.revision = revision;
        this.materialGroup = materialGroup;
        List<ItemId> ordered = new ArrayList<>();
        if (ores != null) ordered.addAll(Arrays.asList(ores));
        ordered.sort(Comparator.comparingInt(ItemId::metaData));
        List<ItemId> shared = new ArrayList<>();
        if (sharedOres != null) shared.addAll(Arrays.asList(sharedOres));
        shared.sort(Comparator.comparingInt(ItemId::metaData));
        Map<ItemId, Integer> slots = new HashMap<>();
        for (ItemId ore : shared) slots.putIfAbsent(ore, slots.size());
        sharedSize = slots.size();
        for (ItemId ore : ordered) slots.putIfAbsent(ore, slots.size());
        stickSize = slots.size();
        ordered.sort(
            Comparator.comparingInt(ItemId::metaData)
                .thenComparingInt(ore -> itemId.applyAsInt(ore.item())));
        rows = Collections.unmodifiableList(ordered);
        stickSlots = new int[rows.size()];
        rowKeys = new ArrayList<>(rows.size());
        representatives = new LinkedHashMap<>();
        for (int row = 0; row < rows.size(); row++) {
            ItemId ore = rows.get(row);
            stickSlots[row] = slots.get(ore);
            Object key = selectionKey(ore.getItemStack());
            rowKeys.add(key);
            representatives.putIfAbsent(key, ore);
        }
    }

    /** 版本号和行号是否有效。 */
    public boolean accepts(long revision, int row, Operation operation) {
        if (this.revision != revision || operation == null) return false;
        if (operation == Operation.SELECT || operation == Operation.DESELECT || operation == Operation.TOGGLE) {
            return row >= 0 && row < rows.size();
        }
        return row == -1;
    }

    /** 返回新的黑白名单模式。 */
    public boolean editMode(boolean blacklist, long revision, int row, Operation operation) {
        if (!accepts(revision, row, operation) || !operation.isMode()) return blacklist;
        return operation == Operation.TOGGLE_MODE ? !blacklist : operation == Operation.BLACKLIST;
    }

    public long revision() {
        return revision;
    }

    /** 当前矿表中已勾选的分组。其他维度的勾选不在内，但仍留在 selected 里。 */
    Set<ItemId> effectiveSelectionKeys(ItemStackHandler selected) {
        Set<ItemId> active = new HashSet<>();
        for (int slot = 0; slot < selected.getSlots(); slot++) {
            ItemStack stack = selected.getStackInSlot(slot);
            if (stack == null) continue;
            ItemId representative = representatives.get(selectionKey(stack));
            if (representative != null) active.add(representative);
        }
        return active;
    }

    /** 同组的矿石一起算勾选。 */
    private boolean isRowSelected(Set<ItemId> active, int row) {
        return active.contains(representatives.get(rowKeys.get(row)));
    }

    /** 是否勾选了贫矿。普通矿机看不到贫矿，不能接受这样的数据棒。 */
    boolean selectsExclusive(ItemStackHandler selected) {
        return selectsExclusive(effectiveSelectionKeys(selected));
    }

    private boolean selectsExclusive(Set<ItemId> active) {
        for (int row = 0; row < rows.size(); row++) {
            if (stickSlots[row] >= sharedSize && isRowSelected(active, row)) return true;
        }
        return false;
    }

    /** 生成写入数据棒的勾选。没有贫矿时，槽位与普通矿机完全一致。 */
    ItemStackHandler copySelection(ItemStackHandler selected) {
        Set<ItemId> active = effectiveSelectionKeys(selected);
        ItemStackHandler result = new ItemStackHandler(selectsExclusive(active) ? stickSize : sharedSize);
        for (int row = 0; row < rows.size(); row++) {
            if (isRowSelected(active, row)) {
                result.setStackInSlot(
                    stickSlots[row],
                    rows.get(row)
                        .getItemStack());
            }
        }
        return result;
    }

    /** 用数据棒的勾选替换当前矿表的，保留其他维度的。数据无效或没有一项匹配时返回 null。 */
    ItemStackHandler pasteSelection(ItemStackHandler selected, ItemStackHandler incoming) {
        for (int i = 0; i < incoming.getSlots(); i++) {
            if (incoming.getStackInSlot(i) == null) return null;
        }
        Set<ItemId> active = effectiveSelectionKeys(incoming);
        if (active.isEmpty()) return null;
        List<ItemStack> stacks = new ArrayList<>(active.size());
        for (ItemId ore : representatives.values()) {
            if (active.contains(ore)) stacks.add(ore.getItemStack());
        }
        for (int i = 0; i < selected.getSlots(); i++) {
            ItemStack stack = selected.getStackInSlot(i);
            if (stack != null && !representatives.containsKey(selectionKey(stack))) stacks.add(stack);
        }
        return new ItemStackHandler(stacks);
    }

    /** 生成面板状态，没有变化时返回缓存。 */
    public View view(ItemStackHandler selected, boolean blacklist) {
        Set<ItemId> marked = effectiveSelectionKeys(selected);
        if (cachedView != null && cachedView.blacklist == blacklist && marked.equals(cachedMarks)) return cachedView;
        BitSet selectedRows = new BitSet(rows.size());
        for (int row = 0; row < rows.size(); row++) {
            if (isRowSelected(marked, row)) selectedRows.set(row);
        }
        cachedMarks = marked;
        cachedView = new View(revision, rows, selectedRows, blacklist);
        return cachedView;
    }

    /** 执行一次勾选操作，不影响其他维度的勾选。没有变化时返回原对象。 */
    public ItemStackHandler edit(ItemStackHandler selected, long revision, int row, Operation operation) {
        if (!accepts(revision, row, operation) || operation.isMode()) return selected;
        List<ItemStack> stacks = new ArrayList<>(selected.getSlots());
        for (int slot = 0; slot < selected.getSlots(); slot++) {
            stacks.add(selected.getStackInSlot(slot));
        }
        boolean changed;
        switch (operation) {
            case TOGGLE:
                // 已勾选就移除整组，包括旧存档里重复的。没有勾选就加上这一行。
                Object key = rowKeys.get(row);
                changed = removeSelections(stacks, Collections.singleton(key));
                if (!changed) changed = addSelections(stacks, Collections.singletonMap(key, rows.get(row)));
                break;
            case SELECT:
                changed = addSelections(stacks, Collections.singletonMap(rowKeys.get(row), rows.get(row)));
                break;
            case DESELECT:
                changed = removeSelections(stacks, Collections.singleton(rowKeys.get(row)));
                break;
            case SELECT_ALL:
                changed = addSelections(stacks, representatives);
                break;
            case DESELECT_ALL:
                changed = removeSelections(stacks, representatives.keySet());
                break;
            default:
                return selected;
        }
        return changed ? new ItemStackHandler(stacks) : selected;
    }

    private boolean removeSelections(List<ItemStack> stacks, Set<Object> keys) {
        boolean changed = false;
        for (int slot = 0; slot < stacks.size(); slot++) {
            ItemStack stack = stacks.get(slot);
            if (stack != null && keys.contains(selectionKey(stack))) {
                stacks.set(slot, null);
                changed = true;
            }
        }
        return changed;
    }

    /** 优先填入空槽。 */
    private boolean addSelections(List<ItemStack> stacks, Map<Object, ItemId> additions) {
        Set<Object> savedKeys = new HashSet<>();
        for (ItemStack stack : stacks) {
            if (stack != null) savedKeys.add(selectionKey(stack));
        }
        boolean changed = false;
        int slot = 0;
        for (Map.Entry<Object, ItemId> addition : additions.entrySet()) {
            if (!savedKeys.add(addition.getKey())) continue;
            while (slot < stacks.size() && stacks.get(slot) != null) slot++;
            ItemStack stack = addition.getValue()
                .getItemStack();
            if (slot == stacks.size()) stacks.add(stack);
            else stacks.set(slot, stack);
            slot++;
            changed = true;
        }
        return changed;
    }

    /** 一个都没勾时全部保留，否则按黑白名单判断。 */
    static boolean keepsByKeys(Collection<?> selectionKeys, boolean blacklist, Object outputKey) {
        return keepsSelection(selectionKeys.isEmpty(), blacklist, selectionKeys.contains(outputKey));
    }

    private static boolean keepsSelection(boolean empty, boolean blacklist, boolean selected) {
        return empty || selected != blacklist;
    }

    /** 产出的矿石是否保留。 */
    boolean keepsOutput(Set<ItemId> selections, boolean blacklist, ItemStack output) {
        return keepsByKeys(selections, blacklist, representatives.get(selectionKey(output)));
    }

    /** 认不出矿物时，按物品、元数据和 NBT 区分。 */
    private Object selectionKey(ItemStack stack) {
        Object key = materialGroup.apply(stack);
        return key == null ? ItemId.createNoCopy(stack) : key;
    }

    /** 取得矿物和大小，认不出时为 null。 */
    private static MaterialKey materialKey(ItemStack stack) {
        if (Items.feather.getDamage(stack) == OreDictionary.WILDCARD_VALUE) return null;
        try (OreInfo<?> info = OreManager.getOreInfo(stack)) {
            return info == null || info.material == null ? null : new MaterialKey(info.material, info.isSmall);
        }
    }

    /** 矿石分组：同种矿物，普通矿石和贫矿分开，不分石头。 */
    @Desugar
    private record MaterialKey(IOreMaterial material, boolean small) {}
}
