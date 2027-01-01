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

/** EX 的过滤面板，外观沿用 GT。换矿表时只重建客户端的矿石网格。 */
public final class ExVoidMinerFilterPanel {

    private static final String SYNC_KEY = "vmd$exFilter";
    private static final int SYNC_ID = 0;
    /** 与 GT 相同，每行 10 个，最多显示 8 行。 */
    private static final int COLUMNS = 10;
    private static final int VISIBLE_ROWS = 8;
    private static final int CELL_SIZE = 18;

    private ExVoidMinerFilterPanel() {}

    /** 服务端不建矿石按钮，也不读取显示名。 */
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
                                        // 面板打开之前，MUI 也会调用 onUpdate。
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

    /** 提示文字占满网格宽度。 */
    private static IWidget createGridMessage(String key) {
        return IKey.lang(key)
            .color(Color.WHITE.main)
            .asWidget()
            .width(CELL_SIZE * COLUMNS);
    }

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

    /** 显示值来自服务端。回包到达之前连点几次，setter 收到的值都一样，所以每次点击都发一次切换请求。 */
    static BoolValue.Dynamic toggle(Supplier<View> view, int row, Consumer<Operation> request) {
        if (row == -1) {
            return new BoolValue.Dynamic(() -> view.get().blacklist, ignored -> request.accept(Operation.TOGGLE_MODE));
        }
        return new BoolValue.Dynamic(
            () -> view.get()
                .isSelected(row),
            ignored -> request.accept(Operation.TOGGLE));
    }

    /** 按钮记住建表时的版本号，换表后点击旧按钮会被服务端拒绝。 */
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

    /** 显示这种矿石会保留还是销毁。 */
    private static void describeOre(RichTooltip tooltip, ItemStack stack, boolean keep) {
        tooltip.addFromItem(stack);
        tooltip.addLine(
            StatCollector.translateToLocal(keep ? "GT5U.gui.button.vm.tt.novoid" : "GT5U.gui.button.vm.tt.void"));
        tooltip.setAutoUpdate(true);
    }

    /** 黑白名单、全选和全不选按钮，只负责发请求。 */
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

    /** 服务端发送完整状态，客户端发送带版本号的操作请求。 */
    private static final class FilterSync extends SyncHandler<FilterSync> implements IDynamicSyncNotifiable {

        /** 包类型。 */
        private static final int SNAPSHOT = 0;
        private static final int EDIT = 1;
        private static final int REQUEST = 2;
        /** 等待首份状态时，每秒重发一次请求。 */
        private static final int REQUEST_RETRY_TICKS = 20;
        private static final Operation[] OPERATIONS = Operation.values();

        private final IVoidMinerOverride miner;
        /** 搜索框内容，仅客户端使用。换网格时沿用。 */
        private final StringValue search;
        /** 网络线程收到、尚未显示的状态。null 表示还没收到。 */
        private volatile View latestSnapshot;
        /** 正在显示的状态，只在 UI 线程读写。 */
        private View view = View.EMPTY;
        /** 下次刷新前是否先显示“正在加载”。 */
        private boolean resetGrid;
        /** 再过多少 tick 可以重发请求。 */
        private int ticksUntilRequest;
        /** 本次打开面板后最后发出的状态。null 表示必须重发。 */
        private View sent;
        /** 上次发送时的拒绝次数。次数变了说明有操作被拒，需要重发。 */
        private int sentEpoch;
        /** 网络线程只做标记，由主线程发送。 */
        private final AtomicBoolean resendRequested = new AtomicBoolean();
        /** 替换网格控件的 MUI 回调。 */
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
            updateGrid = listener;
        }

        /** 面板就绪后才显示新状态，并发出首次请求。 */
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

        /** 状态有变化、客户端重新请求或操作被拒时发送。 */
        @Override
        public void detectAndSendChanges(boolean init) {
            boolean resend = resendRequested.getAndSet(false);
            View next = miner.vmd$getExFilterView();
            int epoch = miner.vmd$getExFilterSyncEpoch();
            // 操作被拒时服务端状态可能没变，仍要重发，让客户端改回来。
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

        /** 只发版本号、行号和操作，不发物品。 */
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
            // 每行至少占 8 字节：物品编号 1，元数据 4，NBT 长度 2，勾选 1。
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
