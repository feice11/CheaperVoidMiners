package com.jdz.vmd.common.tileentities;

import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofBlock;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofChain;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.onElementPass;
import static gregtech.api.enums.HatchElement.Energy;
import static gregtech.api.enums.HatchElement.ExoticEnergy;
import static gregtech.api.enums.HatchElement.InputBus;
import static gregtech.api.enums.HatchElement.Maintenance;
import static gregtech.api.enums.HatchElement.OutputHatch;
import static gregtech.api.util.GTStructureUtility.activeCoils;
import static gregtech.api.util.GTStructureUtility.buildHatchAdder;
import static gregtech.api.util.GTStructureUtility.ofCoil;
import static gregtech.api.util.GTStructureUtility.ofFrame;

import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizon.structurelib.alignment.IAlignmentLimits;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.jdz.vmd.api.recipe.VmdRecipeMaps;
import com.jdz.vmd.mixin.mixins.DrillProductionRecordInvoker;

import bartworks.system.material.WerkstoffLoader;
import gregtech.api.GregTechAPI;
import gregtech.api.enums.HatchElement;
import gregtech.api.enums.HeatingCoilLevel;
import gregtech.api.enums.Materials;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEExtendedPowerMultiBlockBase;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrors;
import gregtech.api.util.GTModHandler;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.shutdown.ShutDownReason;
import gregtech.common.misc.GTStructureChannels;
import gregtech.common.tileentities.machines.multi.drone.MTEHatchDroneDownLink;
import gtnhintergalactic.client.IGTextures;

/**
 * 地表行星气体钻机，由 GT 的 {@code MTEPlanetaryGasSiphon} 改来，结构相同，区别如下。
 * <ul>
 * <li>不需要空间站，也没有区块加载功能。</li>
 * <li>用编程电路选择气体，编号见 {@link PlanetaryGasTableHelper}。</li>
 * <li>能源仓的最高电压须达到行星等级，每高一档产量 ×2，最高 ×48。</li>
 * <li>供电和超频见 {@link GasSiphonPower}，钻头见 {@link DrillSelection}。</li>
 * <li>周期和产量按 200/9 放大，平均速度与旧版的 9 tick 周期相同。</li>
 * </ul>
 */
@IMetaTileEntity.SkipGenerateDescription
@IMetaTileEntity.SkipGenerateName
public class MTESurfacePlanetaryGasSiphon extends MTEExtendedPowerMultiBlockBase<MTESurfacePlanetaryGasSiphon>
    implements ISurvivalConstructable {

    private static final Logger LOG = LogManager.getLogger("CheaperVoidMiners");

    private static final String STRUCTURE_PIECE_MAIN = "main";
    private static final int OFFSET_X = 6;
    private static final int OFFSET_Y = 7;
    private static final int OFFSET_Z = 5;

    /** 每级深度需要的采矿管道，不消耗。与原版相同，机器和 NEI 共用。 */
    public static final int MINING_PIPES_PER_DEPTH = 64;

    /** 最低级线圈下的周期，机器和 NEI 共用。 */
    public static final int BASE_PROCESS_TIME_TICKS = 200;

    /** 旧版在最低级线圈下的周期。 */
    private static final int LEGACY_BASE_PROCESS_TIME_TICKS = 9;

    /** 每次启动成功时消耗 1 个钻头的概率。 */
    public static final double DRILL_CONSUMPTION_CHANCE = 0.01;

    private static final String IN_FLIGHT_GAS_KEY = "vmdSiphonInFlightGas";
    private static final String PENDING_GAS_KEY = "vmdSiphonPendingGas";

    private HeatingCoilLevel coilLevel;
    private int casingAmount;

    private final PendingDrillOutputs outputs = new PendingDrillOutputs(IN_FLIGHT_GAS_KEY, PENDING_GAS_KEY);

    /** 与原版结构相同。A 为加热线圈，B 为钨钢框架，C 为虹吸机械方块或仓室，D 为强化镀铑钯机械方块。 */
    private static final IStructureDefinition<MTESurfacePlanetaryGasSiphon> STRUCTURE_DEFINITION = StructureDefinition
        .<MTESurfacePlanetaryGasSiphon>builder()
        .addShape(
            STRUCTURE_PIECE_MAIN,
            new String[][] { { "             ", "             ", "             ", "             ", "             ",
                "             ", "             ", "      C      ", "      C      ", "   CCCACCC   ", "     CAC     ",
                "     CAC     ", "      C      ", "      C      ", "             ", "             ", "             ",
                "             ", "             ", "             ", "             ", "             ", "             " },
                { "             ", "             ", "             ", "             ", "             ", "             ",
                    "             ", "             ", "             ", "  C   B   C  ", "             ",
                    "             ", "             ", "             ", "             ", "             ",
                    "             ", "             ", "             ", "             ", "             ",
                    "             ", "             " },
                { "    CCCCC    ", "             ", "             ", "             ", "             ", "             ",
                    "             ", "             ", "             ", " C    B    C ", "             ",
                    "             ", "             ", "             ", "             ", "             ",
                    "             ", "             ", "             ", "             ", "             ",
                    "             ", "             " },
                { "   C  B  C   ", "             ", "             ", "             ", "             ", "             ",
                    "             ", "             ", "             ", "C     B     C", "             ",
                    "             ", "             ", "             ", "             ", "             ",
                    "             ", "             ", "             ", "             ", "             ",
                    "             ", "             " },
                { "  C   B   C  ", "             ", "             ", "             ", "             ", "             ",
                    "    B   B    ", "    B   B    ", "    B   B    ", "C   B B B   C", "    B   B    ",
                    "    B   B    ", "    B   B    ", "    B   B    ", "    B   B    ", "    B   B    ",
                    "             ", "             ", "             ", "             ", "             ",
                    "             ", "             " },
                { "  C   B   C  ", "      C      ", "      C      ", "     CCC     ", "     CCC     ", "     CCC     ",
                    "     CCC     ", "     C~C     ", "     CCC     ", "C    CCC    C", "C    BCB    C",
                    "C    BCB    C", "     BCB     ", "      C      ", "      C      ", "      C      ",
                    "      C      ", "      B      ", "      B      ", "      B      ", "             ",
                    "             ", "             " },
                { "  CBBBBBBBC  ", "     CCC     ", "     CCC     ", "     C C     ", "     C C     ", "     C C     ",
                    "     C C     ", "C    C C    C", "C    C C    C", "ABBBBC CBBBBA", "A    CCC    A",
                    "A    CCC    A", "C    CCC    C", "C    CCC    C", "     CCC     ", "     CCC     ",
                    "     CCC     ", "     BDB     ", "     BDB     ", "     BDB     ", "      D      ",
                    "      D      ", "      D      " },
                { "  C   B   C  ", "      C      ", "      C      ", "     CCC     ", "     CCC     ", "     CCC     ",
                    "     CCC     ", "     CCC     ", "     CCC     ", "C    CCC    C", "C    BCB    C",
                    "C    BCB    C", "     BCB     ", "      C      ", "      C      ", "      C      ",
                    "      C      ", "      B      ", "      B      ", "      B      ", "             ",
                    "             ", "             " },
                { "  C   B   C  ", "             ", "             ", "             ", "             ", "             ",
                    "    B   B    ", "    B   B    ", "    B   B    ", "C   B B B   C", "    B   B    ",
                    "    B   B    ", "    B   B    ", "    B   B    ", "    B   B    ", "    B   B    ",
                    "             ", "             ", "             ", "             ", "             ",
                    "             ", "             " },
                { "   C  B  C   ", "             ", "             ", "             ", "             ", "             ",
                    "             ", "             ", "             ", "C     B     C", "             ",
                    "             ", "             ", "             ", "             ", "             ",
                    "             ", "             ", "             ", "             ", "             ",
                    "             ", "             " },
                { "    CCCCC    ", "             ", "             ", "             ", "             ", "             ",
                    "             ", "             ", "             ", " C    B    C ", "             ",
                    "             ", "             ", "             ", "             ", "             ",
                    "             ", "             ", "             ", "             ", "             ",
                    "             ", "             " },
                { "             ", "             ", "             ", "             ", "             ", "             ",
                    "             ", "             ", "             ", "  C   B   C  ", "             ",
                    "             ", "             ", "             ", "             ", "             ",
                    "             ", "             ", "             ", "             ", "             ",
                    "             ", "             " },
                { "             ", "             ", "             ", "             ", "             ", "             ",
                    "             ", "      C      ", "      C      ", "   CCCACCC   ", "     CAC     ",
                    "     CAC     ", "      C      ", "      C      ", "             ", "             ",
                    "             ", "             ", "             ", "             ", "             ",
                    "             ", "             " } })
        .addElement('B', ofFrame(Materials.TungstenSteel))
        .addElement('D', ofBlock(WerkstoffLoader.BWBlockCasingsAdvanced, 88))
        .addElement(
            'C',
            ofChain(
                buildHatchAdder(MTESurfacePlanetaryGasSiphon.class)
                    .atLeast(Maintenance, InputBus, OutputHatch, Energy.or(ExoticEnergy))
                    .hint(1)
                    .casingIndex(IGTextures.CASING_INDEX_SIPHON)
                    .build(),
                onElementPass(x -> ++x.casingAmount, ofBlock(GregTechAPI.sBlockCasingsSiphon, 0))))
        .addElement(
            'A',
            GTStructureChannels.HEATING_COIL.use(
                activeCoils(
                    ofCoil(MTESurfacePlanetaryGasSiphon::setCoilLevel, MTESurfacePlanetaryGasSiphon::getCoilLevel))))
        .build();

    public MTESurfacePlanetaryGasSiphon(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    public MTESurfacePlanetaryGasSiphon(String aName) {
        super(aName);
    }

    @Override
    public void construct(ItemStack stackSize, boolean hintsOnly) {
        buildPiece(STRUCTURE_PIECE_MAIN, stackSize, hintsOnly, OFFSET_X, OFFSET_Y, OFFSET_Z);
    }

    @Override
    public int survivalConstruct(ItemStack stack, int elementBudget, ISurvivalBuildEnvironment env) {
        if (mMachine) return -1;
        return survivalBuildPiece(
            STRUCTURE_PIECE_MAIN,
            stack,
            OFFSET_X,
            OFFSET_Y,
            OFFSET_Z,
            elementBudget,
            env,
            false,
            true);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tileEntity) {
        return new MTESurfacePlanetaryGasSiphon(this.mName);
    }

    @Override
    public IStructureDefinition<MTESurfacePlanetaryGasSiphon> getStructureDefinition() {
        return STRUCTURE_DEFINITION;
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity baseMetaTileEntity, ForgeDirection side, ForgeDirection facing,
        int colorIndex, boolean active, boolean redstone) {
        if (side == facing) {
            if (active) return new ITexture[] {
                Textures.BlockIcons.getCasingTextureForId(IGTextures.CASING_INDEX_SIPHON), TextureFactory.builder()
                    .addIcon(IGTextures.SIPHON_OVERLAY_FRONT)
                    .extFacing()
                    .build(),
                TextureFactory.builder()
                    .addIcon(IGTextures.SIPHON_OVERLAY_FRONT_ACTIVE_GLOW)
                    .extFacing()
                    .glow()
                    .build() };
            return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(IGTextures.CASING_INDEX_SIPHON),
                TextureFactory.builder()
                    .addIcon(IGTextures.SIPHON_OVERLAY_FRONT)
                    .extFacing()
                    .build(),
                TextureFactory.builder()
                    .addIcon(IGTextures.SIPHON_OVERLAY_FRONT_GLOW)
                    .extFacing()
                    .glow()
                    .build() };
        }
        return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(IGTextures.CASING_INDEX_SIPHON) };
    }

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

    /** 只有旧存档会走到这里：把 GT 里的产物接过来，再补记耗电。 */
    @Override
    protected boolean addFluidOutputs(@NotNull FluidStack[] oldOutputs) {
        outputs.complete(oldOutputs, protectsExcessFluid());
        recordProduction(null);
        return outputs.isEmpty();
    }

    @Override
    protected void outputAfterRecipe() {
        DrillFluidOutput completed = outputs.finish(protectsExcessFluid());
        if (completed != null) recordProduction(completed);
        // GT 马上会检查下一次运行，先排出可以省下一个空闲 tick。
        if (!outputs.isEmpty()) {
            outputs.drain(getBaseMetaTileEntity().getTimer(), getOutputHatches());
            markDirty();
        }
    }

    /** 向无人机中心补记。completed 为 null 表示 GT 已经统计过产量，只补耗电。 */
    private void recordProduction(@Nullable DrillFluidOutput completed) {
        if (mMaintenanceHatches.isEmpty() || !(mMaintenanceHatches.get(0) instanceof MTEHatchDroneDownLink link)) {
            return;
        }
        var centre = link.getCentre();
        if (centre == null) return;
        var recorder = centre.productionDataRecorder;
        if (!recorder.isActive()) return;
        long energy = DrillProduction.gasCycleEnergy(lEUt, mMaxProgresstime);
        if (completed == null) {
            recorder.addEnergy(energy);
            return;
        }
        DrillProduction.recordGasCycle(
            (DrillProductionRecordInvoker) recorder,
            energy,
            completed.productionKey(),
            completed.remaining());
    }

    @Override
    protected @NotNull DrillOutputGui getGui() {
        return new DrillOutputGui(this, outputs::remaining);
    }

    @Override
    public @NotNull CheckRecipeResult checkProcessing() {
        if (!outputs.isEmpty()) {
            resetMachine();
            return CheckRecipeResultRegistry.FLUID_OUTPUT_FULL;
        }
        final List<PlanetaryGasTableHelper.GasEntry> gasTable = PlanetaryGasTableHelper.getEntries();
        if (gasTable.isEmpty()) {
            // 没有气体数据，通常是 gtnhintergalactic 没有启用。建表时已经写过错误日志。
            resetMachine();
            return SimpleCheckRecipeResult.ofFailure("vmd_siphon_no_gas_data");
        }

        final List<ItemStack> storedInputs = IntegratedCircuitInputs.busInputs(getStoredInputs(), getControllerSlot());

        final int circuitConfig = IntegratedCircuitInputs.readFirstConfig(storedInputs);
        if (circuitConfig < 1) {
            resetMachine();
            return SimpleCheckRecipeResult.ofFailure("vmd_siphon_circuit_required");
        }
        if (circuitConfig > gasTable.size()) {
            resetMachine();
            return SimpleCheckRecipeResult.ofFailure("vmd_siphon_circuit_out_of_range");
        }
        final PlanetaryGasTableHelper.GasEntry gas = gasTable.get(circuitConfig - 1);

        final GasSiphonPower power = EnergyHatchTiers.gasSiphonPower(mEnergyHatches, mExoticEnergyHatches);
        if (!power.supportsPlanet(gas.planetTier)) {
            resetMachine();
            return SimpleCheckRecipeResult.ofFailure("vmd_siphon_machine_tier_too_low");
        }

        // 采矿管道只看输入总线，原版还会看控制器槽。
        final ItemStack miningPipe = GTModHandler.getIC2Item("miningPipe", 0);
        if (miningPipe == null) {
            LOG.error("IC2 mining pipe item is missing, the pipe requirement cannot be satisfied");
            resetMachine();
            return SimpleCheckRecipeResult.ofFailure("vmd_siphon_no_mining_pipe");
        }
        long pipeCount = 0;
        for (ItemStack stack : storedInputs) {
            if (stack != null && stack.getItem() == miningPipe.getItem()) {
                pipeCount += stack.stackSize;
            }
        }
        if (pipeCount < (long) gas.depth * MINING_PIPES_PER_DEPTH) {
            resetMachine();
            return SimpleCheckRecipeResult.ofFailure("vmd_siphon_no_mining_pipe");
        }

        final DrillSelection drill = DrillSelection.findDrill(storedInputs);

        // 能装下一点就可以启动，装不下的部分由机器保留。
        if (protectsExcessFluid() && !DrillFluidOutput.hasSpace(gas.fluid, getOutputHatches())) {
            resetMachine();
            return CheckRecipeResultRegistry.FLUID_OUTPUT_FULL;
        }
        final long baseOutputAmount = calculateBaseOutputAmount(gas.fluid.amount);

        final int recipeEUt = GasSiphonPower.baseEuPerTick(gas.depth, gas.planetTier);
        final int efficiency = 10000 - (getIdealStatus() - getRepairStatus()) * 1000;
        final long selectedEUt = power.selectBaseEuPerTick(recipeEUt, efficiency);
        if (selectedEUt == 0) {
            resetMachine();
            return CheckRecipeResultRegistry.insufficientPower(GasSiphonPower.actualEuPerTick(recipeEUt, efficiency));
        }

        final int processTime = calculateProcessTimeTicks(getCoilTier());
        final int batchMultiplier = isBatchModeEnabled() ? Math.max(1, getMaxBatchSize() / processTime) : 1;
        final long amount = DrillProduction.gasAmount(
            baseOutputAmount,
            power.voltageTier() - gas.planetTier,
            drill == null ? -1 : drill.rung,
            selectedEUt > recipeEUt,
            batchMultiplier);
        // GT 会自动统计这两个字段，产量和耗电都由本机统计，所以清空。
        mEUt = 0;
        mOutputFluids = null;
        outputs.start(gas.fluid, amount);

        lEUt = -GasSiphonPower.drawEuPerTick(selectedEUt);
        mEfficiency = efficiency;
        mEfficiencyIncrease = 10000;
        mMaxProgresstime = processTime * batchMultiplier;

        if (drill != null) {
            drill.consumeIfRolled(DRILL_CONSUMPTION_CHANCE, this);
        }

        return SimpleCheckRecipeResult.ofSuccess("vmd_siphoning");
    }

    @Override
    protected long getActualEnergyUsage() {
        return GasSiphonPower.actualEuPerTick(-lEUt, mEfficiency);
    }

    @Override
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        casingAmount = 0;
        setCoilLevel(HeatingCoilLevel.None);
        if (!checkPiece(STRUCTURE_PIECE_MAIN, OFFSET_X, OFFSET_Y, OFFSET_Z, errors)) return;
        checkHatchExact(errors, InputBus, 1);
        checkHatchExact(errors, OutputHatch, 1);
        if (mEnergyHatches.isEmpty() && mExoticEnergyHatches.isEmpty()) {
            errors.add(StructureErrors.missingHatch(Energy));
        }
        checkHatchMax(errors, HatchElement.InputHatch, 0);
        checkHatchMax(errors, HatchElement.OutputBus, 0);
        checkHasMaintenanceHatch(errors);
        checkCasingMin(errors, casingAmount, 175);
    }

    private void resetMachine() {
        lEUt = 0;
        mEfficiency = 0;
    }

    /** 返回 null 时 NEI 不会为本机注册对应的标签页。本机不查这张表，它只用于 NEI 和输入总线过滤。 */
    @Override
    public RecipeMap<?> getRecipeMap() {
        return VmdRecipeMaps.surfaceGasSiphonRecipes;
    }

    // ==== 加热线圈 ====

    public void setCoilLevel(HeatingCoilLevel coilLevel) {
        this.coilLevel = coilLevel;
    }

    public HeatingCoilLevel getCoilLevel() {
        return this.coilLevel;
    }

    /** 从 1 开始，没有线圈时为 0。 */
    public int getCoilTier() {
        return this.coilLevel == null ? 0 : (int) this.coilLevel.getTier() + 1;
    }

    /**
     * 把旧版 9 tick 的产量换算成 200 tick 的，机器和 NEI 共用。
     *
     * @param legacyAmount 原版每次的产量（mB）
     * @return 每次的基础产量（mB），不含任何倍率
     */
    public static long calculateBaseOutputAmount(int legacyAmount) {
        return (long) legacyAmount * BASE_PROCESS_TIME_TICKS / LEGACY_BASE_PROCESS_TIME_TICKS;
    }

    /** 沿用原版的线圈加速曲线，按最低级线圈为 200 tick 换算，向下取整。 */
    private static int calculateProcessTimeTicks(int coilTier) {
        return BASE_PROCESS_TIME_TICKS * 21 / (20 + Math.max(1, coilTier));
    }

    @Override
    protected IAlignmentLimits getInitialAlignmentLimits() {
        return (d, r, f) -> d.offsetY == 0 && r.isNotRotated() && !f.isVerticallyFliped();
    }

    @Override
    public boolean supportsVoidProtection() {
        return true;
    }

    @Override
    public boolean supportsBatchMode() {
        return true;
    }

    /** 与周期按同样比例放大，即 2844 tick。 */
    @Override
    protected int getMaxBatchSize() {
        return super.getMaxBatchSize() * BASE_PROCESS_TIME_TICKS / LEGACY_BASE_PROCESS_TIME_TICKS;
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        final MultiblockTooltipBuilder tt = new MultiblockTooltipBuilder();
        tt.addMachineType(StatCollector.translateToLocal("vmd.siphon.machine_type"))
            .addInfo(StatCollector.translateToLocal("vmd.siphon.info.1"))
            .addInfo(StatCollector.translateToLocal("vmd.siphon.info.2"))
            .addInfo(StatCollector.translateToLocal("vmd.siphon.info.3"))
            .addInfo(StatCollector.translateToLocal("vmd.siphon.info.base_power"))
            .addInfo(StatCollector.translateToLocal("vmd.siphon.info.4"))
            .addInfo(StatCollector.translateToLocal("vmd.siphon.info.5"))
            .addInfo(StatCollector.translateToLocal("vmd.siphon.info.6"))
            .addInfo(StatCollector.translateToLocal("vmd.siphon.info.7"))
            .addSupportMultiAmp()
            .beginStructureBlock(13, 23, 13, false)
            .addController(StatCollector.translateToLocal("vmd.siphon.structure.controller"))
            .addCasing("184", StatCollector.translateToLocal("vmd.siphon.structure.siphon_casing"), false)
            .addCasing("93", StatCollector.translateToLocal("vmd.siphon.structure.frame"), false)
            .addCasing("12", StatCollector.translateToLocal("GT5U.MBTT.Tiers.Coil"), true)
            .addCasing("6", StatCollector.translateToLocal("vmd.siphon.structure.rebolted_casing"), false)
            .addEnergyHatch("1+", StatCollector.translateToLocal("vmd.siphon.structure.any_siphon_casing"), 1)
            .addMaintenanceHatch("1", StatCollector.translateToLocal("vmd.siphon.structure.any_siphon_casing"), 1)
            .addInputBus("1", StatCollector.translateToLocal("vmd.siphon.structure.input_bus"), 1)
            .addOutputHatch("1", StatCollector.translateToLocal("vmd.siphon.structure.output_hatch"), 1)
            .addStructureInfo("")
            .addSubChannel(GTStructureChannels.HEATING_COIL)
            .toolTipFinisher();
        return tt;
    }
}
