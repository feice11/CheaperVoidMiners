package com.jdz.vmd.common.gui;

import java.util.ArrayList;
import java.util.List;

import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.jdz.vmd.common.tileentities.MTEVoidWoodenBase;

import gregtech.api.recipe.BasicUIProperties;
import gregtech.common.gui.modularui.singleblock.base.MTEBasicMachineBaseGui;
import it.unimi.dsi.fastutil.chars.CharList;

/** 木质机器的界面，在 GT 单方块机器界面上去掉两样用不到的东西。电路槽由基类绘制。 */
public class MTEVoidWoodenBaseGui extends MTEBasicMachineBaseGui<MTEVoidWoodenBase> {

    public MTEVoidWoodenBaseGui(MTEVoidWoodenBase machine, BasicUIProperties properties) {
        super(machine, properties);
    }

    @Override
    protected Flow createBottomLeftCornerFlow(ModularPanel panel, PanelSyncManager syncManager) {
        // 产物不会自动输出，所以不显示自动输出开关。
        return Flow.row()
            .coverChildren()
            .verticalCenter()
            .leftRel(0);
    }

    /** 两台机器都没有物品输入，不画输入槽。 */
    @Override
    protected List<CharList> mapInSlotsToMatrix() {
        return new ArrayList<>();
    }
}
