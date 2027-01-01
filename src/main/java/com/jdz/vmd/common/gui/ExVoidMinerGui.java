package com.jdz.vmd.common.gui;

import static com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil.formatNumber;

import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.drawable.GuiTextures;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.utils.Color;
import com.cleanroommc.modularui.value.sync.LongSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.jdz.vmd.common.tileentities.MTEVoidMinerEXBase;

import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gtneioreplugin.util.DimensionHelper;

/** EX 的终端界面。直接继承 GT 多方块终端而不是 GT 虚空矿机的界面，避开 GTNL 对后者的修改。 */
public final class ExVoidMinerGui extends MTEMultiBlockBaseGui<MTEVoidMinerEXBase<?>> {

    public ExVoidMinerGui(MTEVoidMinerEXBase<?> miner) {
        super(miner);
    }

    /** 在终端末尾显示目标维度和等待排出的矿石。服务端只同步原始值，由客户端翻译。 */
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
        LongSyncValue pending = new LongSyncValue(multiblock::getPendingOreAmount);
        syncManager.syncValue("vmdPendingOres", pending);
        list.child(
            IKey.dynamic(
                () -> StatCollector
                    .translateToLocalFormatted("vmd.gui.pending_ores", formatNumber(pending.getLongValue())))
                .color(Color.WHITE.main)
                .asWidget()
                .setEnabledIf(widget -> pending.getLongValue() > 0)
                .marginBottom(2)
                .widthRel(1));
        return list;
    }

    /** raw 是空串、维度缩写，或 {@code !} 加警告的 lang 键。 */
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

    /** 客户端没有矿表，所以始终显示过滤按钮。 */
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
