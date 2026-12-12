package com.jdz.vmd.mixin.mixins;

import net.minecraft.util.StatCollector;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.utils.Color;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.jdz.vmd.api.IVoidMinerOverride;
import com.jdz.vmd.mixin.VoidMinerGuiOwnership;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gtneioreplugin.util.DimensionHelper;

/** 在声明终端方法的父类追加状态行，不再与 GTNL 同时向子类合并同名方法。 */
@Mixin(value = MTEMultiBlockBaseGui.class, remap = false)
public abstract class VMDVoidMinerTerminalMixin {

    @Shadow
    @Final
    protected MTEMultiBlockBase multiblock;

    /**
     * 子类可能在 super 返回后才向主面板注册覆写行。等虚调用完整返回再决定是否追加，
     * 使 GTNL 接管的普通矿机只显示一行，EX 专属界面仍由内置逻辑提供状态。
     */
    @ModifyExpressionValue(
        method = "createTerminalParentWidget",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/common/gui/modularui/multiblock/base/MTEMultiBlockBaseGui;createTerminalTextWidget(Lcom/cleanroommc/modularui/value/sync/PanelSyncManager;Lcom/cleanroommc/modularui/screen/ModularPanel;)Lcom/cleanroommc/modularui/widgets/ListWidget;"),
        require = 1,
        remap = false)
    private ListWidget<IWidget, ?> vmd$appendOverride(ListWidget<IWidget, ?> list, ModularPanel parent,
        PanelSyncManager syncManager) {
        if (!(multiblock instanceof IVoidMinerOverride) || VoidMinerGuiOwnership.hasExternalOverride(syncManager)) {
            return list;
        }
        IVoidMinerOverride miner = (IVoidMinerOverride) multiblock;
        StringSyncValue overrideTextSyncer = new StringSyncValue(miner::vmd$getOverrideDisplayText);
        syncManager.syncValue("vmd$overrideText", overrideTextSyncer);

        // 服务端只同步原始值：空串、带 ! 的警告键或维度缩写；由客户端按本地语言显示。
        list.child(IKey.dynamic(() -> {
            String raw = overrideTextSyncer.getValue();
            if (raw == null || raw.isEmpty()) return "";
            if (raw.startsWith("!")) {
                return StatCollector.translateToLocal(raw.substring(1));
            }
            String displayName;
            if ("EA".equals(raw)) {
                displayName = StatCollector.translateToLocal("vmd.gui.override.end_asteroids");
            } else {
                String internalName = DimensionHelper.ABBR_TO_INTERNAL.getOrDefault(raw, raw);
                displayName = DimensionHelper.getDimLocalizedName(internalName);
                if (displayName == null || displayName.isEmpty()) {
                    displayName = raw;
                }
            }
            return StatCollector.translateToLocal("vmd.gui.override.description") + displayName;
        })
            .color(Color.WHITE.main)
            .asWidget()
            .setEnabledIf(w -> {
                String raw = overrideTextSyncer.getValue();
                return raw != null && !raw.isEmpty();
            })
            .marginBottom(2)
            .widthRel(1));
        return list;
    }
}
