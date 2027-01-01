package com.jdz.vmd.common.tileentities;

import static com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil.formatNumber;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.Nullable;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.value.IValue;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.LongSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;
import com.cleanroommc.modularui.widgets.FluidDisplayWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.modularui2.GTWidgetThemes;
import gregtech.api.util.GTUtility;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;

/**
 * 两种钻机的终端界面，显示等待排出的流体。
 * 单批产量超过 int 上限时 GT 不显示产物，这里补上一行。
 */
final class DrillOutputGui extends MTEMultiBlockBaseGui<MTEMultiBlockBase> {

    /** 与 GT 的产物行尺寸相同。 */
    private static final int DISPLAY_ROW_PRODUCT_HEIGHT = 8;
    private static final int DISPLAY_ROW_RATE_HEIGHT = 6;
    private static final int DISPLAY_ROW_HEIGHT = DISPLAY_ROW_PRODUCT_HEIGHT + DISPLAY_ROW_RATE_HEIGHT + 1;

    private final LongSupplier remaining;
    /** 正在生产的流体。气体钻机不提供，也就没有这一行。 */
    @Nullable
    private final Supplier<DrillFluidOutput> inFlight;
    private final List<Function<PanelSyncManager, IWidget>> details = new ArrayList<>();

    DrillOutputGui(MTEMultiBlockBase machine, LongSupplier remaining) {
        this(machine, remaining, null);
    }

    DrillOutputGui(MTEMultiBlockBase machine, LongSupplier remaining, @Nullable Supplier<DrillFluidOutput> inFlight) {
        super(machine);
        this.remaining = remaining;
        this.inFlight = inFlight;
    }

    /** 添加一行信息。服务端只同步标识，由客户端翻译。 */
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
        if (inFlight != null) terminal.child(createInFlightFluidRow(syncManager, inFlight));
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

    /** 正在生产的流体和产量，只在超过 int 上限时显示，不与 GT 自己的产物行重复。 */
    private IWidget createInFlightFluidRow(PanelSyncManager syncManager, Supplier<DrillFluidOutput> source) {
        StringSyncValue fluidName = new StringSyncValue(() -> {
            DrillFluidOutput output = source.get();
            return output == null ? ""
                : output.fluidType()
                    .getName();
        });
        LongSyncValue amount = new LongSyncValue(() -> {
            DrillFluidOutput output = source.get();
            return output == null ? 0 : output.remaining();
        });
        IntSyncValue cycleTicks = new IntSyncValue(() -> multiblock.mMaxProgresstime);
        syncManager.syncValue("vmdInFlightFluid", fluidName);
        syncManager.syncValue("vmdInFlightAmount", amount);
        syncManager.syncValue("vmdCycleTicks", cycleTicks);
        return Flow.row()
            .widthRel(0.85f)
            .height(DISPLAY_ROW_HEIGHT)
            .setEnabledIf(widget -> isSelfManagedCycle(fluidName, amount, cycleTicks))
            .child(createFluidDrawable(fluidName))
            .child(createHoverableTextForFluid(fluidName, amount, cycleTicks));
    }

    /** GT 计算速度时不支持 0 tick，所以没有运行时不显示。 */
    private static boolean isSelfManagedCycle(StringSyncValue fluidName, LongSyncValue amount,
        IntSyncValue cycleTicks) {
        String name = fluidName.getStringValue();
        return amount.getLongValue() > Integer.MAX_VALUE && cycleTicks.getIntValue() > 0
            && name != null
            && FluidRegistry.isFluidRegistered(name);
    }

    private static FluidDisplayWidget createFluidDrawable(StringSyncValue fluidName) {
        return new FluidDisplayWidget().disableThemeBackground(true)
            .disableHoverThemeBackground(true)
            .widgetTheme(GTWidgetThemes.BACKGROUND_TERMINAL)
            .displayAmount(false)
            .value(new DisplayFluidValue(fluidName))
            .size(DISPLAY_ROW_HEIGHT - 1)
            .marginRight(2);
    }

    /** 流体名和产出速度，悬停显示完整数字。 */
    private static IWidget createHoverableTextForFluid(StringSyncValue fluidName, LongSyncValue amount,
        IntSyncValue cycleTicks) {
        var column = Flow.column()
            .coverChildren(0)
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .child(
                new TextWidget<>(IKey.dynamic(() -> EnumChatFormatting.AQUA + fluidDisplayName(fluidName)))
                    .height(DISPLAY_ROW_PRODUCT_HEIGHT)
                    .scale(0.75f)
                    .textAlign(Alignment.CenterLeft))
            .child(
                new TextWidget<>(
                    IKey.dynamic(() -> fluidAmountTextLine(amount.getLongValue(), cycleTicks.getIntValue())))
                        .height(DISPLAY_ROW_RATE_HEIGHT)
                        .scale(0.6f)
                        .textAlign(Alignment.CenterLeft))
            .tooltipDynamic(t -> {
                if (!isSelfManagedCycle(fluidName, amount, cycleTicks)) return;
                long cycleAmount = amount.getLongValue();
                double perSecond = cycleAmount * 20.0 / cycleTicks.getIntValue();
                t.addLine(EnumChatFormatting.AQUA + fluidDisplayName(fluidName));
                t.addLine(
                    StatCollector.translateToLocalFormatted("vmd.gui.recipe_cycle_amount", formatNumber(cycleAmount)));
                t.addLine(StatCollector.translateToLocalFormatted("vmd.gui.recipe_rate", formatNumber(perSecond)));
                t.add(StatCollector.translateToLocal("vmd.gui.recipe_rate_drain_wait"));
            });
        fluidName.setChangeListener(column::markTooltipDirty);
        amount.setChangeListener(column::markTooltipDirty);
        cycleTicks.setChangeListener(column::markTooltipDirty);
        return column;
    }

    private static String fluidAmountTextLine(long amount, int cycleTicks) {
        if (amount <= 0 || cycleTicks <= 0) return "";
        return StatCollector.translateToLocalFormatted(
            "vmd.gui.recipe_rate_summary",
            GTUtility.formatShortenedLong(amount),
            GTUtility.appendRate(true, amount, true, cycleTicks)
                .trim());
    }

    /** 流体没有注册时返回 null。 */
    @Nullable
    private static FluidStack displayStack(String fluidName) {
        if (fluidName == null) return null;
        Fluid fluid = FluidRegistry.getFluid(fluidName);
        return fluid == null ? null : new FluidStack(fluid, 1);
    }

    private static String fluidDisplayName(StringSyncValue fluidName) {
        FluidStack display = displayStack(fluidName.getStringValue());
        return display == null ? "" : display.getLocalizedName();
    }

    /** 按同步来的流体名显示图标，换流体时不用重建界面。 */
    private static final class DisplayFluidValue implements IValue<FluidStack> {

        private final StringSyncValue fluidName;

        private DisplayFluidValue(StringSyncValue fluidName) {
            this.fluidName = fluidName;
        }

        @Override
        @Nullable
        public FluidStack getValue() {
            return displayStack(fluidName.getStringValue());
        }

        @Override
        public void setValue(FluidStack value) {
            throw new UnsupportedOperationException("Display fluid value is read-only");
        }

        @Override
        public Class<FluidStack> getValueType() {
            return FluidStack.class;
        }
    }
}
