package com.jdz.vmd.mixin.mixins;

import java.util.function.Consumer;
import java.util.function.Supplier;

import net.minecraft.item.ItemStack;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.utils.BooleanConsumer;
import com.cleanroommc.modularui.utils.Color;
import com.cleanroommc.modularui.utils.item.ItemStackHandler;
import com.cleanroommc.modularui.utils.serialization.IByteBufAdapter;
import com.cleanroommc.modularui.value.sync.GenericSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncHandler;
import com.cleanroommc.modularui.value.sync.PanelSyncHandler.IPanelBuilder;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.jdz.vmd.api.IVoidMinerOverride;
import com.jdz.vmd.mixin.GtnlEmptyFilterRefresh;
import com.jdz.vmd.mixin.GtnlEmptyFilterRefresh.Action;
import com.jdz.vmd.mixin.OrdinaryMinerFilter;
import com.jdz.vmd.mixin.VoidMinerGuiOwnership;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import bwcrossmod.galacticgreg.MTEVoidMinerBase;
import bwcrossmod.galacticgreg.VoidMinerUtility;
import bwcrossmod.galacticgreg.VoidMinerUtility.DropMap;
import galacticgreg.api.ModDimensionDef;
import galacticgreg.api.enums.DimensionDef;
import gregtech.common.gui.modularui.multiblock.MTEVoidMinerBaseGui;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gtneioreplugin.plugin.item.ItemDimensionDisplay;
import gtneioreplugin.util.DimensionHelper;

/**
 * 普通虚空矿机沿用 GT 的过滤弹窗入口。内置 EX 使用自己的 GUI，避免外部换表清空勾选。
 * 独立版 vmtweak 存在时由 {@code VmdMixinPlugin} 让位，已取消的注入回调不重复处理。
 */
@SuppressWarnings("rawtypes")
@Mixin(value = MTEVoidMinerBaseGui.class, remap = false)
public abstract class VMDVoidMinerBaseGuiMixin extends MTEMultiBlockBaseGui<MTEVoidMinerBase> {

    /** 记录过滤面板构建与缓存清理错误。 */
    @Unique
    private static final Logger LOG = LogManager.getLogger("CheaperVoidMiners");

    @SuppressWarnings("DataFlowIssue")
    private VMDVoidMinerBaseGuiMixin() {
        super(null);
    }

    /** GTNL 在主面板和弹窗 HEAD 都会写服务器的表和槽。只在构建期间提供独立的预览。 */
    @Unique
    private <T> T vmd$preview(PanelSyncManager sync, Supplier<T> build) {
        if (sync.isClient()) return build.get();
        DropMap actual = multiblock.dropMap;
        DropMap extra = multiblock.extraDropMap;
        ItemStackHandler selected = multiblock.selected;
        multiblock.selected = new ItemStackHandler(selected.getStacks());
        try {
            return build.get();
        } finally {
            multiblock.dropMap = actual;
            multiblock.extraDropMap = extra;
            multiblock.selected = selected;
        }
    }

    /** 包住外部可取消的 HEAD，避免仅打开终端就改变在途批次。 */
    @WrapMethod(method = "createRightPanelGapRow", require = 1)
    private Flow vmd$previewMain(ModularPanel parent, PanelSyncManager sync, Operation<Flow> original) {
        return vmd$preview(sync, () -> original.call(parent, sync));
    }

    /** GT 的同步器在构建后才读写。旧面板关闭往返期间，不能把新表的短数组发送给旧按钮。 */
    @WrapOperation(
        method = "createFilterPopup",
        at = @At(
            value = "NEW",
            target = "(Ljava/lang/Class;Ljava/util/function/Supplier;Ljava/util/function/Consumer;Lcom/cleanroommc/modularui/utils/serialization/IByteBufAdapter;)Lcom/cleanroommc/modularui/value/sync/GenericSyncValue;"),
        require = 1,
        remap = false)
    private GenericSyncValue vmd$bindRows(Class type, Supplier<ItemStackHandler> get, Consumer<ItemStackHandler> set,
        IByteBufAdapter adapter, Operation<GenericSyncValue> original, PanelSyncManager sync, IPanelHandler panel) {
        DropMap shown = multiblock.dropMap;
        ItemStackHandler rows = OrdinaryMinerFilter.remap(
            get.get()
                .getStacks(),
            shown.getOres());
        if (sync.isClient()) {
            set.accept(rows);
            return original.call(type, get, set, adapter);
        }
        Supplier<ItemStackHandler> read = () -> multiblock.dropMap == shown ? get.get() : rows;
        Consumer<ItemStackHandler> write = value -> {
            if (multiblock.dropMap == shown) set.accept(OrdinaryMinerFilter.remap(value.getStacks(), shown.getOres()));
        };
        return original.call(type, read, write, adapter);
    }

    /** 预览和关闭中的旧弹窗也不能越过勾选保护去修改当前批次的名单模式。 */
    @ModifyArg(
        method = "createRightButtonColumn",
        at = @At(
            value = "INVOKE",
            target = "Lcom/cleanroommc/modularui/value/sync/BooleanSyncValue;<init>(Ljava/util/function/BooleanSupplier;Lcom/cleanroommc/modularui/utils/BooleanConsumer;)V"),
        index = 1,
        require = 1,
        remap = false)
    private BooleanConsumer vmd$bindMode(BooleanConsumer set) {
        DropMap shown = multiblock.dropMap;
        return value -> { if (multiblock.dropMap == shown) set.accept(value); };
    }

    /** GTNL 可在 createFilterPopup 的 HEAD 直接返回空弹窗，在构建器外观察结果才不依赖注入顺序。 */
    @WrapOperation(
        method = "createRightPanelGapRow",
        at = @At(
            value = "INVOKE",
            target = "Lcom/cleanroommc/modularui/value/sync/PanelSyncManager;syncedPanel(Ljava/lang/String;ZLcom/cleanroommc/modularui/value/sync/PanelSyncHandler$IPanelBuilder;)Lcom/cleanroommc/modularui/api/IPanelHandler;"),
        require = 1,
        remap = false)
    private IPanelHandler vmd$watchEmptyFilter(PanelSyncManager main, String key, boolean subPanel,
        IPanelBuilder builder, Operation<IPanelHandler> original) {
        GtnlEmptyFilterRefresh refresh = GtnlEmptyFilterRefresh.forPanel(main, () -> {
            ModDimensionDef local = DimensionDef.getDefForWorld(baseMetaTileEntity.getWorld());
            return local != null && local.canBeVoidMined();
        }, () -> ((IVoidMinerOverride) multiblock).vmd$getDimChangeVersion());
        IPanelBuilder observed = (popup, handler) -> {
            DropMap active = multiblock.dropMap;
            return vmd$preview(popup, () -> {
                ModularPanel panel = builder.buildUI(popup, handler);
                if (refresh != null) {
                    refresh.onBuilt(popup, multiblock.dropMap, OrdinaryMinerFilter.usable(active) ? active : null);
                }
                return panel;
            });
        };
        if (refresh == null) return original.call(main, key, subPanel, observed);
        PanelSyncHandler filter = (PanelSyncHandler) original.call(main, key, subPanel, observed);
        main.onServerTick(() -> {
            DropMap active = multiblock.dropMap;
            Action action = refresh
                .tick(filter.isPanelOpen(), OrdinaryMinerFilter.usable(active) ? active : null, this::vmd$slotTable);
            if (action == Action.CLOSE) filter.closePanel();
            else if (action == Action.DISPOSE) vmd$forceDisposePanel(filter);
            else if (action == Action.REOPEN) vmd$reopenPanel(filter);
        });
        return filter;
    }

    /** createFilterPopup HEAD 注入：客户端 MTE 的 dropMap 可能过期（calculateDropMap 只在服务端跑），先在此纠正。 */
    @Inject(method = "createFilterPopup", at = @At("HEAD"), require = 1, remap = false, cancellable = true)
    private void vmd$onCreateFilterPopup(PanelSyncManager syncManager, IPanelHandler panelHandler,
        CallbackInfoReturnable<ModularPanel> cir) {
        if (cir.isCancelled() || VoidMinerGuiOwnership.hasExternalOverride(syncManager)) return;

        // 移除方块或覆写失效时也要重建本地表，不能沿用客户端上次预览的引用。
        String name = vmd$previewName();
        DropMap base = name == null ? null : VoidMinerUtility.dropMapsByDimName.get(name);
        DropMap extra = name == null ? null : VoidMinerUtility.extraDropsByDimName.get(name);
        multiblock.dropMap = base == null ? new DropMap() : base;
        multiblock.extraDropMap = extra == null ? new DropMap() : extra;
        multiblock.dropMap.isDistributionCached(multiblock.extraDropMap);
        if (!OrdinaryMinerFilter.usable(multiblock.dropMap)) cir.setReturnValue(vmd$emptyFilterPanel());
    }

    /** 只读槽位，不提交目标或修改当前批次权重。 */
    @Unique
    private String vmd$slotName() {
        ItemStack slot = multiblock.mInventory[1];
        if (slot == null || !(slot.getItem() instanceof ItemDimensionDisplay)) return null;
        try {
            String name = DimensionHelper.ABBR_TO_INTERNAL.get(ItemDimensionDisplay.getDimension(slot));
            return name != null && VoidMinerUtility.dropMapsByDimName.containsKey(name) ? name : null;
        } catch (RuntimeException e) {
            LOG.warn("Failed to resolve void miner preview", e);
            return null;
        }
    }

    /** 撤销覆写时，预览与建窗必须回到同一个本地维度。 */
    @Unique
    private String vmd$previewName() {
        String name = vmd$slotName();
        if (name == null) {
            ModDimensionDef local = DimensionDef.getDefForWorld(baseMetaTileEntity.getWorld());
            if (local != null && local.canBeVoidMined()) name = local.getDimensionName();
        }
        return name;
    }

    /** 只读注册表，未缓存的非空表也能识别，不提前合并额外掉落。 */
    @Unique
    private DropMap vmd$slotTable() {
        String name = vmd$previewName();
        if (name == null) return null;
        DropMap table = VoidMinerUtility.dropMapsByDimName.get(name);
        if (table == null) return null;
        DropMap extra = VoidMinerUtility.extraDropsByDimName.get(name);
        return table.getTotalWeight() > 0 || (extra != null && extra.getTotalWeight() > 0) ? table : null;
    }

    /** 服务端 openPanel 只构建本地面板，需另通知客户端打开一次。 */
    @Unique
    private static void vmd$reopenPanel(PanelSyncHandler filter) {
        filter.openPanel();
        filter.syncToClient(PanelSyncHandler.SYNC_OPEN);
    }

    /** 服务端不保留 openedPanel，公开的 deleteCachedPanel 不生效；丢弃缓存后通知客户端一次。 */
    @Unique
    private static void vmd$forceDisposePanel(PanelSyncHandler psh) {
        ((PanelSyncHandlerInvoker) (Object) psh).invokeDisposePanel();
        psh.sync(PanelSyncHandler.SYNC_DISPOSE);
    }

    @Unique
    private ModularPanel vmd$emptyFilterPanel() {
        return new ModularPanel("gt:vm:filter").child(ButtonWidget.panelCloseButton())
            .child(
                IKey.lang("vmd.gui.filter.no_ores")
                    .color(Color.WHITE.main)
                    .asWidget()
                    .margin(8))
            .coverChildren();
    }
}
