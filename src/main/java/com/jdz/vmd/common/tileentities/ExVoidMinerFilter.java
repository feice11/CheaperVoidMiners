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

/** Indexes one effective EX ore table. GT's persisted stacks remain the only stored selection. */
public final class ExVoidMinerFilter {

    /** Supported requests; the wire protocol validates the operation and uses -1 for non-row requests. */
    public enum Operation {

        SELECT,
        DESELECT,
        SELECT_ALL,
        DESELECT_ALL,
        WHITELIST,
        BLACKLIST,
        // 操作序号随请求传输，新增操作只能追加，保留原有显式设置的语义。
        TOGGLE,
        TOGGLE_MODE;

        /** 模式操作不编辑物品槽位。 */
        public boolean isMode() {
            return this == WHITELIST || this == BLACKLIST || this == TOGGLE_MODE;
        }
    }

    /** Read-only panel state. Row order, revision and marks travel together, never as a writable inventory. */
    public static final class View {

        /** The initial client state, before the server sends the first view. */
        public static final View EMPTY = new View(0, Collections.emptyList(), new BitSet(), false);

        /** The ore table revision to send back with actions based on these rows. */
        public final long revision;
        /** The server's ordered ore identities; their indices are only valid at this revision. */
        public final List<ItemId> rows;
        /** The current GT whitelist/blacklist mode. */
        public final boolean blacklist;
        /** Selected row positions; keep this owned by the read-only view. */
        private final BitSet selected;

        private View(long revision, List<ItemId> rows, BitSet selected, boolean blacklist) {
            this.revision = revision;
            this.rows = rows;
            this.selected = selected;
            this.blacklist = blacklist;
        }

        /** Builds a received view without trusting its data as a source of server selections. */
        public static View received(long revision, List<ItemId> rows, BitSet selected, boolean blacklist) {
            return new View(
                revision,
                Collections.unmodifiableList(new ArrayList<>(rows)),
                (BitSet) selected.clone(),
                blacklist);
        }

        /** Reports selection for one display row, independent of the GT handler's slot numbers. */
        public boolean isSelected(int row) {
            return selected.get(row);
        }

        /** 提示使用最新整表的有效勾选状态；空白名单和空黑名单一样放行。 */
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

    /** Stable for this resolved table, changes when the server resolves a different override or table. */
    private final long revision;
    /** Stable order for the GUI, including separate regular/small/stone variants. */
    private final List<ItemId> rows;
    /** EX 行到普通机槽号的映射。普通机只按 meta 稳定排序，同 meta 时沿用原矿表顺序；没有的贫矿排在其后。 */
    private final int[] stickSlots;
    /** 普通机的槽位总数。槽号不小于它的行是 EX 独有条目。 */
    private final int sharedSize;
    /** 含 EX 独有条目时数据棒的槽位总数。 */
    private final int stickSize;
    /** 建表和匹配堆栈共用同一套分组规则，确保围岩变体指向同一个勾选。 */
    private final Function<ItemStack, ?> materialGroup;
    /** Material and ore size when known, exact GT item identity otherwise; one key per row. */
    private final List<Object> rowKeys;
    /** One representative stack per available identity, used for bulk selection. */
    private final Map<Object, ItemId> representatives;

    /** 以矿表内的稳定代表项缓存当前勾选，外部 GUI 原地更新 selected 时也能识别变化。 */
    private Set<ItemId> cachedMarks;
    private View cachedView;

    /** Creates the revision's ordered rows and material/size groups from GT's actual merged distribution. */
    public ExVoidMinerFilter(long revision, ItemId[] ores, ItemId[] sharedOres) {
        this(revision, ores, sharedOres, ExVoidMinerFilter::materialKey, Item::getIdFromItem);
    }

    /** 将矿物识别和物品注册号查询与行索引分开，普通机槽号不受 EX 的同 meta 排序影响。 */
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

    /** Checks availability of the requested revision and row before any request may mutate GT state. */
    public boolean accepts(long revision, int row, Operation operation) {
        if (this.revision != revision || operation == null) return false;
        if (operation == Operation.SELECT || operation == Operation.DESELECT || operation == Operation.TOGGLE) {
            return row >= 0 && row < rows.size();
        }
        return row == -1;
    }

    /** 按收到请求时的服务端模式切换，不依赖上次发给客户端的快照。 */
    public boolean editMode(boolean blacklist, long revision, int row, Operation operation) {
        if (!accepts(revision, row, operation) || !operation.isMode()) return blacklist;
        return operation == Operation.TOGGLE_MODE ? !blacklist : operation == Operation.BLACKLIST;
    }

    /** 面板操作必须引用建立索引时的矿表版本。 */
    public long revision() {
        return revision;
    }

    /** 仅投影当前维度 GUI 中可见的勾选；存档中其他维度的勾选仍然保留。 */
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

    /** 面板和数据棒都按行展开代表项，避免仅导出同组围岩中的一项。 */
    private boolean isRowSelected(Set<ItemId> active, int row) {
        return active.contains(representatives.get(rowKeys.get(row)));
    }

    /** 当前有效勾选是否含普通机矿表没有的条目（贫矿），混选也算。普通机面板看不到它们，不能接受这样的数据棒。 */
    boolean selectsExclusive(ItemStackHandler selected) {
        return selectsExclusive(effectiveSelectionKeys(selected));
    }

    private boolean selectsExclusive(Set<ItemId> active) {
        for (int row = 0; row < rows.size(); row++) {
            if (stickSlots[row] >= sharedSize && isRowSelected(active, row)) return true;
        }
        return false;
    }

    /** 普通机按槽显示、按具体堆栈过滤；只勾普通矿时槽数与普通机一致，不导出其他维度的勾选。 */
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

    /** 在独立容器中替换本表勾选。损坏的堆栈或与整表无交集的数据棒不得清空原选择。 */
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

    /** Computes all display marks from the same table and the current shared GT selection. */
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

    /** Applies a validated selection action while preserving unavailable entries and the GT handler's NBT shape. */
    public ItemStackHandler edit(ItemStackHandler selected, long revision, int row, Operation operation) {
        if (!accepts(revision, row, operation) || operation.isMode()) return selected;
        List<ItemStack> stacks = new ArrayList<>(selected.getSlots());
        for (int slot = 0; slot < selected.getSlots(); slot++) {
            stacks.add(selected.getStackInSlot(slot));
        }
        boolean changed;
        switch (operation) {
            case TOGGLE:
                // 直接对当前槽位操作：已选则移除整组围岩（含旧档重复项），未选才添加所点行。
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

    /** Removes only the requested identities, including duplicate slots from older saves. */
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

    /** Adds canonical server-side representatives to free slots, growing without clearing saved stacks. */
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

    /** GUI 无有效勾选时全部放行；有勾选时只按当前黑白名单模式判定。 */
    static boolean keepsByKeys(Collection<?> selectionKeys, boolean blacklist, Object outputKey) {
        return keepsSelection(selectionKeys.isEmpty(), blacklist, selectionKeys.contains(outputKey));
    }

    /** 交付与客户端提示共用同一判定。 */
    private static boolean keepsSelection(boolean empty, boolean blacklist, boolean selected) {
        return empty || selected != blacklist;
    }

    /** 以与面板相同的代表项过滤产物，普通矿与小矿各自分组。 */
    boolean keepsOutput(Set<ItemId> selections, boolean blacklist, ItemStack output) {
        return keepsByKeys(selections, blacklist, representatives.get(selectionKey(output)));
    }

    /** Unresolved stacks match exact item, metadata and NBT, without considering stack size. */
    private Object selectionKey(ItemStack stack) {
        Object key = materialGroup.apply(stack);
        return key == null ? ItemId.createNoCopy(stack) : key;
    }

    /** Reads concrete ore identities without retaining the pooled info or its stone type. */
    private static MaterialKey materialKey(ItemStack stack) {
        if (Items.feather.getDamage(stack) == OreDictionary.WILDCARD_VALUE) return null;
        try (OreInfo<?> info = OreManager.getOreInfo(stack)) {
            return info == null || info.material == null ? null : new MaterialKey(info.material, info.isSmall);
        }
    }

    /** Shared identity for a material's regular or small/poor ore, independent of surrounding stone. */
    @Desugar
    private record MaterialKey(IOreMaterial material, boolean small) {}
}
