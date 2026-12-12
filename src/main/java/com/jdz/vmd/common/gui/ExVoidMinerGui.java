package com.jdz.vmd.common.gui;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.drawable.GuiTextures;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.jdz.vmd.api.IVoidMinerOverride;
import com.jdz.vmd.common.tileentities.MTEVoidMinerEXBase;

import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;

/** 内置 EX 直接复用多方块终端，隔离 GTNL 在普通矿机齿轮和弹窗中对矿表与 selected 的重写。 */
public final class ExVoidMinerGui extends MTEMultiBlockBaseGui<MTEVoidMinerEXBase<?>> {

    public ExVoidMinerGui(MTEVoidMinerEXBase<?> miner) {
        super(miner);
    }

    /** 即使客户端没有本地矿表也显示齿轮；仅服务端刷新维度和勾选。 */
    @Override
    protected Flow createRightPanelGapRow(ModularPanel parent, PanelSyncManager syncManager) {
        IVoidMinerOverride miner = (IVoidMinerOverride) multiblock;
        IPanelHandler popup = syncManager
            .syncedPanel("filter", true, (panelSync, handler) -> ExVoidMinerFilterPanel.create(panelSync, miner));
        syncManager.onServerTick(miner::vmd$refreshExFilter);
        return super.createRightPanelGapRow(parent, syncManager).child(new ButtonWidget<>().onMousePressed(button -> {
            if (popup.isPanelOpen()) popup.closePanel();
            else popup.openPanel();
            return true;
        })
            .overlay(GuiTextures.GEAR));
    }
}
