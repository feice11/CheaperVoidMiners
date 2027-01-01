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
import gregtech.api.metatileentity.implementations.MTEExtendedPowerMultiBlockBase;
import gregtech.api.objects.GTUODimension;
import gregtech.api.objects.GTUOFluid;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrors;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.shutdown.ShutDownReason;
import gregtech.api.util.shutdown.ShutDownReasonRegistry;
import gregtech.common.tileentities.machines.multi.drone.MTEDroneCentre;
import gregtech.common.tileentities.machines.multi.drone.MTEHatchDroneDownLink;
import gtneioreplugin.plugin.item.ItemDimensionDisplay;
import gtneioreplugin.util.DimensionHelper;

/**
 * 虚空流体钻机的基类，结构与 GT 的 {@code MTEDrillerBase} 相同。
 * 从 GT 的地下流体表取得流体，不消耗区块储量。产量见 {@link DrillProduction}，供电见 {@link ExMinerPower}。
 */
@IMetaTileEntity.SkipGenerateDescription
public abstract class MTEVoidFluidDrillerBase<T extends MTEVoidFluidDrillerBase<T>>
    extends MTEExtendedPowerMultiBlockBase<T> implements ISurvivalConstructable {

    public static final int CYCLE_TICKS = 100;
    public static final int BASE_OUTPUT_MB = DrillProduction.BASE_OUTPUT_MB;
    public static final double DRILL_CONSUMPTION_CHANCE = 0.001;

    protected static final String STRUCTURE_PIECE_MAIN = "main";

    /** 五种机型对应的电压档，只决定基础产量。 */
    private static final int[] TIER_LADDER = { LV, MV, HV, LuV, UV };

    /** 单批产量超过 int 上限时，由它代替 mOutputFluids 记录。完工后所有流体都经它排出。 */
    private final PendingDrillOutputs outputs = new PendingDrillOutputs("vmdDrillerInFlight", "vmdDrillerPending");

    // 旧界面显示用，在 drawTexts() 中同步。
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

    // ==== 各机型的参数 ====

    public abstract ItemList getCasingBlock();

    public abstract Materials getFrameMaterial();

    /** 机型对应的电压档，不影响耗电。 */
    protected abstract int getMinTier();

    /**
     * 控制器和仓室的贴图编号，用 {@code Casings.XxxCasing.getTextureId()} 取得。
     * 不能用 {@code GTUtility.getCasingTextureIndex}，它对部分机械方块返回 0，投影仪会报错。
     */
    protected abstract int getControllerTextureIndex();

    // ==== 结构 ====

    /** 每种机型只建一次结构定义，投影仪等会频繁读取。 */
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

    @Override
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        if (!checkPiece(STRUCTURE_PIECE_MAIN, 1, 6, 0, errors)) return;
        checkHatches(errors);
        // 一个普通 LV 能源仓（2A）就够。
        if (getMaxEnergyHatchTier() < LV) {
            errors.add(StructureErrors.energyHatchTierTooLow(LV));
        }
    }

    protected void checkHatches(List<StructureError> errors) {
        // 普通或多安能源仓有一个就行。
        checkHasAnyEnergy(errors);
        checkOneMaintenanceHatch(errors);
        checkHasOutputHatch(errors);
        checkHasInputBus(errors);
    }

    /** 本机不需要输入仓。 */
    protected List<IHatchElement<? super T>> getAllowedHatches() {
        return ImmutableList.of(OutputHatch, InputBus, OutputBus, Maintenance, Energy.or(ExoticEnergy));
    }

    @Override
    protected IAlignmentLimits getInitialAlignmentLimits() {
        // 与 MTEDrillerBase 相同，不能旋转，也不能朝上或朝下。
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

    // ==== 运行 ====

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        outputs.save(tag);
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        // GT 的两层父类从同一个键分别读出 int 和 long。清掉 int，避免耗电统计两次。
        mEUt = 0;
        outputs.load(tag);
        // 旧存档可能两种产量都有，以 long 为准，避免重复输出。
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
        // 关机后也要继续排出。同一 tick 内只会排一次。
        if (!outputs.isEmpty() && outputs.drain(tick, getOutputHatches())) {
            markDirty();
            if (outputs.isEmpty()) scheduleRecipeCheckImmediate();
        }
    }

    /** GT 已经统计过产量，这里只接管输出。 */
    @Override
    protected boolean addFluidOutputs(@NotNull FluidStack[] outputFluids) {
        outputs.complete(outputFluids, protectsExcessFluid());
        return outputs.isEmpty();
    }

    @Override
    protected void outputAfterRecipe() {
        // 每次运行只记录一次，继续排出时不再记录。
        recordProduction(outputs.finish(protectsExcessFluid()));
        lEUt = 0;
        // GT 马上会检查下一次运行，先排出可以省下一个空闲 tick。
        if (!outputs.isEmpty()) {
            outputs.drain(getBaseMetaTileEntity().getTimer(), getOutputHatches());
            markDirty();
        }
    }

    /** 向维护仓连接的无人机中心补记。 */
    private void recordProduction(@Nullable DrillFluidOutput completed) {
        if (mMaintenanceHatches.isEmpty() || !(mMaintenanceHatches.get(0) instanceof MTEHatchDroneDownLink link)) {
            return;
        }
        final MTEDroneCentre centre = link.getCentre();
        if (centre == null) return;
        VoidFluidDrillerPower.recordCycle(centre.productionDataRecorder, lEUt, mMaxProgresstime, completed);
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
        lEUt = 0;
        mMaxProgresstime = 0;
        if (!outputs.isEmpty()) {
            return SimpleCheckRecipeResult.ofFailure("vmd_output_full");
        }
        // 只读取一次，避免中途能源仓变化，使产量和耗电不一致。
        final int energyTier = DrillProduction.usefulTier(getMachineRung(), getMaxEnergyHatchTier());
        if (!DrillProduction.hasPowerTier(energyTier)) {
            return CheckRecipeResultRegistry.insufficientPower(ExMinerPower.requiredEuPerTick(LV));
        }
        final GTUODimension dimension = resolveTargetDimension();
        final List<GTUOFluid> candidates = VoidFluidTableHelper.getFluidCandidates(dimension);
        if (candidates.isEmpty()) {
            stopMachine(ShutDownReasonRegistry.NONE);
            return SimpleCheckRecipeResult.ofFailurePersistOnShutdown("vmd_no_fluid_data");
        }

        // 编号的顺序与 NEI 相同。
        final List<ItemStack> inputs = IntegratedCircuitInputs.busInputs(getStoredInputs(), getControllerSlot());
        final int circuitConfig = IntegratedCircuitInputs.readFirstConfig(inputs);
        if (circuitConfig < 1) {
            return SimpleCheckRecipeResult.ofFailure("vmd_circuit_required");
        }
        if (circuitConfig > candidates.size()) {
            return SimpleCheckRecipeResult.ofFailure("vmd_circuit_out_of_range");
        }
        final GTUOFluid selectedFluid = candidates.get(circuitConfig - 1);
        final Fluid fluid = selectedFluid.getFluid();

        final DrillSelection drill = DrillSelection.findDrill(inputs);
        final long amount = computeOutputAmount(energyTier, drill == null ? -1 : drill.rung);
        // 能装下 1 mB 就可以启动。
        if (protectsExcessFluid() && !DrillFluidOutput.hasSpace(fluid, getOutputHatches())) {
            return SimpleCheckRecipeResult.ofFailure("vmd_output_full");
        }

        if (amount <= Integer.MAX_VALUE) {
            // 不超过 int 上限时交给 GT，统计和界面都由 GT 处理。
            mOutputFluids = new FluidStack[] { new FluidStack(fluid, (int) amount) };
        } else {
            mOutputFluids = null;
            outputs.start(new FluidStack(fluid, 1), amount);
        }
        // 负数表示耗电。MAX 的 2A 超过 int，必须用 long。
        lEUt = VoidFluidDrillerPower.signedEuPerTick(energyTier);
        mMaxProgresstime = CYCLE_TICKS;
        mEfficiency = getCurrentEfficiency(null);
        mEfficiencyIncrease = 10000;

        final String selectedDimensionAbbr = resolveDisplayedAbbr(dimension);
        displayDimensionAbbr = selectedDimensionAbbr == null ? "" : selectedDimensionAbbr;
        displayFluidKey = fluid.getUnlocalizedName();
        displayDrillMaterial = drill == null ? "" : drill.materialName;

        // 必须在配方处理期间消耗，见 DrillSelection。
        if (drill != null) {
            drill.consumeIfRolled(DRILL_CONSUMPTION_CHANCE, this);
        }

        return SimpleCheckRecipeResult.ofSuccess("vmd_drilling");
    }

    @Override
    protected long getActualEnergyUsage() {
        return VoidFluidDrillerPower.actualEuPerTick(lEUt, mEfficiency);
    }

    protected long computeOutputAmount(int energyTier, int drillRung) {
        return DrillProduction.fluidAmount(getMachineRung(), energyTier, drillRung);
    }

    // ==== 读取维度、能源仓和机型 ====

    /** 能持续供应 2A 的最高电压档，没有时为 -1。 */
    private int getMaxEnergyHatchTier() {
        return EnergyHatchTiers.effectiveTier(mEnergyHatches, mExoticEnergyHatches);
    }

    /** 机型的阶级，从 0 开始。 */
    private int getMachineRung() {
        for (int rung = 0; rung < TIER_LADDER.length; rung++) {
            if (getMinTier() == TIER_LADDER[rung]) return rung;
        }
        throw new IllegalStateException("Machine tier is not on the driller tier ladder: " + getMinTier());
    }

    /** 控制器槽里的维度方块优先，没有或无效时用所在维度。 */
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

    // ==== 界面和提示 ====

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

    /** 没有指定维度时显示所在维度。 */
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

    /** displayFluidKey 不存档，读档后从正在生产的流体取得，避免显示成“无”。 */
    private String fluidDisplayKey() {
        if (!displayFluidKey.isEmpty()) return displayFluidKey;
        final DrillFluidOutput inFlight = outputs.inFlight();
        return inFlight == null ? ""
            : inFlight.fluidType()
                .getUnlocalizedName();
    }

    private String resolveFluidDisplayName(String displayFluidKey) {
        if (displayFluidKey.isEmpty()) return StatCollector.translateToLocal("vmd.gui.fluid.none");
        return StatCollector.translateToLocal(displayFluidKey);
    }

    /** 材质名和产量倍率。 */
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

    // ==== 基类要求的方法 ====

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
        // 产量只取决于机型、电压和钻头，不需要批处理。
        return false;
    }

    @Override
    public boolean supportsSingleRecipeLocking() {
        return false;
    }

    // ==== 销毁模式 ====

    @Override
    public boolean supportsVoidProtection() {
        return true;
    }

    @Override
    public Set<VoidingMode> getAllowedVoidingModes() {
        // 本机只产出流体。
        return VoidingMode.FLUID_ONLY_MODES;
    }

    @Override
    public VoidingMode getDefaultVoidingMode() {
        // 默认销毁装不下的流体，输出仓满了也不会停机。
        return VoidingMode.VOID_FLUID;
    }
}
