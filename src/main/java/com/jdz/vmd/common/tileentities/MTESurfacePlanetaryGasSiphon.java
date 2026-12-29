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
 * 地表行星气体钻机（Surface Planetary Gas Siphon）：GT5u 原版 Planetary Gas Siphon
 * （{@code MTEPlanetaryGasSiphon}）的"地表"加强版。
 * <p>
 * 与原版的差异（本机设计目标）：
 * <ul>
 * <li>摆脱空间站限制——原版要求建在环绕气态行星的空间站轨道
 * （{@code checkProcessing} 校验 {@code IOrbitDimension}，失败即 no_space_station），
 * 本机删除该校验，任意维度的地表均可搭建。保留原版结构主体（含 Heating Coil 层、
 * TungstenSteel 框架、Rebolted Rhodium Palladium 机壳与 Siphon 机壳数量下限）。</li>
 * <li>不做维度方块选择：原版按"所在轨道对应的行星 + Depth（1..4）"二维选择气体；本机把原版
 * 全部可抽气体汇总为一张全局表（{@link PlanetaryGasTableHelper}，按行星 Tier 升序拉平编号），
 * 编程电路 1..N 选第 N 项（钻机同款语义：未插电路、配置 0 或超范围 → 失败提示）。</li>
 * <li>电压倍率 = min(48, 2^max(0, 机器电压档 − 该气体行星 Tier))，仅对电压加成封顶。
 * 机器电压档取最高有效输入电压对应的档位，并须达到行星 Tier。基础开工门槛取 GT 原配方耗电与
 * 4A ZPM 中的较大值（{@link GasSiphonPower#baseEuPerTick}），实际耗电为其 30/32，其余留给线损
 * （{@link GasSiphonPower#drawEuPerTick}）。</li>
 * <li>至少安装一个普通或异构能源仓。合计所有能源仓的输入功率，按维护效率判断能否开工；
 * 满维护时供电达到四倍基础门槛即可执行一次无损超频，产量翻倍，周期时长沿用线圈和批量规则。</li>
 * <li>钻头加成：与虚空流体钻机同款阶级制（铁×2/钢×4/钛×8/硅岩×16/无尽×32，取最高阶级），
 * 每周期启动成功 1% 概率消耗 1 个钻头（钻机为 0.1%，独立常量；判定/扣减共用
 * {@link DrillSelection}）。</li>
 * </ul>
 * 未计线圈加速的基准周期为 200t（10 秒），每周期基础产量按旧基准 9t 的实际产速折算
 * （{@link #calculateBaseOutputAmount}）。加热线圈仍为必需，加速沿用原版速度曲线
 * （{@link #calculateProcessTimeTicks}）。
 * Mining Pipes 需求沿用原版（Depth × 64 根常备、不消耗）。批量时长预算按 200/9 同比放大；
 * 完工气体独立保存并分片排出，输出保护下保留未接收的气体。
 * 原版的轨道空间站 chunk loading（IChunkLoader + 焊接枪切换）随空间站限制一并移除——地表多方块随所在区块
 * 正常加载/暂停，GT 标准行为。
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

    /**
     * 单位钻井深度的 Mining Pipes 常备量（原版 Siphon 1:1：Depth × 64，仅要求常备、不消耗）。
     * 机器校验（{@link #checkProcessing}）与 NEI 需求展示（{@code VmdOutputRecipeLoader}）共用本
     * 常量，单一数据源防止两处漂移。
     */
    public static final int MINING_PIPES_PER_DEPTH = 64;

    /** 未计线圈加速的基准周期时长（ticks）：200t = 10 秒，供运行时计算与 NEI 时长展示共用。 */
    public static final int BASE_PROCESS_TIME_TICKS = 200;

    /** 旧机器在最低档线圈下的实际周期：原公式 {@code (int) (20 * (1.0f / (2 + 0.10f)))} 得 9t。 */
    private static final int LEGACY_BASE_PROCESS_TIME_TICKS = 9;

    /** 本机钻头消耗概率：每周期启动成功 1%（虚空流体钻机为 0.1%，按需求独立成常量）。 */
    public static final double DRILL_CONSUMPTION_CHANCE = 0.01;

    private static final String IN_FLIGHT_GAS_KEY = "vmdSiphonInFlightGas";
    private static final String PENDING_GAS_KEY = "vmdSiphonPendingGas";

    private HeatingCoilLevel coilLevel;
    private int casingAmount;

    /** 继续读写旧版在制气体及待排队列的 NBT 键。 */
    private final PendingDrillOutputs outputs = new PendingDrillOutputs(IN_FLIGHT_GAS_KEY, PENDING_GAS_KEY);

    /**
     * 结构形状沿用原版：13×23×13，'B' = TungstenSteel 框架，'D' = Rebolted
     * Rhodium Palladium 机壳（BWBlockCasingsAdvanced meta 88），'C' = Siphon 机壳或仓体位
     * （普通或异构能源仓/维护/输入总线/输出仓），'A' = Heating Coil 层（GTStructureChannels.HEATING_COIL 通道）。
     * casingIndex 取原版 Siphon 机壳贴图 id（154，Casings 注册表已登记，满足 casingIndex&gt;0 契约）。
     */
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
        // 两层父类从同一个键分别读 int 和 long。禁用 GT 的 int 记能路径，完工时只按 lEUt 记一次。
        mEUt = 0;
        outputs.load(tag);
        // 同时保存了两种表示时，以完整的 long 产量为准，避免 GT 抢先统计并交付旧数组。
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

    /** 接管旧存档仍在 GT 输出数组中的在制产物，避免升级后丢失或重复交付。 */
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
        // GT 随即检查下一轮配方；仓可接收时不额外插入空闲 tick。
        if (!outputs.isEmpty()) {
            outputs.drain(getBaseMetaTileEntity().getTimer(), getOutputHatches());
            markDirty();
        }
    }

    /** GT 已统计旧存档的原生流体数组；仅补记自管在制气体和两种存档共用的 long 周期能耗。 */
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
            // Fail Fast：GT5u 气体清单为空（gtnhintergalactic 未启用或数据异常，构建时已记错误日志），
            // 机器不可用，禁止静默空表。
            resetMachine();
            return SimpleCheckRecipeResult.ofFailure("vmd_siphon_no_gas_data");
        }

        final List<ItemStack> storedInputs = IntegratedCircuitInputs.busInputs(getStoredInputs(), getControllerSlot());

        // 编程电路（配置 1..N）选择全局气体表第 N 项（钻机同款语义）：未插入、配置 0 或超出范围一律不启动。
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

        // Mining Pipes 常备量校验（原版 1:1：Depth × 64 根，仅要求常备、不消耗）。
        // 与原版的唯一扫描差异：本机扫描范围限输入总线（原版还扫描控制器槽）。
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

        // 只检查真实仓能否接收一点气体，未接收的完工量由控制器暂存，普通小仓也能工作。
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
        // GT 在 outputAfterRecipe 前自动统计；本周期能耗和产量均只走 long 路径。
        mEUt = 0;
        mOutputFluids = null;
        outputs.start(gas.fluid, amount);

        lEUt = -GasSiphonPower.drawEuPerTick(selectedEUt);
        mEfficiency = efficiency;
        mEfficiencyIncrease = 10000;
        mMaxProgresstime = processTime * batchMultiplier;

        // 钻头消耗：每周期启动成功 1% 概率消耗 1 个（配方窗口内扣减，ME 总线兼容语义见 DrillSelection）。
        if (drill != null) {
            drill.consumeIfRolled(DRILL_CONSUMPTION_CHANCE, this);
        }

        return SimpleCheckRecipeResult.ofSuccess("vmd_siphoning");
    }

    /** 修复维护问题会降低开工和超频门槛，但 GT 不会因此重查配方，须主动触发，否则供电不足的机器修好后仍停着。 */
    @Override
    public void checkMaintenance() {
        final int repairedBefore = getRepairStatus();
        super.checkMaintenance();
        if (getRepairStatus() > repairedBefore) scheduleRecipeCheckImmediate();
    }

    /** 使用开工校验时的整数公式计算当前实际扣电。 */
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

    /**
     * 关联 NEI 展示用配方表。基类 {@code getRecipeMap()} 默认返回 null，{@code RecipeMapWorkable#getAvailableRecipeMaps}
     * 由此得空列表，而 GT5u 的 NEI catalyst 索引（{@code NEIGTConfig#generateRecipeCatalystIndex}）只为
     * 可用配方表非空的机器注册 catalyst——缺省则本机不会出现在 {@code surfaceGasSiphonRecipes} 页签的
     * catalyst 列表，NEI 用法页（点本机控制器）无对应条目，且该页签的 HandlerInfo 显示栈
     * （{@code NEIGTConfig#createHandlerInfoBuilderTemplate}）同样取自 catalyst、落为 null，页签整体缺失。
     * 本机配方选择完全由 {@link #checkProcessing()} 自定义逻辑完成、不查该表，该表同时供普通输入总线过滤。
     */
    @Override
    public RecipeMap<?> getRecipeMap() {
        return VmdRecipeMaps.surfaceGasSiphonRecipes;
    }

    // ==== Heating Coil（原版 1:1） ====

    public void setCoilLevel(HeatingCoilLevel coilLevel) {
        this.coilLevel = coilLevel;
    }

    public HeatingCoilLevel getCoilLevel() {
        return this.coilLevel;
    }

    /** 线圈档位（HeatingCoilLevel.getTier() + 1，None = -1），驱动周期公式。 */
    public int getCoilTier() {
        return this.coilLevel == null ? 0 : (int) this.coilLevel.getTier() + 1;
    }

    /**
     * 本机每周期基础产量（mB）：按旧基准 9t 的实际产速折算至 200t，不足 1mB 的部分向下取整。
     * 运行时与 NEI 共用此换算，运行时按 long 分片交付，只有 NEI 单栈展示按 int 截断。
     *
     * @param legacyAmount 原配方每周期的基础产量（mB）
     * @return 未计档位、钻头、超频及批量的本机每周期产量（mB）
     */
    public static long calculateBaseOutputAmount(int legacyAmount) {
        return (long) legacyAmount * BASE_PROCESS_TIME_TICKS / LEGACY_BASE_PROCESS_TIME_TICKS;
    }

    /**
     * 周期时长（ticks）：保留原版 speedBoost 的加速曲线 {@code 1 / (2 + 0.1 × max(1, coilTier))}，
     * 归一化到最低档的 {@link #BASE_PROCESS_TIME_TICKS}。用整数式 {@code 200 × 21 / (20 + max(1, coilTier))}
     * 向下取整；各档取整后的周期不保证与旧周期等比，例如 {@code coilTier = 4} 时为 175t。
     */
    private static int calculateProcessTimeTicks(int coilTier) {
        return BASE_PROCESS_TIME_TICKS * 21 / (20 + Math.max(1, coilTier));
    }

    @Override
    protected IAlignmentLimits getInitialAlignmentLimits() {
        // 不可朝上/朝下、不可旋转、不得垂直翻转（原版 1:1）。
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

    /** 本机批量时长预算沿用旧版 128t，并按基础周期调整的比例换算（向下取整）。 */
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
