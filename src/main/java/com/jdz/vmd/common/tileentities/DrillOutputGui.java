package com.jdz.vmd.common.tileentities;

import static com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil.formatNumber;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.value.sync.LongSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;
import com.cleanroommc.modularui.widgets.ListWidget;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;

/** GT 默认使用 MUI2；两种钻机在终端中显示服务端尚未交付的实际 mB 数。 */
final class DrillOutputGui extends MTEMultiBlockBaseGui<MTEMultiBlockBase> {

    private final LongSupplier remaining;
    private final List<Function<PanelSyncManager, IWidget>> details = new ArrayList<>();

    DrillOutputGui(MTEMultiBlockBase machine, LongSupplier remaining) {
        super(machine);
        this.remaining = remaining;
    }

    /** 只同步服务端的选择标识，名称和整行文本均由客户端按当前语言解析。 */
    DrillOutputGui detail(String key, Supplier<String> source, Function<String, String> localize) {
        details.add(syncManager -> {
            StringSyncValue value = new StringSyncValue(source);
            syncManager.syncValue(key, value);
            return IKey
                .dynamic(() -> StatCollector.translateToLocalFormatted(key, localize.apply(value.getStringValue())))
                .asWidget()
                .fullWidth()
                .marginBottom(2);
        });
        return this;
    }

    @Override
    protected ListWidget<IWidget, ?> createTerminalTextWidget(PanelSyncManager syncManager, ModularPanel parent) {
        LongSyncValue pending = new LongSyncValue(remaining::getAsLong);
        syncManager.syncValue("vmdPendingOutput", pending);
        ListWidget<IWidget, ?> terminal = super.createTerminalTextWidget(syncManager, parent);
        for (var detail : details) terminal.child(detail.apply(syncManager));
        return terminal.child(
            IKey.dynamic(
                () -> StatCollector
                    .translateToLocalFormatted("vmd.gui.pending_output", formatNumber(pending.getLongValue())))
                .asWidget()
                .fullWidth()
                .marginBottom(2)
                .setEnabledIf(widget -> pending.getLongValue() > 0));
    }
}
