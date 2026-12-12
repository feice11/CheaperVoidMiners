package com.jdz.vmd.common.gui;

import java.io.IOException;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.drawable.ItemDrawable;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.RichTooltip;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.utils.Color;
import com.cleanroommc.modularui.value.BoolValue;
import com.cleanroommc.modularui.value.StringValue;
import com.cleanroommc.modularui.value.sync.IDynamicSyncNotifiable;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.SyncHandler;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.DynamicSyncedWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.ToggleButton;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.jdz.vmd.api.IVoidMinerOverride;
import com.jdz.vmd.common.tileentities.ExVoidMinerFilter.Operation;
import com.jdz.vmd.common.tileentities.ExVoidMinerFilter.View;

import gregtech.api.modularui2.GTGuiTextures;
import gregtech.api.util.GTUtility.ItemId;

/** EX 内容挂进 GT 既有过滤弹窗：矿表变化时仅重建客户端矿石网格。 */
public final class ExVoidMinerFilterPanel {

    /** 在 GT 子面板中注册一次且固定，不随行数变化。 */
    private static final String SYNC_KEY = "vmd$exFilter";
    private static final int SYNC_ID = 0;
    /** 对齐 GT 的十列网格，同屏最多显示八行。 */
    private static final int COLUMNS = 10;
    private static final int VISIBLE_ROWS = 8;
    private static final int CELL_SIZE = 18;

    private ExVoidMinerFilterPanel() {}

    /** 构建共享面板骨架：服务端不构建矿石控件，也不读客户端显示名。 */
    public static ModularPanel create(PanelSyncManager syncManager, IVoidMinerOverride miner) {
        StringValue search = new StringValue("");
        FilterSync sync = new FilterSync(miner, search);
        syncManager.syncValue(SYNC_KEY, SYNC_ID, sync);
        return new ModularPanel("gt:vm:filter").child(ButtonWidget.panelCloseButton())
            .child(
                Flow.column()
                    .child(
                        IKey.lang("GT5U.gui.text.vm.title")
                            .asWidget())
                    .child(
                        Flow.row()
                            .child(
                                new DynamicSyncedWidget<>().syncHandler(SYNC_KEY, SYNC_ID)
                                    .initialChild(createGridMessage("vmd.gui.filter.loading"))
                                    .onUpdateListener(widget -> {
                                        // MUI 在 onOpen 期间（面板标记打开前）也会调 onUpdate。
                                        if (widget.getPanel()
                                            .isOpen()) {
                                            widget.getDynamicSyncHandler();
                                            sync.updateClientGrid();
                                        }
                                    })
                                    .coverChildren())
                            .child(createControls(sync))
                            .childPadding(3)
                            .crossAxisAlignment(Alignment.CrossAxis.START)
                            .coverChildren())
                    .child(
                        new TextFieldWidget().value(search)
                            .hintText(StatCollector.translateToLocal("GT5U.gui.text.vm.searchhint"))
                            .autoUpdateOnChange(true)
                            .anchorLeft(0)
                            .width(100))
                    .childPadding(3)
                    .margin(8)
                    .coverChildren())
            .coverChildren();
    }

    /** 加载/空表提示与真实矿石网格同宽。 */
    private static IWidget createGridMessage(String key) {
        return IKey.lang(key)
            .color(Color.WHITE.main)
            .asWidget()
            .width(CELL_SIZE * COLUMNS);
    }

    /** 空表提示或按指定 revision 构建行，不新增任何同步注册。 */
    private static IWidget createOreGrid(FilterSync sync, StringValue search, View table) {
        if (table.rows.isEmpty()) return createGridMessage("vmd.gui.filter.no_ores");
        int rowCount = (table.rows.size() + COLUMNS - 1) / COLUMNS;
        return new ListWidget<>().child(
            Flow.row()
                .children(table.rows.size(), row -> createOreButton(sync, search, table, row))
                .wrap()
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .width(CELL_SIZE * COLUMNS)
                .coverChildrenHeight()
                .collapseDisabledChild())
            .coverChildrenWidth()
            .height(CELL_SIZE * Math.min(rowCount, VISIBLE_ROWS));
    }

    /** 快照只用于显示。回包前多次点击会给 setter 相同的值，但每次都必须发送一次切换。 */
    static BoolValue.Dynamic toggle(Supplier<View> view, int row, Consumer<Operation> request) {
        if (row == -1) {
            return new BoolValue.Dynamic(() -> view.get().blacklist, ignored -> request.accept(Operation.TOGGLE_MODE));
        }
        return new BoolValue.Dynamic(
            () -> view.get()
                .isSelected(row),
            ignored -> request.accept(Operation.TOGGLE));
    }

    /** 捕获该行的表 revision：控件永远不会把行号重绑到别的表。 */
    private static ToggleButton createOreButton(FilterSync sync, StringValue search, View table, int row) {
        ItemStack stack = table.rows.get(row)
            .getItemStack();
        String oreName = stack.getDisplayName()
            .toLowerCase(Locale.ROOT);
        return new ToggleButton()
            .value(toggle(() -> sync.view, row, action -> sync.request(table.revision, row, action)))
            .overlay(
                new ItemDrawable(stack).asIcon()
                    .size(16))
            .background(true, GTGuiTextures.BUTTON_STANDARD_PRESSED.withColorOverride(Color.GREY.main))
            .background(false, GTGuiTextures.BUTTON_STANDARD)
            .tooltipBuilder(false, tooltip -> describeOre(tooltip, stack, sync.view.keepsRow(row)))
            .tooltipBuilder(true, tooltip -> describeOre(tooltip, stack, sync.view.keepsRow(row)))
            .setEnabledIf(
                widget -> oreName.contains(
                    search.getStringValue()
                        .toLowerCase(Locale.ROOT)));
    }

    /** 保留 GT 的虚空/不虚空物品提示，按最近收到的模式显示。 */
    private static void describeOre(RichTooltip tooltip, ItemStack stack, boolean keep) {
        tooltip.addFromItem(stack);
        tooltip.addLine(
            StatCollector.translateToLocal(keep ? "GT5U.gui.button.vm.tt.novoid" : "GT5U.gui.button.vm.tt.void"));
        tooltip.setAutoUpdate(true);
    }

    /** 复用 GT 既有的模式与批量按钮：唯一副作用是发送动作请求。 */
    private static Flow createControls(FilterSync sync) {
        return Flow.column()
            .child(
                new ToggleButton()
                    .value(toggle(() -> sync.view, -1, action -> sync.request(sync.view.revision, -1, action)))
                    .tooltip(
                        false,
                        tooltip -> tooltip.add(StatCollector.translateToLocal("GT5U.gui.button.vm.whitelist")))
                    .tooltip(
                        true,
                        tooltip -> tooltip.add(StatCollector.translateToLocal("GT5U.gui.button.vm.blacklist")))
                    .overlay(
                        false,
                        GTGuiTextures.OVERLAY_BUTTON_WHITELIST.asIcon()
                            .size(16))
                    .overlay(
                        true,
                        GTGuiTextures.OVERLAY_BUTTON_BLACKLIST.asIcon()
                            .size(16)))
            .child(new ButtonWidget<>().onMousePressed(button -> {
                sync.request(sync.view.revision, -1, Operation.SELECT_ALL);
                return true;
            })
                .tooltip(tooltip -> tooltip.add(StatCollector.translateToLocal("GT5U.gui.button.vm.select")))
                .overlay(
                    GTGuiTextures.OVERLAY_BUTTON_CHECKMARK.asIcon()
                        .size(16)))
            .child(new ButtonWidget<>().onMousePressed(button -> {
                sync.request(sync.view.revision, -1, Operation.DESELECT_ALL);
                return true;
            })
                .tooltip(tooltip -> tooltip.add(StatCollector.translateToLocal("GT5U.gui.button.vm.deselect")))
                .overlay(
                    GTGuiTextures.OVERLAY_BUTTON_CROSS.asIcon()
                        .size(16)))
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .childPadding(3)
            .coverChildren();
    }

    /** 单向传输权威快照，反向传输带 revision 的动作请求。 */
    private static final class FilterSync extends SyncHandler<FilterSync> implements IDynamicSyncNotifiable {

        /** 包类型区分：任何一侧都不接受对侧的消息形状。 */
        private static final int SNAPSHOT = 0;
        private static final int EDIT = 1;
        private static final int REQUEST = 2;
        /** 仅在等待首份快照时每秒重发一次请求。 */
        private static final int REQUEST_RETRY_TICKS = 20;
        private static final Operation[] OPERATIONS = Operation.values();

        /** 服务端权威：解析当前 revision 并校验全部过滤变更。 */
        private final IVoidMinerOverride miner;
        /** 仅客户端使用的文本；新矿石网格替换旧网格时复用。 */
        private final StringValue search;
        /** 网络到 UI 的交接位；null 表示本次打开尚未收到完整快照。 */
        private volatile View latestSnapshot;
        /** 在 UI 线程应用的快照；控件不直接读网络交接位。 */
        private View view = View.EMPTY;
        /** 缓存网格是否需要先回到加载提示，等待新视图。 */
        private boolean resetGrid;
        /** 距下次允许发送快照请求的客户端 tick 数。 */
        private int ticksUntilRequest;
        /** 本次面板打开期间最后发送的快照；null 保证重开时强制新快照。 */
        private View sent;
        /** 上次推送时的拒绝纪元；纪元前进说明请求被拒，需再次纠偏客户端。 */
        private int sentEpoch;
        /** 网络线程上合并只读请求，不触碰机器。 */
        private final AtomicBoolean resendRequested = new AtomicBoolean();
        /** MUI 回调：在既有面板内替换并初始化网格子树。 */
        private Consumer<IWidget> updateGrid;

        private FilterSync(IVoidMinerOverride miner, StringValue search) {
            this.miner = miner;
            this.search = search;
            allowC2S();
        }

        @Override
        public void init(String key, PanelSyncManager syncManager) {
            super.init(key, syncManager);
            if (syncManager.isClient()) {
                latestSnapshot = null;
                resetGrid |= view != View.EMPTY;
                view = View.EMPTY;
                ticksUntilRequest = 0;
            } else {
                sent = null;
                resendRequested.set(false);
            }
        }

        @Override
        public void attachDynamicWidgetListener(Consumer<IWidget> listener) {
            // MUI 在控件初始化期间调用，先于既有子控件初始化。
            updateGrid = listener;
        }

        /** 仅在面板控件就绪后应用快照并发送首视图请求。 */
        private void updateClientGrid() {
            if (!getSyncManager().isClient()) return;
            View next = latestSnapshot;
            if (next == null) {
                if (resetGrid) {
                    updateGrid.accept(createGridMessage("vmd.gui.filter.loading"));
                    resetGrid = false;
                }
                if (ticksUntilRequest == 0) {
                    sync(REQUEST);
                    ticksUntilRequest = REQUEST_RETRY_TICKS;
                }
                ticksUntilRequest--;
                return;
            }
            if (next == view) return;
            boolean replacedTable = view == View.EMPTY || next.revision != view.revision
                || !next.rows.equals(view.rows);
            view = next;
            resetGrid = false;
            if (replacedTable) updateGrid.accept(createOreGrid(this, search, next));
        }

        /**
         * 发布首视图、后续变化、请求的重发，或动作被拒后的纠偏推送。
         */
        @Override
        public void detectAndSendChanges(boolean init) {
            boolean resend = resendRequested.getAndSet(false);
            View next = miner.vmd$getExFilterView();
            int epoch = miner.vmd$getExFilterSyncEpoch();
            // 请求被拒时服务端视图可能不变，仍需通过纪元向客户端重推权威快照。
            if (!init && !resend && epoch == sentEpoch && next.equals(sent)) return;
            syncToClient(SNAPSHOT, buffer -> {
                buffer.writeLong(next.revision);
                buffer.writeBoolean(next.blacklist);
                buffer.writeVarIntToBuffer(next.rows.size());
                for (int index = 0; index < next.rows.size(); index++) {
                    ItemId ore = next.rows.get(index);
                    buffer.writeVarIntToBuffer(Item.getIdFromItem(ore.item()));
                    buffer.writeInt(ore.metaData());
                    buffer.writeNBTTagCompoundToBuffer(ore.nbt());
                    buffer.writeBoolean(next.isSelected(index));
                }
            });
            sent = next;
            sentEpoch = epoch;
        }

        /** 只发送定长动作数据：不携带客户端提供的物品身份或勾选状态。 */
        private void request(long revision, int row, Operation operation) {
            if (revision == View.EMPTY.revision) return;
            sync(EDIT, buffer -> {
                buffer.writeLong(revision);
                buffer.writeInt(row);
                buffer.writeByte(operation.ordinal());
            });
        }

        @Override
        public void readOnClient(int id, PacketBuffer buffer) throws IOException {
            if (id != SNAPSHOT) throw new IOException("Invalid EX filter snapshot packet: " + id);
            long revision = buffer.readLong();
            boolean blacklist = buffer.readBoolean();
            int count = buffer.readVarIntFromBuffer();
            // 每行至少消耗：物品 ID 变长字节 ×1、元数据 ×4、NBT 长度 ×2、勾选位 ×1。
            if (count < 0 || count > buffer.readableBytes() / 8) {
                throw new IOException("Invalid EX filter row count: " + count);
            }
            List<ItemId> rows = new ArrayList<>(count);
            BitSet selected = new BitSet(count);
            for (int index = 0; index < count; index++) {
                int itemId = buffer.readVarIntFromBuffer();
                Item item = Item.getItemById(itemId);
                if (item == null) throw new IOException("Unknown item in EX filter snapshot: " + itemId);
                rows.add(ItemId.createNoCopy(item, buffer.readInt(), buffer.readNBTTagCompoundFromBuffer()));
                if (buffer.readBoolean()) selected.set(index);
            }
            if (buffer.isReadable()) throw new IOException("Trailing data in EX filter snapshot");
            latestSnapshot = View.received(revision, rows, selected, blacklist);
        }

        @Override
        public void readOnServer(int id, PacketBuffer buffer) throws IOException {
            if (id == REQUEST) {
                if (buffer.isReadable()) throw new IOException("Invalid EX filter snapshot request length");
                resendRequested.set(true);
                return;
            }
            if (id != EDIT || buffer.readableBytes() != Long.BYTES + Integer.BYTES + Byte.BYTES) {
                throw new IOException("Invalid EX filter edit packet: " + id);
            }
            long revision = buffer.readLong();
            int row = buffer.readInt();
            int operation = buffer.readUnsignedByte();
            if (operation >= OPERATIONS.length) throw new IOException("Invalid EX filter action: " + operation);
            miner.vmd$applyExFilterAction(revision, row, OPERATIONS[operation]);
        }
    }
}
