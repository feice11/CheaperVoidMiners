package com.jdz.vmd.common.gui;

import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.drawable.GuiTextures;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.utils.Color;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.jdz.vmd.common.tileentities.MTEVoidMinerEXBase;

import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gtneioreplugin.util.DimensionHelper;

/** 内置 EX 直接复用多方块终端，隔离 GTNL 在普通矿机齿轮和弹窗中对矿表与 selected 的重写。 */
public final class ExVoidMinerGui extends MTEMultiBlockBaseGui<MTEVoidMinerEXBase<?>> {

    public ExVoidMinerGui(MTEVoidMinerEXBase<?> miner) {
        super(miner);
    }

    /** 在终端末尾追加维度覆写状态。服务端只同步原始值，由客户端按本地语言显示。 */
    @Override
    protected ListWidget<IWidget, ?> createTerminalTextWidget(PanelSyncManager syncManager, ModularPanel parent) {
        ListWidget<IWidget, ?> list = super.createTerminalTextWidget(syncManager, parent);
        StringSyncValue override = new StringSyncValue(multiblock::vmd$getOverrideDisplayText);
        syncManager.syncValue("vmd$overrideText", override);
        list.child(
            IKey.dynamic(() -> describeOverride(override.getValue()))
                .color(Color.WHITE.main)
                .asWidget()
                .setEnabledIf(widget -> {
                    String raw = override.getValue();
                    return raw != null && !raw.isEmpty();
                })
                .marginBottom(2)
                .widthRel(1));
        return list;
    }

    /** 原始值为空串、带 ! 的警告键或维度缩写。 */
    private static String describeOverride(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        if (raw.startsWith("!")) return StatCollector.translateToLocal(raw.substring(1));
        String displayName;
        if ("EA".equals(raw)) {
            displayName = StatCollector.translateToLocal("vmd.gui.override.end_asteroids");
        } else {
            displayName = DimensionHelper.getDimLocalizedName(DimensionHelper.ABBR_TO_INTERNAL.getOrDefault(raw, raw));
            if (displayName == null || displayName.isEmpty()) displayName = raw;
        }
        return StatCollector.translateToLocal("vmd.gui.override.description") + displayName;
    }

    /** 即使客户端没有本地矿表也显示齿轮；仅服务端刷新维度和勾选。 */
    @Override
    protected Flow createRightPanelGapRow(ModularPanel parent, PanelSyncManager syncManager) {
        IPanelHandler popup = syncManager
            .syncedPanel("filter", true, (panelSync, handler) -> ExVoidMinerFilterPanel.create(panelSync, multiblock));
        syncManager.onServerTick(multiblock::vmd$refreshExFilter);
        return super.createRightPanelGapRow(parent, syncManager).child(new ButtonWidget<>().onMousePressed(button -> {
            if (popup.isPanelOpen()) popup.closePanel();
            else popup.openPanel();
            return true;
        })
            .overlay(GuiTextures.GEAR));
    }
}
