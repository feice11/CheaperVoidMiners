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
 * GT 默认使用 MUI2；两种钻机在终端中显示服务端尚未交付的实际 mB 数。
 * 超过单个 FluidStack 上限的自管周期没有 GT 原生输出，终端另补一行流体信息。
 */
final class DrillOutputGui extends MTEMultiBlockBaseGui<MTEMultiBlockBase> {

    /** 与 GT 配方信息行的流体行尺寸一致。 */
    private static final int DISPLAY_ROW_PRODUCT_HEIGHT = 8;
    private static final int DISPLAY_ROW_RATE_HEIGHT = 6;
    private static final int DISPLAY_ROW_HEIGHT = DISPLAY_ROW_PRODUCT_HEIGHT + DISPLAY_ROW_RATE_HEIGHT + 1;

    private final LongSupplier remaining;
    /** 自管周期的在制产物；不提供时（气体钻机）终端没有流体行。 */
    @Nullable
    private final Supplier<DrillFluidOutput> inFlight;
    private final List<Function<PanelSyncManager, IWidget>> details = new ArrayList<>();

    /** 仅有待排余量的机器。 */
    DrillOutputGui(MTEMultiBlockBase machine, LongSupplier remaining) {
        this(machine, remaining, null);
    }

    DrillOutputGui(MTEMultiBlockBase machine, LongSupplier remaining, @Nullable Supplier<DrillFluidOutput> inFlight) {
        super(machine);
        this.remaining = remaining;
        this.inFlight = inFlight;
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
        // 自管周期没有 GT 原生输出，在详情区前补充一行流体信息。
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

    /**
     * 同步自管周期的流体与整周期产量。GT 只为原生输出生成配方信息行，自管周期没有原生输出，
     * 仅在周期进行中（产量超过 int 上限）且流体已注册时显示，不与原生行重复。
     */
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

    /** 周期进行中才有有意义的速率；GT 的速率格式化不支持 0 tick。 */
    private static boolean isSelfManagedCycle(StringSyncValue fluidName, LongSyncValue amount,
        IntSyncValue cycleTicks) {
        String name = fluidName.getStringValue();
        return amount.getLongValue() > Integer.MAX_VALUE && cycleTicks.getIntValue() > 0
            && name != null
            && FluidRegistry.isFluidRegistered(name);
    }

    /** 与 GT 配方信息行一致：14×14 图标，不显示数量，终端背景。 */
    private static FluidDisplayWidget createFluidDrawable(StringSyncValue fluidName) {
        return new FluidDisplayWidget().disableThemeBackground(true)
            .disableHoverThemeBackground(true)
            .widgetTheme(GTWidgetThemes.BACKGROUND_TERMINAL)
            .displayAmount(false)
            .value(new DisplayFluidValue(fluidName))
            .size(DISPLAY_ROW_HEIGHT - 1)
            .marginRight(2);
    }

    /** 流体名与缩写配方产速，悬停显示完整周期产量、每秒速率和排放等待。 */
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

    /** 客户端按同步的注册名还原 1 mB 展示栈；未注册流体返回 null，此时整行已隐藏。 */
    @Nullable
    private static FluidStack displayStack(String fluidName) {
        if (fluidName == null) return null;
        Fluid fluid = FluidRegistry.getFluid(fluidName);
        return fluid == null ? null : new FluidStack(fluid, 1);
    }

    /** 流体本地化名沿用 FluidStack 的本地化入口，与 GT 原生配方信息行一致。 */
    private static String fluidDisplayName(StringSyncValue fluidName) {
        FluidStack display = displayStack(fluidName.getStringValue());
        return display == null ? "" : display.getLocalizedName();
    }

    /** 只读展示值：每次绘制按同步的注册名还原展示栈，在制流体换周期后无需重建界面。 */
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
