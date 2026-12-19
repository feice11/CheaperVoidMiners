package com.jdz.vmd.common.tileentities;

import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofBlock;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.transpose;
import static gregtech.api.enums.HatchElement.*;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_OIL_DRILL;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_OIL_DRILL_ACTIVE;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_OIL_DRILL_ACTIVE_GLOW;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_OIL_DRILL_GLOW;
import static gregtech.api.enums.Textures.BlockIcons.getCasingTextureForId;
import static gregtech.api.enums.VoltageIndex.HV;
import static gregtech.api.enums.VoltageIndex.LV;
import static gregtech.api.enums.VoltageIndex.LuV;
import static gregtech.api.enums.VoltageIndex.MV;
import static gregtech.api.enums.VoltageIndex.UV;
import static gregtech.api.util.GTStructureUtility.buildHatchAdder;
import static gregtech.api.util.GTStructureUtility.ofFrame;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.Iterables;
import com.gtnewhorizon.structurelib.alignment.IAlignmentLimits;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.gtnewhorizons.modularui.api.math.Alignment;
import com.gtnewhorizons.modularui.common.widget.DynamicPositionedColumn;
import com.gtnewhorizons.modularui.common.widget.FakeSyncWidget;
import com.gtnewhorizons.modularui.common.widget.SlotWidget;
import com.gtnewhorizons.modularui.common.widget.TextWidget;
import com.jdz.vmd.api.recipe.VmdRecipeMaps;
import com.jdz.vmd.mixin.mixins.DrillProductionRecordInvoker;

import gregtech.GTMod;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.enums.VoidingMode;
import gregtech.api.interfaces.IHatchElement;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEEnhancedMultiBlockBase;
import gregtech.api.objects.GTUODimension;
import gregtech.api.objects.GTUOFluid;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrors;
import gregtech.api.util.ExoticEnergyInputHelper;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.shutdown.ShutDownReason;
import gregtech.api.util.shutdown.ShutDownReasonRegistry;
import gregtech.common.tileentities.machines.multi.drone.MTEDroneCentre;
import gregtech.common.tileentities.machines.multi.drone.MTEHatchDroneDownLink;
import gregtech.common.tileentities.machines.multi.drone.production.ProductionRecord;
import gtneioreplugin.plugin.item.ItemDimensionDisplay;
import gtneioreplugin.util.DimensionHelper;

/**
 * Void Fluid Driller（虚空流体钻机）基类：多方块控制器，无需钻井管道、不耗尽区块矿脉，
 * 以有效电压档 1A 从 GT 地下流体表抽取已配置维度的流体
 * （对比原版 {@code MTEOilDrillBase}）。
 * 结构为 {@code MTEDrillerBase} 的 1:1 复刻（3x3x7）；星球/流体/钻头选择见 {@link #createTooltip()}。
 *
 * @param <T> 泛型多方块基类的自身类型
 */
@IMetaTileEntity.SkipGenerateDescription
public abstract class MTEVoidFluidDrillerBase<T extends MTEVoidFluidDrillerBase<T>> extends MTEEnhancedMultiBlockBase<T>
    implements ISurvivalConstructable {

    public static final int CYCLE_TICKS = 100;
    public static final int BASE_OUTPUT_MB = DrillProduction.BASE_OUTPUT_MB;
    public static final double DRILL_CONSUMPTION_CHANCE = 0.001;

    protected static final String STRUCTURE_PIECE_MAIN = "main";

    /** 机器档阶梯（GT 电压索引 LV..UV），只确定机器阶级；电压加成另按实际供电档位计算。 */
    private static final int[] TIER_LADDER = { LV, MV, HV, LuV, UV };

    /**
     * 产物账目：不超过单个 FluidStack 上限的周期沿用 GT 原生输出；更大的周期记为在制产量，完工后分片交付。
     * 待排队列另兼容旧存档的 long 在制产量。
     */
    private final PendingDrillOutputs outputs = new PendingDrillOutputs("vmdDrillerInFlight", "vmdDrillerPending");

    // GUI 显示状态，在 drawTexts() 中通过 FakeSyncWidget 同步。
    private String displayDimensionAbbr = "";
    private String displayFluidKey = "";
    private String displayDrillMaterial = "";

    protected int casingTextureIndex;

    public MTEVoidFluidDrillerBase(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
        casingTextureIndex = getControllerTextureIndex();
    }

    public MTEVoidFluidDrillerBase(String aName) {
        super(aName);
        casingTextureIndex = getControllerTextureIndex();
    }

    // ==== 阶段配置，由五台具体机器各自实现 ====

    public abstract ItemList getCasingBlock();

    public abstract Materials getFrameMaterial();

    /** 机器档位（LV..UV，即 {@link #TIER_LADDER} 的五档）；决定产量公式的机器档项（EU/t 不随机器档位，见 checkProcessing）。 */
    protected abstract int getMinTier();

    /**
     * 控制器正面贴图索引，兼作仓体基础机壳贴图。实现须取自 {@code Casings.XxxCasing.getTextureId()}：
     * {@code GTUtility.getCasingTextureIndex} 对 meta 0 的层级机壳返回 0，违反
     * {@code casingIndex > 0} 契约（结构投影仪构建即抛 IllegalArgumentException）。
     */
    protected abstract int getControllerTextureIndex();

    // ==== 结构：MTEDrillerBase 1:1 复刻，机壳/框架随阶段变化 ====

    /** 结构定义按具体类仅构建一次并缓存（GT5u MTEDrillerBase 约定）；蓝图投影仪等外部调用方会高频读取。 */
    private static final Map<Class<?>, IStructureDefinition<?>> STRUCTURE_DEFINITIONS = new ConcurrentHashMap<>();

    @Override
    public IStructureDefinition<T> getStructureDefinition() {
        return cachedStructureDefinition();
    }

    @SuppressWarnings("unchecked")
    private IStructureDefinition<T> cachedStructureDefinition() {
        return (IStructureDefinition<T>) STRUCTURE_DEFINITIONS
            .computeIfAbsent(getClass(), k -> buildBaseStructureDefinition((Class<T>) k));
    }

    private IStructureDefinition<T> buildBaseStructureDefinition(Class<T> clazz) {
        return StructureDefinition.<T>builder()
            .addShape(
                STRUCTURE_PIECE_MAIN,
                transpose(
                    new String[][] { { "   ", " f ", "   " }, { "   ", " f ", "   " }, { "   ", " f ", "   " },
                        { " f ", "fcf", " f " }, { " f ", "fcf", " f " }, { " f ", "fcf", " f " },
                        { "b~b", "bbb", "bbb" } }))
            .addElement('f', ofFrame(getFrameMaterial()))
            .addElement(
                'c',
                ofBlock(
                    getCasingBlock().getBlock(),
                    getCasingBlock().get(0)
                        .getItemDamage()))
            .addElement(
                'b',
                buildHatchAdder(clazz).atLeastList(getAllowedHatches())
                    .hint(1)
                    .casingIndex(casingTextureIndex)
                    .buildAndChain(
                        getCasingBlock().getBlock(),
                        getCasingBlock().get(0)
                            .getItemDamage()))
            .build();
    }

    @Override
    public void construct(ItemStack stackSize, boolean hintsOnly) {
        buildPiece(STRUCTURE_PIECE_MAIN, stackSize, hintsOnly, 1, 6, 0);
    }

    @Override
    public int survivalConstruct(ItemStack stackSize, int elementBudget, ISurvivalBuildEnvironment env) {
        if (mMachine) return -1;
        return survivalBuildPiece(STRUCTURE_PIECE_MAIN, stackSize, 1, 6, 0, elementBudget, env, false, true);
    }

    /** 本机不继承 GT 的扩展供电基类，结构重扫时须自行释放上次收集的异构能源仓。 */
    @Override
    public void clearHatches() {
        super.clearHatches();
        mExoticEnergyHatches.clear();
    }

    @Override
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        if (!checkPiece(STRUCTURE_PIECE_MAIN, 1, 6, 0, errors)) return;
        checkHatches(errors);
        // 能源仓 ≥LV 即可开工（GT 本身不限制能源仓档位）；EU/t 与产量均由有效电压档驱动。
        if (getMaxEnergyHatchTier() < LV) {
            errors.add(StructureErrors.energyHatchTierTooLow(LV));
        }
    }

    protected void checkHatches(List<StructureError> errors) {
        // checkHasAnyEnergy：普通仓与异构仓（多安/无线/激光隧道）任一非空即通过，仅摆异构仓不误报。
        checkHasAnyEnergy(errors);
        checkOneMaintenanceHatch(errors);
        checkHasOutputHatch(errors);
        checkHasInputBus(errors);
    }

    /** 普通仓与异构仓统一抽电，多安/隧道仓的储能才能被取用（对齐 EX 矿机）。 */
    @Override
    public boolean drainEnergyInput(long aEU) {
        return ExoticEnergyInputHelper.drainEnergy(aEU, Iterables.concat(mEnergyHatches, mExoticEnergyHatches));
    }

    /**
     * 允许摆入结构槽位的仓体类型：能源仓（含多安/无线/激光隧道）、输出仓、输入/输出总线与维护仓。
     * 不含流体输入仓——本机直接从地下流体表抽取，不接收任何外部流体。
     */
    protected List<IHatchElement<? super T>> getAllowedHatches() {
        return ImmutableList.of(OutputHatch, InputBus, OutputBus, Maintenance, Energy.or(ExoticEnergy));
    }

    @Override
    protected IAlignmentLimits getInitialAlignmentLimits() {
        // 不可旋转、不得朝上/朝下，与 MTEDrillerBase 一致。
        return (d, r, f) -> (d.flag & (ForgeDirection.UP.flag | ForgeDirection.DOWN.flag)) == 0 && r.isNotRotated()
            && !f.isVerticallyFliped();
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity aBaseMetaTileEntity, ForgeDirection side, ForgeDirection aFacing,
        int colorIndex, boolean aActive, boolean redstoneLevel) {
        if (side == aFacing) {
            if (aActive) return new ITexture[] { getCasingTextureForId(casingTextureIndex), TextureFactory.builder()
                .addIcon(OVERLAY_FRONT_OIL_DRILL_ACTIVE)
                .extFacing()
                .build(),
                TextureFactory.builder()
                    .addIcon(OVERLAY_FRONT_OIL_DRILL_ACTIVE_GLOW)
                    .extFacing()
                    .glow()
                    .build() };
            return new ITexture[] { getCasingTextureForId(casingTextureIndex), TextureFactory.builder()
                .addIcon(OVERLAY_FRONT_OIL_DRILL)
                .extFacing()
                .build(),
                TextureFactory.builder()
                    .addIcon(OVERLAY_FRONT_OIL_DRILL_GLOW)
                    .extFacing()
                    .glow()
                    .build() };
        }
        return new ITexture[] { getCasingTextureForId(casingTextureIndex) };
    }

    // ==== 配方逻辑 ====

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        outputs.save(tag);
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        outputs.load(tag);
        // 同时保存了两种表示时（旧存档），以完整的 long 产量为准，避免 GT 抢先统计并交付旧数组。
        if (outputs.hasInFlight()) mOutputFluids = null;
    }

    @Override
    public void stopMachine(@NotNull ShutDownReason reason) {
        outputs.cancel();
        super.stopMachine(reason);
        markDirty();
    }

    @Override
    protected void runMachine(IGregTechTileEntity tile, long tick) {
        super.runMachine(tile, tick);
        // 禁用新配方时也重试。完工钩子若已排过，本 tick 不再获得第二份预算。
        if (!outputs.isEmpty() && outputs.drain(tick, getOutputHatches())) {
            markDirty();
            if (outputs.isEmpty()) scheduleRecipeCheckImmediate();
        }
    }

    /** GT 已完成生产统计，将原生输出一次性转入待排队列，不再调用父类向仓输出。 */
    @Override
    protected boolean addFluidOutputs(@NotNull FluidStack[] outputFluids) {
        outputs.complete(outputFluids, protectsExcessFluid());
        return outputs.isEmpty();
    }

    @Override
    protected void outputAfterRecipe() {
        // 自管 long 周期在此转待排并补记产量；原生周期已由 GT 统计入队，没有第二份在制记录。
        final DrillFluidOutput completed = outputs.finish(protectsExcessFluid());
        if (completed != null) recordFluidProduction(completed);
        // GT 随即检查下一轮配方；仓可接收时不额外插入空闲 tick。
        if (!outputs.isEmpty()) {
            outputs.drain(getBaseMetaTileEntity().getTimer(), getOutputHatches());
            markDirty();
        }
    }

    /** 自管周期完工时只补记流体产量：周期能耗已由 GT 按 mEUt 记入无人机统计，不重复写入。 */
    private void recordFluidProduction(@NotNull DrillFluidOutput completed) {
        if (mMaintenanceHatches.isEmpty() || !(mMaintenanceHatches.get(0) instanceof MTEHatchDroneDownLink link)) {
            return;
        }
        final MTEDroneCentre centre = link.getCentre();
        if (centre == null) return;
        final ProductionRecord recorder = centre.productionDataRecorder;
        if (!recorder.isActive()) return;
        DrillProduction.recordFluidCycle(
            (DrillProductionRecordInvoker) recorder,
            completed.productionKey(),
            completed.remaining());
    }

    @Override
    protected @NotNull DrillOutputGui getGui() {
        return new DrillOutputGui(this, outputs::remaining, outputs::inFlight)
            .detail("vmd.gui.planet", () -> displayDimensionAbbr, this::resolvePlanetDisplayName)
            .detail("vmd.gui.fluid", this::fluidDisplayKey, this::resolveFluidDisplayName)
            .detail("vmd.gui.drill", () -> displayDrillMaterial, this::resolveDrillDisplayName);
    }

    @Override
    public @NotNull CheckRecipeResult checkProcessing() {
        if (!outputs.isEmpty()) {
            mEUt = 0;
            mMaxProgresstime = 0;
            return SimpleCheckRecipeResult.ofFailure("vmd_output_full");
        }
        // 每次检查只取一次快照，避免结构校验后能源仓失效导致负下标或产量与耗电档位不一致。
        final int energyTier = getMaxEnergyHatchTier();
        if (!DrillProduction.hasPowerTier(energyTier)) {
            mEUt = 0;
            mMaxProgresstime = 0;
            return CheckRecipeResultRegistry.insufficientPower(GTValues.V[LV]);
        }
        final GTUODimension dimension = resolveTargetDimension();
        final List<GTUOFluid> candidates = VoidFluidTableHelper.getFluidCandidates(dimension);
        if (candidates.isEmpty()) {
            mEUt = 0;
            mMaxProgresstime = 0;
            stopMachine(ShutDownReasonRegistry.NONE);
            return SimpleCheckRecipeResult.ofFailurePersistOnShutdown("vmd_no_fluid_data");
        }

        // 电路配置 1..N 选择候选列表第 N 项，顺序与 NEI 一致。
        final List<ItemStack> inputs = IntegratedCircuitInputs.busInputs(getStoredInputs(), getControllerSlot());
        final int circuitConfig = IntegratedCircuitInputs.readFirstConfig(inputs);
        if (circuitConfig < 1) {
            mEUt = 0;
            mMaxProgresstime = 0;
            return SimpleCheckRecipeResult.ofFailure("vmd_circuit_required");
        }
        if (circuitConfig > candidates.size()) {
            // 与"未插电路"区分，给出针对性提示。
            mEUt = 0;
            mMaxProgresstime = 0;
            return SimpleCheckRecipeResult.ofFailure("vmd_circuit_out_of_range");
        }
        final GTUOFluid selectedFluid = candidates.get(circuitConfig - 1);
        final Fluid fluid = selectedFluid.getFluid();

        final DrillSelection drill = DrillSelection.findDrill(inputs);
        final long amount = computeOutputAmount(energyTier, drill == null ? -1 : drill.rung);
        // 整周期可能超过单仓上限，两种周期都只要求真实仓能接收 1 mB。
        if (protectsExcessFluid() && !DrillFluidOutput.hasSpace(fluid, getOutputHatches())) {
            mEUt = 0;
            mMaxProgresstime = 0;
            return SimpleCheckRecipeResult.ofFailure("vmd_output_full");
        }

        if (amount <= Integer.MAX_VALUE) {
            // 单个 FluidStack 可表示时沿用 GT 原生周期：统计、GUI、WAILA 与 GT 存档均读取这同一笔周期产量。
            mOutputFluids = new FluidStack[] { new FluidStack(fluid, (int) amount) };
        } else {
            // 超过 int 上限：GT 只记能耗，整周期产量由控制器自管，完工后分片交付并补记流体。
            mOutputFluids = null;
            outputs.start(new FluidStack(fluid, 1), amount);
        }
        // EUt 按有效电压档收 1A（GTValues.V 表，LV=32 至 UHV=2097152，更高档顺延）。
        mEUt = (int) -GTValues.V[energyTier];
        mMaxProgresstime = CYCLE_TICKS;
        mEfficiency = getCurrentEfficiency(null);
        mEfficiencyIncrease = 10000;

        final String selectedDimensionAbbr = resolveDisplayedAbbr(dimension);
        displayDimensionAbbr = selectedDimensionAbbr == null ? "" : selectedDimensionAbbr;
        displayFluidKey = fluid.getUnlocalizedName();
        displayDrillMaterial = drill == null ? "" : drill.materialName;

        // 周期成功启动时才判定消耗；须在配方窗口内扣减，ME 总线关窗时结算差额（见 DrillSelection）。
        if (drill != null) {
            drill.consumeIfRolled(DRILL_CONSUMPTION_CHANCE, this);
        }

        return SimpleCheckRecipeResult.ofSuccess("vmd_drilling");
    }

    /** 以 long 计算完整周期产量；不超过 int 上限时才转换为 GT 原生输出。 */
    protected long computeOutputAmount(int energyTier, int drillRung) {
        return DrillProduction.fluidAmount(getMachineRung(), energyTier, drillRung);
    }

    // ==== 维度、流体、能源仓与钻头的解析辅助 ====

    /** 有效电压档：普通仓与异构仓统一折算，无有效仓 -1（见 {@link EnergyHatchTiers}）；产量电压项与耗电均消费本档。 */
    private int getMaxEnergyHatchTier() {
        return EnergyHatchTiers.effectiveTier(mEnergyHatches, mExoticEnergyHatches);
    }

    /** 机器档位：本机 {@link #getMinTier()} 在 {@link #TIER_LADDER} 中的位置（LV=0..UV=4）。 */
    private int getMachineRung() {
        for (int rung = 0; rung < TIER_LADDER.length; rung++) {
            if (getMinTier() == TIER_LADDER[rung]) return rung;
        }
        // 五台具体机器的 getMinTier() 均取自 TIER_LADDER，此分支不可达；触发即为档位配置错误。
        throw new IllegalStateException("Machine tier is not on the driller tier ladder: " + getMinTier());
    }

    /** 目标维度：控制器槽位的维度显示方块优先，无效物品忽略后回退机器所在维度。 */
    @Nullable
    protected GTUODimension resolveTargetDimension() {
        final ItemStack planet = getControllerSlot();
        if (planet != null) {
            final String abbr = ItemDimensionDisplay.getDimension(planet);
            if (abbr != null) return VoidFluidTableHelper.findDimensionByAbbr(abbr);
        }
        return GTMod.proxy.mUndergroundOil.GetDimension(getBaseMetaTileEntity().getWorld().provider.dimensionId);
    }

    @Nullable
    private String resolveDisplayedAbbr(@Nullable GTUODimension dimension) {
        return VoidFluidTableHelper.getAbbrOfDimension(dimension);
    }

    // ==== GUI 与工具提示 ====

    @Override
    protected void drawTexts(DynamicPositionedColumn screenElements, SlotWidget inventorySlot) {
        super.drawTexts(screenElements, inventorySlot);

        screenElements
            .widget(
                TextWidget.dynamicString(
                    () -> StatCollector
                        .translateToLocalFormatted("vmd.gui.planet", resolvePlanetDisplayName(displayDimensionAbbr)))
                    .setTextAlignment(Alignment.CenterLeft)
                    .setDefaultColor(COLOR_TEXT_WHITE.get()))
            .widget(new FakeSyncWidget.StringSyncer(() -> displayDimensionAbbr, val -> displayDimensionAbbr = val));
        screenElements
            .widget(
                TextWidget
                    .dynamicString(
                        () -> StatCollector
                            .translateToLocalFormatted("vmd.gui.fluid", resolveFluidDisplayName(displayFluidKey)))
                    .setTextAlignment(Alignment.CenterLeft)
                    .setDefaultColor(COLOR_TEXT_WHITE.get()))
            .widget(new FakeSyncWidget.StringSyncer(this::fluidDisplayKey, val -> displayFluidKey = val));
        screenElements
            .widget(
                TextWidget
                    .dynamicString(
                        () -> StatCollector
                            .translateToLocalFormatted("vmd.gui.drill", resolveDrillDisplayName(displayDrillMaterial)))
                    .setTextAlignment(Alignment.CenterLeft)
                    .setDefaultColor(COLOR_TEXT_WHITE.get()))
            .widget(new FakeSyncWidget.StringSyncer(() -> displayDrillMaterial, val -> displayDrillMaterial = val));
    }

    /** 星球行：所选维度的本地化名称，或机器所在维度的名称。 */
    private String resolvePlanetDisplayName(String displayDimensionAbbr) {
        if (!displayDimensionAbbr.isEmpty()) {
            final String internal = DimensionHelper.ABBR_TO_INTERNAL.get(displayDimensionAbbr);
            if (internal != null) return DimensionHelper.getDimLocalizedName(internal);
        }
        if (getBaseMetaTileEntity() != null && getBaseMetaTileEntity().getWorld() != null) {
            return getBaseMetaTileEntity().getWorld().provider.getDimensionName();
        }
        return StatCollector.translateToLocal("vmd.gui.planet.unknown");
    }

    /**
     * 流体行的同步源。displayFluidKey 不入存档，自管周期在重载后没有原生输出可读，
     * 此时回退到在制流体的注册名，避免流体行误显示为"无"。
     */
    private String fluidDisplayKey() {
        if (!displayFluidKey.isEmpty()) return displayFluidKey;
        final DrillFluidOutput inFlight = outputs.inFlight();
        return inFlight == null ? ""
            : inFlight.fluidType()
                .getUnlocalizedName();
    }

    /** 流体行：本周期由编程电路选定的流体本地化名称；机器尚未运行时显示"无"。 */
    private String resolveFluidDisplayName(String displayFluidKey) {
        if (displayFluidKey.isEmpty()) return StatCollector.translateToLocal("vmd.gui.fluid.none");
        return StatCollector.translateToLocal(displayFluidKey);
    }

    /** 钻头行：总线中钻头的材质名称与阶级加成（x2^(阶级+1)），或"无"标签。 */
    private String resolveDrillDisplayName(String displayDrillMaterial) {
        if (displayDrillMaterial.isEmpty()) return StatCollector.translateToLocal("vmd.gui.drill.none");
        for (int rung = 0; rung < DrillSelection.DRILL_MATERIALS.size(); rung++) {
            final Materials material = DrillSelection.DRILL_MATERIALS.get(rung);
            if (material.mName.equals(displayDrillMaterial)) {
                return material.mDefaultLocalName + " (x" + DrillSelection.bonus(rung) + ")";
            }
        }
        return displayDrillMaterial;
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        final MultiblockTooltipBuilder tt = new MultiblockTooltipBuilder();
        tt.addMachineType(StatCollector.translateToLocal("vmd.mbtt.machine_type"))
            .addInfo(StatCollector.translateToLocal("vmd.mbtt.info.1"))
            .addInfo(StatCollector.translateToLocal("vmd.mbtt.info.2"))
            .addInfo(StatCollector.translateToLocal("vmd.mbtt.info.3"))
            .addInfo(StatCollector.translateToLocal("vmd.mbtt.info.4"))
            .addInfo(StatCollector.translateToLocal("vmd.mbtt.info.5"))
            .addInfo(StatCollector.translateToLocal("vmd.mbtt.info.6"))
            .addInfo(StatCollector.translateToLocal("vmd.mbtt.info.7"))
            .addInfo(StatCollector.translateToLocal("vmd.mbtt.info.8"))
            .addSupportMultiAmp()
            .beginStructureBlock(3, 7, 3, false)
            .addController(StatCollector.translateToLocal("vmd.mbtt.structure.front_bottom_center"))
            .addCasing("3", StatCollector.translateToLocal("vmd.mbtt.structure.center_shaft_frame"), false)
            .addCasing(
                "12",
                StatCollector.translateToLocalFormatted(
                    "vmd.mbtt.structure.frame",
                    GTOreDictUnificator.get(OrePrefixes.frameGt, getFrameMaterial(), 1)
                        .getDisplayName()),
                false)
            .addCasing(
                "3-7",
                getCasingBlock().get(0)
                    .getDisplayName(),
                false)
            .addEnergyHatch(
                "1+",
                StatCollector
                    .translateToLocalFormatted("vmd.mbtt.structure.any_bottom_casing_min_tier", GTValues.VN[LV]),
                1)
            .addMaintenanceHatch("1", StatCollector.translateToLocal("vmd.mbtt.structure.any_bottom_casing"), 1)
            .addInputBus("1+", StatCollector.translateToLocal("vmd.mbtt.structure.input_bus"), 1)
            .addOutputBus("0-1", StatCollector.translateToLocal("vmd.mbtt.structure.output_bus"), 1)
            .addOutputHatch("1+", StatCollector.translateToLocal("vmd.mbtt.structure.output_hatch"), 1)
            .toolTipFinisher();
        return tt;
    }

    // ==== 多方块基类要求的样板代码 ====

    @Override
    public RecipeMap<?> getRecipeMap() {
        return VmdRecipeMaps.voidFluidDrillerRecipes;
    }

    @Override
    public int getMaxEfficiency(ItemStack aStack) {
        return 10000;
    }

    @Override
    public boolean isCorrectMachinePart(ItemStack aStack) {
        return true;
    }

    @Override
    public int getDamageToComponent(ItemStack aStack) {
        return 0;
    }

    @Override
    public boolean supportsBatchMode() {
        // 产出由有效电压档与机器档位决定，批量模式对本机无意义，禁用。
        return false;
    }

    @Override
    public boolean supportsSingleRecipeLocking() {
        return false;
    }

    // ==== GT5u 销毁模式（Voiding Mode）====

    @Override
    public boolean supportsVoidProtection() {
        // 销毁档丢弃仓拒收的余量；保护档满仓不启动，完工后仓满则保存余量重试。
        return true;
    }

    @Override
    public Set<VoidingMode> getAllowedVoidingModes() {
        // 无物品输出，仅暴露流体两档（先例 MTEFusionComputer）。
        return VoidingMode.FLUID_ONLY_MODES;
    }

    @Override
    public VoidingMode getDefaultVoidingMode() {
        // 默认销毁过量流体：VOID_NONE 会让输出仓满时停待，与纯流体产出的本机行为不符。
        return VoidingMode.VOID_FLUID;
    }
}
