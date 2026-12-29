package com.jdz.vmd.common.tileentities;

import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofBlock;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.transpose;
import static gregtech.api.enums.GTValues.VN;
import static gregtech.api.enums.HatchElement.*;
import static gregtech.api.util.GTStructureUtility.buildHatchAdder;
import static gregtech.api.util.GTStructureUtility.ofFrame;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cleanroommc.modularui.utils.item.ItemStackHandler;
import com.google.common.collect.Iterables;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.jdz.vmd.api.IVoidMinerOverride;
import com.jdz.vmd.common.gui.ExVoidMinerGui;
import com.jdz.vmd.common.tileentities.ExVoidMinerFilter.Operation;
import com.jdz.vmd.common.tileentities.ExVoidMinerFilter.View;
import com.jdz.vmd.mixin.ExOverrideRefreshPolicy;
import com.jdz.vmd.mixin.ExOverrideRefreshPolicy.Action;
import com.jdz.vmd.mixin.mixins.VoidMinerOutputAccessor;

import bwcrossmod.galacticgreg.MTEVoidMinerBase;
import bwcrossmod.galacticgreg.VoidMinerUtility;
import bwcrossmod.galacticgreg.VoidMinerUtility.DropMap;
import cpw.mods.fml.common.Loader;
import galacticgreg.api.ModDimensionDef;
import galacticgreg.api.enums.DimensionDef;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrors;
import gregtech.api.util.ExoticEnergyInputHelper;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTUtility.ItemId;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.shutdown.ShutDownReason;
import gregtech.api.util.shutdown.ShutDownReasonRegistry;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gtneioreplugin.plugin.item.ItemDimensionDisplay;
import gtneioreplugin.util.DimensionHelper;

/**
 * EX 虚空采矿机按机型独立抽矿，逐抽应用 GUI 过滤，整批合并后通过 GT 的 addOutputPartial 交付。
 * 控制器槽内的 GTNEI 维度显示方块可覆写矿表（移植自 Void-Miner-Tweak-Mod），只作用于本类，不改 GT 矿机。
 */
public abstract class MTEVoidMinerEXBase<T extends MTEVoidMinerEXBase<T>> extends MTEVoidMinerBase<T>
    implements IVoidMinerOverride {

    /** 报告无法读取的维度方块或损坏的过滤数据。 */
    private static final Logger LOG = LogManager.getLogger("CheaperVoidMiners");

    /** 独立版 vmtweak 会改写包括 EX 在内的所有 GT 虚空矿机，它在场时 EX 的建表和面板也交给它。 */
    private static final boolean BUILT_IN_OVERRIDE = !Loader.isModLoaded("vmtweak");

    /** 内置覆写写入存档的维度缩写，{@link ExMinerCycle} 迁移旧档时也读取它。 */
    private static final String LAST_OVERRIDE = "vmd$lastDimOverride";

    /** 惰性气体供给速率 L/s，复刻父类私有常量（不可直接访问）。 */
    private static final int NOBLE_GAS_SUPPLY_RATE_PER_SECOND = 2;

    /** 当前批次的计费和交付快照。 */
    private ExMinerCycle cycle = ExMinerCycle.IDLE;

    /** 开工取得的分布与下一批预览分离；读档后只按已锁定的注册名重建。 */
    private DropMap cycleDropMap;

    /** 缺表时暂停扣电和进度，节流重查，避免每 tick 重建或刷屏。 */
    private long nextTableRetry = -1;

    /** 旧档的维度缩写需等世界和 GT 维度索引就绪后解析。 */
    private String legacyMarker = "";

    /** 记录构建过滤索引时的矿表，第三方重算维度或从存档续跑时也能识别当前分布。 */
    private ItemId[] indexedOres;

    /** 与索引一起提交的矿表注册名，不依赖机器所在世界是否存在 GT 维度定义。 */
    private String filterDimension;

    /** 建表时生效的方块缩写；数据棒操作期间仅核对，不主动刷新或切换矿表。 */
    private String filterMarker;

    /** GUI 和完工抽矿共用当前矿表的材料/大小矿索引。 */
    private ExVoidMinerFilter oreFilter;

    /** 每次维度覆写或实际矿表更换时递增，用于拒绝针对旧表的面板操作。 */
    private long oreFilterRevision;

    /** 覆写失败时在 GUI 显示的警告（lang 键原文），非空时不开新批次。 */
    private String overrideWarning = "";

    /** 最后一次生效的维度缩写（如 "Ow"、"Ne"），随存档保存；"None" 表示无覆写。 */
    private String lastDimOverride = "None";

    /**
     * 最后一次成功生效的 marker（null=从未成功或已确认移除覆写）。解析失败与槽位空窗期间保持原值，
     * 保证 GUI 覆写文本与真实状态一致。
     */
    private String activeMarker;

    /** 维度策略是否已完成首次解析，独立于读档后先完工而延迟建立的产出索引。 */
    private boolean targetResolved;

    /** 过滤动作被拒绝时自增，促使面板重推权威快照；会话态，不持久化。 */
    private int filterSyncEpoch;

    /** 空窗去抖与解析失败节流重试的状态机；会话态，重启后按存档与槽位内容重建。 */
    private ExOverrideRefreshPolicy refreshPolicy = new ExOverrideRefreshPolicy();

    public MTEVoidMinerEXBase(int aID, String aName, String aNameRegional, int multiplier) {
        super(aID, aName, aNameRegional, multiplier);
    }

    public MTEVoidMinerEXBase(String aName, int tier) {
        super(aName, tier);
        casingTextureIndex = getControllerTextureIndex();
    }

    abstract public Materials getMaterials();

    abstract public ItemList getItemList();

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
                "main",
                transpose(
                    new String[][] { { "   ", " G ", "   " }, { "   ", " G ", "   " }, { "   ", " G ", "   " },
                        { " G ", "GFG", " G " }, { " G ", "GFG", " G " }, { " G ", "GFG", " G " },
                        { "H~H", "HHH", "HHH" } }))
            .addElement(
                'F',
                ofBlock(
                    getItemList().getBlock(),
                    getItemList().get(0)
                        .getItemDamage()))
            .addElement('G', ofFrame(getMaterials()))
            .addElement(
                'H',
                // Energy.or(ExoticEnergy)：多安/无线/激光隧道仓统一收进 mExoticEnergyHatches（GT 多能量形态写法）。
                buildHatchAdder(clazz).atLeast(InputHatch, OutputBus, InputBus, Maintenance, Energy.or(ExoticEnergy))
                    .hint(1)
                    .casingIndex(getControllerTextureIndex())
                    .buildAndChain(
                        getItemList().getBlock(),
                        getItemList().get(0)
                            .getItemDamage()))
            .build();
    }

    /** 工具提示文案走 vmd.ex.* lang 键双语；动态数值由 translateToLocalFormatted 注入。 */
    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        final MultiblockTooltipBuilder tt = new MultiblockTooltipBuilder();
        final int draws = ExMinerYield.drawsPerRound(TIER_MULTIPLIER);
        tt.addMachineType(StatCollector.translateToLocal("vmd.ex.machine_type"))
            .addInfo(StatCollector.translateToLocalFormatted("vmd.ex.eu", VN[this.getMinTier()]))
            .addSupportMultiAmp()
            .addInfo(StatCollector.translateToLocalFormatted("vmd.ex.gas.intro", NOBLE_GAS_SUPPLY_RATE_PER_SECOND))
            .addInfo(
                createGasString(EnumChatFormatting.LIGHT_PURPLE, StatCollector.translateToLocal("vmd.ex.gas.neon"), 4))
            .addInfo(createGasString(EnumChatFormatting.AQUA, StatCollector.translateToLocal("vmd.ex.gas.krypton"), 8))
            .addInfo(
                createGasString(EnumChatFormatting.DARK_AQUA, StatCollector.translateToLocal("vmd.ex.gas.xenon"), 16))
            .addInfo(
                createGasString(EnumChatFormatting.BLUE, StatCollector.translateToLocal("vmd.ex.gas.oganesson"), 64))
            .addInfo(
                StatCollector.translateToLocalFormatted(
                    "vmd.ex.output",
                    2L * ExMinerYield.amount(TIER_MULTIPLIER, getMinTier(), getMinTier())))
            .addInfo(StatCollector.translateToLocalFormatted("vmd.ex.draws", draws, ExMinerCycle.BATCH_ROLLS * draws))
            .addInfo(
                StatCollector
                    .translateToLocalFormatted("vmd.ex.output.voltage", ExMinerYield.voltageBoost(getMinTier())))
            .addInfo(StatCollector.translateToLocal("vmd.ex.whitelist.item"))
            .addInfo(StatCollector.translateToLocal("vmd.ex.whitelist.toggle"))
            .addInfo(StatCollector.translateToLocal("vmd.ex.blacklist.warn"))
            .beginStructureBlock(3, 7, 3, false)
            .addStructureInfo(
                StatCollector.translateToLocalFormatted(
                    "vmd.ex.structure.casing",
                    GTOreDictUnificator.get(OrePrefixes.itemCasing, getMaterials(), 1)
                        .getDisplayName()))
            .addStructureInfo(
                StatCollector.translateToLocalFormatted(
                    "vmd.ex.structure.frame",
                    GTOreDictUnificator.get(OrePrefixes.frameGt, getMaterials(), 1)
                        .getDisplayName()))
            .addEnergyHatch(
                "1+",
                StatCollector.translateToLocalFormatted("vmd.ex.structure.energy_hatch", VN[this.getMinTier()]),
                1)
            .addMaintenanceHatch("1", StatCollector.translateToLocal("vmd.ex.structure.maintenance_hatch"), 1)
            .addInputBus("0-1", StatCollector.translateToLocal("vmd.ex.structure.input_bus"), 1)
            .addInputHatch("0-1", StatCollector.translateToLocal("vmd.ex.structure.input_hatch"), 1)
            .addOutputBus("1+", StatCollector.translateToLocal("vmd.ex.structure.output_bus"), 1)
            .toolTipFinisher();
        return tt;
    }

    @Override
    public void construct(ItemStack stackSize, boolean hintsOnly) {
        buildPiece("main", stackSize, hintsOnly, 1, 6, 0);
    }

    @Override
    public int survivalConstruct(ItemStack stackSize, int elementBudget, ISurvivalBuildEnvironment env) {
        if (mMachine) return -1;
        return survivalBuildPiece("main", stackSize, 1, 6, 0, elementBudget, env, false, true);
    }

    /** GT 基类只清普通能源仓，结构复检不能继续向上一次的异构仓取电。 */
    @Override
    public void clearHatches() {
        super.clearHatches();
        mExoticEnergyHatches.clear();
    }

    @Override
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        if (!checkPiece("main", 1, 6, 0, errors)) return;
        checkHatches(errors);
        final int tier = getMaxEnergyHatchTier();
        if (tier < getMinTier()) {
            errors.add(StructureErrors.energyHatchTierTooLow(getMinTier()));
        } else if (errors.isEmpty() && mMaxProgresstime > 0 && cycle.tier < 0) {
            // 旧存档的 mEUt 可能是 1A 或 GTNL 的仓组总功率；以重建后的能源仓续算。
            setCycle(cycle.resolveTier(tier));
        }
    }

    /** checkHasAnyEnergy：普通仓与异构仓任一非空即通过，仅摆异构仓不被父类 checkHasEnergyHatch 误判。 */
    @Override
    protected void checkHatches(List<StructureError> errors) {
        checkHasAnyEnergy(errors);
        checkOneMaintenanceHatch(errors);
        checkHasOutputBus(errors);
    }

    /** 默认 drainEnergyInput 只抽普通仓，异构仓储能取不到；统一经 ExoticEnergyInputHelper 抽电。 */
    @Override
    public boolean drainEnergyInput(long aEU) {
        return ExoticEnergyInputHelper.drainEnergy(aEU, Iterables.concat(mEnergyHatches, mExoticEnergyHatches));
    }

    /**
     * GT 首 tick 只为所在维度建表，维度可采但没有矿表时会空指针。EX 自行建表，不进入父类，
     * 也就不受 GTNL 在同一入口换表清勾选的影响。
     */
    @Override
    public void onFirstTick(IGregTechTileEntity tile) {
        if (BUILT_IN_OVERRIDE) vmd$refreshExFilter();
        else super.onFirstTick(tile);
        if (tile.isServerSide() && mMaxProgresstime > 0) restoreCycleTable();
    }

    /** 在途也按世界时间推进下一批目标的去抖和重试，不依赖 GUI 或新的配方事件。 */
    @Override
    public void onPostTick(IGregTechTileEntity tile, long tick) {
        vmd$refreshExFilter();
        super.onPostTick(tile, tick);
    }

    /**
     * 首次使用或槽位变化时更新矿表。换表决策（空窗去抖、失败节流、稳态幂等）全部交给
     * {@link ExOverrideRefreshPolicy}，此处只读取 marker 并执行 RESOLVE 动作。
     */
    @Override
    public void vmd$refreshExFilter() {
        if (!BUILT_IN_OVERRIDE || !getBaseMetaTileEntity().isServerSide()) return;
        final String marker = readExMarker();
        final long nowTick = getBaseMetaTileEntity().getWorld()
            .getTotalWorldTime();
        if (refreshPolicy.onRefresh(!targetResolved, activeMarker, marker, nowTick) == Action.RESOLVE) {
            resolveDropMap(marker, nowTick);
        }
        // 换回原表也属于恢复。GT 的空闲检查由事件驱动，只请求复查，不改变玩家的工作开关。
        overrideWarning = refreshPolicy.blocksStart(marker) ? "vmd.gui.override.error" : "";
        final VoidMinerOutputAccessor mining = (VoidMinerOutputAccessor) this;
        final boolean ready = overrideWarning.isEmpty() && mining.isVmdMiningAllowed()
            && mining.getVmdTotalWeight() > 0;
        if (refreshPolicy.shouldScheduleCheck(ready, mMaxProgresstime <= 0, isAllowedToWork())) {
            scheduleRecipeCheckImmediate();
        }
    }

    /** 解析 GT 实际产出的矿表，面板和数据棒共享同一份索引和维度标识。 */
    private void resolveDropMap(String marker, long nowTick) {
        final String target = marker == null ? null : DimensionHelper.ABBR_TO_INTERNAL.get(marker);
        if (target != null && tryApplyDropMap(target)) {
            ((VoidMinerOutputAccessor) this).setVmdMiningAllowed(true);
            activeMarker = marker;
            lastDimOverride = marker;
            commitTarget(target);
            refreshPolicy.onResolveResult(marker, true, nowTick);
            return;
        }
        final int failures = refreshPolicy.onResolveResult(marker, false, nowTick);
        if (failures == ExOverrideRefreshPolicy.MAX_RESOLVE_FAILURES) {
            LOG.warn("EX override '{}' unavailable after {} attempts; suspending retries", marker, failures);
        } else if (failures == 1) {
            LOG.warn(
                "EX override '{}' unavailable ({}); retrying every {} ticks",
                marker,
                target == null ? "unknown abbreviation" : "empty or weightless distribution",
                ExOverrideRefreshPolicy.RETRY_INTERVAL_TICKS);
        }
        // 已有旧表则连同勾选和版本一起保留；首次失败仅为 GUI 建立实际维度表或空表。
        if (marker != null && targetResolved) return;
        final ModDimensionDef local = DimensionDef.getDefForWorld(getBaseMetaTileEntity().getWorld());
        final String actual = local != null && local.canBeVoidMined() ? local.getDimensionName() : null;
        final VoidMinerOutputAccessor mining = (VoidMinerOutputAccessor) this;
        dropMap = null;
        extraDropMap = null;
        mining.setVmdTotalWeight(0);
        mining.setVmdMiningAllowed(actual != null);
        final boolean applied = actual != null && tryApplyDropMap(actual);
        if (marker == null) {
            activeMarker = null;
            lastDimOverride = "None";
        }
        commitTarget(applied ? actual : null);
    }

    /** 仅有额外矿表的维度使用本地合并分布，不注册进 GT。 */
    private boolean tryApplyDropMap(String dimensionName) {
        final DropMap base = ExMinerTables.resolve(dimensionName);
        if (base == null) return false;
        dropMap = base;
        extraDropMap = VoidMinerUtility.extraDropsByDimName.get(dimensionName);
        ((VoidMinerOutputAccessor) this).setVmdTotalWeight(base.getTotalWeight());
        return true;
    }

    private void commitTarget(String dimensionName) {
        indexOreFilter(dimensionName, activeMarker);
        targetResolved = true;
    }

    @Override
    public View vmd$getExFilterView() {
        if (!BUILT_IN_OVERRIDE || !getBaseMetaTileEntity().isServerSide()) return View.EMPTY;
        vmd$refreshExFilter();
        return getOreFilter().view(selected, blacklist);
    }

    @Override
    public void vmd$applyExFilterAction(long revision, int row, Operation operation) {
        if (!BUILT_IN_OVERRIDE || !getBaseMetaTileEntity().isServerSide()) return;
        vmd$refreshExFilter();
        final ExVoidMinerFilter filter = getOreFilter();
        if (!filter.accepts(revision, row, operation)) {
            LOG.debug(
                "Rejected EX filter action: expected revision {}, actual revision {}, row {}, operation {}",
                revision,
                filter.revision(),
                row,
                operation);
            filterSyncEpoch++;
            return;
        }
        if (operation.isMode()) {
            final boolean nextMode = filter.editMode(blacklist, revision, row, operation);
            if (blacklist == nextMode) return;
            blacklist = nextMode;
        } else {
            final ItemStackHandler nextSelection = filter.edit(selected, revision, row, operation);
            if (nextSelection == selected) return;
            selected = nextSelection;
        }
        markDirty();
    }

    @Override
    public int vmd$getExFilterSyncEpoch() {
        return filterSyncEpoch;
    }

    @Override
    public String vmd$getWarning() {
        return overrideWarning;
    }

    @Override
    public String vmd$getOverrideDisplayText() {
        if (!overrideWarning.isEmpty()) return "!" + overrideWarning;
        return "None".equals(lastDimOverride) ? "" : lastDimOverride;
    }

    /** 区分无维度方块和无法解析的方块，供覆写策略和数据棒共用。 */
    public String readExMarker() {
        ItemStack slot = getControllerSlot();
        if (slot == null || !(slot.getItem() instanceof ItemDimensionDisplay)) return null;
        try {
            String marker = ItemDimensionDisplay.getDimension(slot);
            return marker == null ? "" : marker;
        } catch (RuntimeException e) {
            LOG.warn("Failed to read the EX dimension override marker", e);
            return "";
        }
    }

    /** 拒绝首次建表前、失败回显、槽位切换空窗及外部替换过的旧表。 */
    private boolean hasCurrentFilterTarget() {
        return filterDimension != null && dropMap != null
            && indexedOres == dropMap.getOres()
            && getBaseMetaTileEntity().isServerSide()
            && overrideWarning.isEmpty()
            && Objects.equals(filterMarker, readExMarker());
    }

    /** GT 左键会无条件覆盖数据棒，即使复制返回 null；内置路径仅在成功后写入。 */
    @Override
    public void onLeftclick(IGregTechTileEntity tile, EntityPlayer player) {
        if (!BUILT_IN_OVERRIDE || !tile.isServerSide()) {
            super.onLeftclick(tile, player);
            return;
        }
        ItemStack stick = player.inventory.getCurrentItem();
        if (!ItemList.Tool_DataStick.isStackEqual(stick, false, true)) {
            super.onLeftclick(tile, player);
            return;
        }
        NBTTagCompound data = getCopiedData(player);
        if (data == null) return;
        stick.stackTagCompound = data;
        stick.setStackDisplayName("Void Miner Filter Data");
        player.addChatMessage(new ChatComponentTranslation("GT5U.gui.text.data_stick.saved"));
    }

    /** 不进入 GTNL 的重建与清槽钩子，也不读取 GT 可能为空的实际世界定义。 */
    @Override
    public NBTTagCompound getCopiedData(EntityPlayer player) {
        if (!BUILT_IN_OVERRIDE) return super.getCopiedData(player);
        if (!hasCurrentFilterTarget()) return null;
        return ExFilterData.copy(
            filterDimension,
            oreFilter.copySelection(selected)
                .serializeNBT(),
            blacklist);
    }

    /** 只认可生效矿表及其对应的旧 GT 标识。完成解码和有效勾选校验后一次提交。 */
    @Override
    public boolean pasteCopiedData(EntityPlayer player, NBTTagCompound tag) {
        if (!BUILT_IN_OVERRIDE) return super.pasteCopiedData(player, tag);
        if (!hasCurrentFilterTarget()) return false;
        ModDimensionDef target = DimensionDef.getDefByName(filterDimension);
        NBTTagCompound data = ExFilterData
            .readSelection(tag, filterDimension, target == null ? null : target.getDimIdentifier());
        if (data == null) return false;
        final ItemStackHandler next;
        try {
            ItemStackHandler incoming = new ItemStackHandler();
            incoming.deserializeNBT(data);
            next = oreFilter.pasteSelection(selected, incoming);
        } catch (RuntimeException e) {
            LOG.warn("Invalid EX filter data for {}", filterDimension, e);
            return false;
        }
        if (next == null) return false;
        selected = next;
        blacklist = tag.getBoolean("blacklist");
        markDirty();
        return true;
    }

    /** 独立 vmtweak 安装时沿用它的 GT 面板和 selected 存储。 */
    @Override
    protected MTEMultiBlockBaseGui<?> getGui() {
        return BUILT_IN_OVERRIDE ? new ExVoidMinerGui(this) : super.getGui();
    }

    /** 为内置 GUI 的新版本或外部模组切换后的矿表建立索引。 */
    public void indexOreFilter(String dimensionName, String marker) {
        filterDimension = dimensionName;
        filterMarker = marker;
        indexedOres = dropMap == null ? null : dropMap.getOres();
        oreFilter = new ExVoidMinerFilter(++oreFilterRevision, indexedOres);
    }

    /** 读取当前矿表的索引，也涵盖外部 GUI 管理矿表和读档后首次完工的情况。 */
    public ExVoidMinerFilter getOreFilter() {
        final ItemId[] ores = dropMap == null ? null : dropMap.getOres();
        if (oreFilter == null || indexedOres != ores) indexOreFilter(null, null);
        return oreFilter;
    }

    /** 只有内置路径持有准确的预览注册名；外置路径须在父类换表完成后按实例查找。 */
    private String currentTableName() {
        if (BUILT_IN_OVERRIDE && dropMap != null && indexedOres == dropMap.getOres() && filterDimension != null)
            return filterDimension;
        return ExMinerTables.registeredName(
            VoidMinerUtility.dropMapsByDimName,
            VoidMinerUtility.extraDropsByDimName,
            dropMap,
            extraDropMap);
    }

    /** 旧档显式无覆写时锁定所在世界，不能误用读档时刚放入的维度方块。 */
    private String legacyTableName() {
        if (legacyMarker.isEmpty()) return currentTableName();
        if ("None".equals(legacyMarker)) {
            ModDimensionDef actual = DimensionDef.getDefForWorld(getBaseMetaTileEntity().getWorld());
            return actual == null ? null : actual.getDimensionName();
        }
        String internal = DimensionHelper.ABBR_TO_INTERNAL.get(legacyMarker);
        if (internal != null) return internal;
        int index = DimensionHelper.ALL_DIM_NAMES.indexOf(legacyMarker);
        if (index < 0) return legacyMarker;
        return DimensionHelper.ABBR_TO_INTERNAL.get(DimensionHelper.ALL_DISPLAYED_NAMES.get(index));
    }

    /** 开服时已注册贫矿。找不到已付费的表时保留批次，绝不改抽当前槽位的矿。 */
    private boolean restoreCycleTable() {
        if (cycleDropMap != null) return true;
        long now = getBaseMetaTileEntity().getWorld()
            .getTotalWorldTime();
        if (now < nextTableRetry) return false;
        if (cycle.dimension == null) cycle = cycle.resolveDimension(legacyTableName());
        cycleDropMap = cycle.restoreTable(ExMinerTables::resolve);
        if (cycleDropMap == null) {
            if (nextTableRetry < 0) {
                LOG.error(
                    "EX in-flight ore table '{}' unavailable (legacy marker '{}'); pausing progress and power draw",
                    cycle.dimension,
                    legacyMarker);
            }
            nextTableRetry = now + ExOverrideRefreshPolicy.RETRY_INTERVAL_TICKS;
            return false;
        }
        if (nextTableRetry >= 0) LOG.info("EX in-flight ore table '{}' restored; resuming", cycle.dimension);
        nextTableRetry = -1;
        return true;
    }

    /** GT nextOre 读取实例字段，抽矿时临时绑定在途分布，完成后还原下一批的预览。 */
    @Override
    protected void outputAfterRecipe() {
        if (!getBaseMetaTileEntity().isServerSide()) return;
        final VoidMinerOutputAccessor mining = (VoidMinerOutputAccessor) this;
        final DropMap preview = dropMap;
        final DropMap previewExtra = extraDropMap;
        final ExVoidMinerFilter filter = cycleDropMap == preview ? getOreFilter()
            : new ExVoidMinerFilter(oreFilterRevision, cycleDropMap.getOres());
        try {
            dropMap = cycleDropMap;
            extraDropMap = VoidMinerUtility.extraDropsByDimName.get(cycle.dimension);
            final Set<ItemId> selections = filter.effectiveSelectionKeys(selected);
            ExMinerYield.distribute(
                ExMinerYield.amount(cycle.multiplier, getMinTier(), cycle.tier),
                cycle.rolls,
                ExMinerYield.drawsPerRound(TIER_MULTIPLIER),
                mining::invokeVmdNextOre,
                ore -> filter.keepsOutput(selections, blacklist, ore),
                super::addOutputPartial);
        } finally {
            dropMap = preview;
            extraDropMap = previewExtra;
        }
        recipesDone += cycle.additionalRecipes();
        updateSlots();
    }

    /** GT 只在 mOutputItems 非 null 时写标签且不清旧标签；EX 交付走 addOutputPartial，恒清空防旧档幽灵产物行。 */
    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        lastDimOverride = tag.getString(LAST_OVERRIDE);
        // 用户此前安装过独立版 vmtweak：新键缺失时回退读旧键，存档平滑迁移。
        if (lastDimOverride.isEmpty()) lastDimOverride = tag.getString("vmtweak$lastDimOverride");
        if (lastDimOverride.isEmpty()) lastDimOverride = "None";
        activeMarker = null;
        targetResolved = false;
        refreshPolicy = new ExOverrideRefreshPolicy();
        filterDimension = null;
        filterMarker = null;
        mOutputItems = GTValues.emptyItemStackArray;
        cycleDropMap = null;
        nextTableRetry = -1;
        ExMinerCycle loaded = ExMinerCycle.load(tag, mMaxProgresstime, getMinTier(), TIER_MULTIPLIER);
        legacyMarker = loaded.rolls > 0 && loaded.dimension == null ? ExMinerCycle.legacyMarker(tag) : "";
        setCycle(loaded);
    }

    /** 最后写入本周期的真实功率，覆盖 GTNL 在父类保存阶段写回的仓组功率。 */
    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        if (BUILT_IN_OVERRIDE) tag.setString(LAST_OVERRIDE, lastDimOverride);
        tag.setLong("mEUt", -cycleBaseEuPerTick());
        (mMaxProgresstime > 0 ? cycle : ExMinerCycle.IDLE).save(tag);
    }

    /** 独立 vmtweak 需要父类开工钩子刷新维度；内置 EX 则由自己的矿表策略独占刷新。 */
    @Override
    public CheckRecipeResult checkProcessing() {
        setCycle(ExMinerCycle.IDLE);
        final int tier = getMaxEnergyHatchTier();
        if (tier < getMinTier()) {
            return CheckRecipeResultRegistry.insufficientPower(ExMinerPower.baseEuPerTick(GTValues.V[getMinTier()]));
        }
        final boolean batch = isBatchModeEnabled();
        final VoidMinerOutputAccessor mining = (VoidMinerOutputAccessor) this;
        final long completed = recipesDone;
        final CheckRecipeResult result = BUILT_IN_OVERRIDE ? startWithExFilter(mining) : super.checkProcessing();
        if (result.wasSuccessful()) {
            // 外置 vmtweak 走 GT 父类，撤销它在开工时的预记，统一在实际完工后入账。
            recipesDone = completed;
            String dimension = currentTableName();
            if (dimension == null) {
                LOG.error("EX cannot start with an unregistered ore table");
                mMaxProgresstime = 0;
                return SimpleCheckRecipeResult.ofFailurePersistOnShutdown("void_miner_no_ores");
            }
            cycleDropMap = dropMap;
            setCycle(ExMinerCycle.start(tier, batch, mining.getVmdOutputMultiplier(), dimension));
        }
        return result;
    }

    /**
     * 不进入 GTNL 的 checkProcessing HEAD：其换表会通过 selected.setSize 清空跨维度勾选。
     * 调用 GT 的原周期和耗气入口，保留 GTNL 超频、128 tick 批量和 20 L 扣气注入。
     */
    private CheckRecipeResult startWithExFilter(VoidMinerOutputAccessor mining) {
        vmd$refreshExFilter();
        if (!overrideWarning.isEmpty() || !mining.isVmdMiningAllowed() || mining.getVmdTotalWeight() <= 0) {
            // 拒绝开新批次即可；stopMachine 会关闭玩家的工作开关，阻断恢复事件。
            mMaxProgresstime = 0;
            mProgresstime = 0;
            return SimpleCheckRecipeResult.ofFailurePersistOnShutdown(
                mining.isVmdMiningAllowed() ? "void_miner_no_ores" : "void_miner_wrong_dim");
        }
        if (!ExMinerTables.registered(filterDimension, dropMap, extraDropMap) || indexedOres != dropMap.getOres()) {
            LOG.error("EX preview table '{}' is no longer registered; refusing to consume gas", filterDimension);
            return SimpleCheckRecipeResult.ofFailurePersistOnShutdown("void_miner_no_ores");
        }
        setElectricityStats();
        mining.invokeVmdHandleFluidConsumption();
        return SimpleCheckRecipeResult.ofSuccess("drill_extracting_ores");
    }

    private void setCycle(ExMinerCycle next) {
        cycle = next;
        if (cycle == ExMinerCycle.IDLE) {
            cycleDropMap = null;
            nextTableRetry = -1;
            legacyMarker = "";
        }
        // GT 的 WAILA 通过 int mEUt 的负号选择耗电分支，再调用 getActualEnergyUsage 读取完整 long。
        mEUt = -(int) Math.min(cycleBaseEuPerTick(), Integer.MAX_VALUE);
    }

    private long cycleBaseEuPerTick() {
        if (mMaxProgresstime <= 0 || cycle.tier < 0) return 0;
        return ExMinerPower.baseEuPerTick(GTValues.V[cycle.tier]);
    }

    /** 扫描仪、WAILA 和运行扣电共用同一 long 值。 */
    @Override
    public long getActualEnergyUsage() {
        return ExMinerPower.actualEuPerTick(cycleBaseEuPerTick(), mEfficiency);
    }

    @Override
    public long getEUtForDamageCalc() {
        return -cycleBaseEuPerTick();
    }

    /** EX 自行向普通与异构仓扣一次电，兼容改用私有功率字段的 GTNL 虚空矿机。 */
    @Override
    public boolean onRunningTick(ItemStack stack) {
        if (mMaxProgresstime <= 0) return true;
        if (!restoreCycleTable()) return false;
        if (cycle.tier >= 0 && drainEnergyInput(getActualEnergyUsage())) return true;
        stopMachine(ShutDownReasonRegistry.POWER_LOSS);
        return false;
    }

    @Override
    public void stopMachine(ShutDownReason reason) {
        super.stopMachine(reason);
        setCycle(ExMinerCycle.IDLE);
    }

    /** 有效电压档：普通仓与异构仓统一折算，无有效仓 -1（GT 超频语义，见 {@link EnergyHatchTiers}）。 */
    private int getMaxEnergyHatchTier() {
        return EnergyHatchTiers.exMinerTier(mEnergyHatches, mExoticEnergyHatches);
    }

    /** 复刻 GT5u 5.09.51.x 的气体提示行构建（5.09.54.x 已移除该方法）。 */
    private String createGasString(EnumChatFormatting color, String gas, int boost) {
        return String.format(
            "%s%s%s : %s%dx%s",
            color,
            gas,
            EnumChatFormatting.GRAY,
            EnumChatFormatting.GOLD,
            boost,
            EnumChatFormatting.GRAY);
    }
}
