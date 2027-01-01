package com.jdz.vmd.common.tileentities;

import static com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil.formatNumber;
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
import bwcrossmod.galacticgreg.VoidMinerUtility.DropMap;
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
import gregtech.api.util.ItemEjectionHelper;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.shutdown.ShutDownReason;
import gregtech.api.util.shutdown.ShutDownReasonRegistry;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gtneioreplugin.plugin.item.ItemDimensionDisplay;
import gtneioreplugin.util.DimensionHelper;

/**
 * 虚空矿机 EX 的基类。每轮抽多次矿，逐次过滤，整批合并后输出。
 * 控制器槽里的维度方块可以指定矿表（来自 Void-Miner-Tweak-Mod），只对 EX 生效。矿表见 {@link ExMinerTables}。
 */
public abstract class MTEVoidMinerEXBase<T extends MTEVoidMinerEXBase<T>> extends MTEVoidMinerBase<T>
    implements IVoidMinerOverride {

    private static final Logger LOG = LogManager.getLogger("CheaperVoidMiners");

    /** 维度缩写的存档键，{@link ExMinerCycle} 也会读取。 */
    private static final String LAST_OVERRIDE = "vmd$lastDimOverride";

    /** 与父类的私有常量相同，单位 L/s，只用于提示。 */
    private static final int NOBLE_GAS_SUPPLY_RATE_PER_SECOND = 2;

    /** 正在进行的一批。 */
    private ExMinerCycle cycle = ExMinerCycle.IDLE;

    /** 正在进行的一批所用的矿表，可能与界面上的 dropMap 不同。 */
    private DropMap cycleDropMap;

    /** 已经采出、还没放进输出总线的矿石。 */
    private final ExOreBacklog backlog = new ExOreBacklog();

    /** 读档后找不到矿表时，下次重试的世界时间。等待期间不耗电也不推进。 */
    private long nextTableRetry = -1;

    /** 旧存档里的维度缩写，要等世界加载后才能解析。 */
    private String legacyMarker = "";

    /** 建立 oreFilter 时的矿石列表，用来判断索引是否过期。 */
    private ItemId[] indexedOres;

    /** 当前矿表的注册名。 */
    private String filterDimension;

    /** 建立索引时槽里的维度缩写。与现在不同，说明方块刚换过。 */
    private String filterMarker;

    /** 当前矿表的过滤索引，界面和完工时共用。 */
    private ExVoidMinerFilter oreFilter;

    /** 矿表版本号，换表时加 1。面板拿着旧版本号的操作会被拒绝。 */
    private long oreFilterRevision;

    /** 界面警告的 lang 键。不为空时不开始新的一批。 */
    private String overrideWarning = "";

    /** 生效的维度缩写，随存档保存。“None” 表示没有覆写。 */
    private String lastDimOverride = "None";

    /** 生效的维度缩写，不存档，没有覆写时为 null。换方块期间和解析失败时保持原值。 */
    private String activeMarker;

    /** 是否已经确定过一次矿表。 */
    private boolean targetResolved;

    /** 过滤操作被拒绝的次数，变化时面板会重新同步。 */
    private int filterSyncEpoch;

    /** 决定何时换表、何时重试。 */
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
                // 多安、无线和激光能源仓都会进入 mExoticEnergyHatches。
                buildHatchAdder(clazz).atLeast(InputHatch, OutputBus, InputBus, Maintenance, Energy.or(ExoticEnergy))
                    .hint(1)
                    .casingIndex(getControllerTextureIndex())
                    .buildAndChain(
                        getItemList().getBlock(),
                        getItemList().get(0)
                            .getItemDamage()))
            .build();
    }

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

    /** 父类不清 mExoticEnergyHatches，拆掉的仓会继续被抽电。 */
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
            // 旧存档没有记录电压档，按现在的能源仓补上。
            setCycle(cycle.resolveTier(tier));
        }
    }

    /** 只装多安或激光仓时，父类的检查会误报缺少能源仓。 */
    @Override
    protected void checkHatches(List<StructureError> errors) {
        checkHasAnyEnergy(errors);
        checkOneMaintenanceHatch(errors);
        checkHasOutputBus(errors);
    }

    /** 父类只从普通能源仓抽电。 */
    @Override
    public boolean drainEnergyInput(long aEU) {
        return ExoticEnergyInputHelper.drainEnergy(aEU, Iterables.concat(mEnergyHatches, mExoticEnergyHatches));
    }

    /** 不调用父类：GT 遇到能采矿但没有矿表的维度会空指针，GTNL 和 vmtweak 也会在那里换表。 */
    @Override
    public void onFirstTick(IGregTechTileEntity tile) {
        vmd$refreshExFilter();
        if (tile.isServerSide() && mMaxProgresstime > 0) restoreCycleTable();
    }

    /** 生产途中也要处理换方块和重试。 */
    @Override
    public void onPostTick(IGregTechTileEntity tile, long tick) {
        vmd$refreshExFilter();
        super.onPostTick(tile, tick);
    }

    /** 维度方块变化时更新矿表。是否换表由 {@link ExOverrideRefreshPolicy} 决定。 */
    @Override
    public void vmd$refreshExFilter() {
        if (!getBaseMetaTileEntity().isServerSide()) return;
        final String marker = readExMarker();
        final long nowTick = getBaseMetaTileEntity().getWorld()
            .getTotalWorldTime();
        if (refreshPolicy.onRefresh(!targetResolved, activeMarker, marker, nowTick) == Action.RESOLVE) {
            resolveDropMap(marker, nowTick);
        }
        // 矿表恢复后要主动请求一次检查，GT 不会轮询空闲的机器。不改变玩家的开关状态。
        overrideWarning = refreshPolicy.blocksStart(marker) ? "vmd.gui.override.error" : "";
        final VoidMinerOutputAccessor mining = (VoidMinerOutputAccessor) this;
        final boolean ready = overrideWarning.isEmpty() && mining.isVmdMiningAllowed()
            && mining.getVmdTotalWeight() > 0;
        if (refreshPolicy.shouldScheduleCheck(ready, mMaxProgresstime <= 0, isAllowedToWork())) {
            scheduleRecipeCheckImmediate();
        }
    }

    /** 按维度缩写取得矿表。失败时安排重试。 */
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
        // 已经有矿表就继续显示旧表。第一次就失败时，用所在维度的矿表供界面显示。
        if (marker != null && targetResolved) return;
        final ModDimensionDef local = DimensionDef.getDefForWorld(getBaseMetaTileEntity().getWorld());
        final String actual = local != null && local.canBeVoidMined() ? local.getDimensionName() : null;
        final VoidMinerOutputAccessor mining = (VoidMinerOutputAccessor) this;
        dropMap = null;
        mining.setVmdTotalWeight(0);
        mining.setVmdMiningAllowed(actual != null);
        final boolean applied = actual != null && tryApplyDropMap(actual);
        if (marker == null) {
            activeMarker = null;
            lastDimOverride = "None";
        }
        commitTarget(applied ? actual : null);
    }

    private boolean tryApplyDropMap(String dimensionName) {
        final DropMap table = ExMinerTables.resolve(dimensionName);
        if (table == null) return false;
        dropMap = table;
        ((VoidMinerOutputAccessor) this).setVmdTotalWeight(table.getTotalWeight());
        return true;
    }

    private void commitTarget(String dimensionName) {
        indexOreFilter(dimensionName, activeMarker);
        targetResolved = true;
    }

    @Override
    public View vmd$getExFilterView() {
        if (!getBaseMetaTileEntity().isServerSide()) return View.EMPTY;
        vmd$refreshExFilter();
        return getOreFilter().view(selected, blacklist);
    }

    @Override
    public void vmd$applyExFilterAction(long revision, int row, Operation operation) {
        if (!getBaseMetaTileEntity().isServerSide()) return;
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

    /** @return 维度缩写；没有方块时为 null；有方块但读不出时为空串 */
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

    /** 矿表是否可用，而且与槽里的方块一致。换方块期间不能复制或粘贴数据棒。 */
    private boolean hasCurrentFilterTarget() {
        return filterDimension != null && dropMap != null
            && indexedOres == dropMap.getOres()
            && getBaseMetaTileEntity().isServerSide()
            && overrideWarning.isEmpty()
            && Objects.equals(filterMarker, readExMarker());
    }

    /** 复制失败时 GT 仍会清空数据棒，所以 EX 自己处理，成功后才写入。 */
    @Override
    public void onLeftclick(IGregTechTileEntity tile, EntityPlayer player) {
        if (!tile.isServerSide()) {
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

    /** 不调用父类：GTNL 会在那里重建矿表并清空勾选。 */
    @Override
    public NBTTagCompound getCopiedData(EntityPlayer player) {
        if (!hasCurrentFilterTarget()) return null;
        return ExFilterData.copy(
            filterDimension,
            oreFilter.copySelection(selected)
                .serializeNBT(),
            blacklist,
            oreFilter.selectsExclusive(selected));
    }

    /** 全部校验通过后才替换勾选。 */
    @Override
    public boolean pasteCopiedData(EntityPlayer player, NBTTagCompound tag) {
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

    @Override
    protected MTEMultiBlockBaseGui<?> getGui() {
        return new ExVoidMinerGui(this);
    }

    /** 为当前矿表建立新的过滤索引，版本号加 1。 */
    public void indexOreFilter(String dimensionName, String marker) {
        filterDimension = dimensionName;
        filterMarker = marker;
        indexedOres = dropMap == null ? null : dropMap.getOres();
        oreFilter = new ExVoidMinerFilter(++oreFilterRevision, indexedOres, ExMinerTables.sharedOres(dimensionName));
    }

    public ExVoidMinerFilter getOreFilter() {
        final ItemId[] ores = dropMap == null ? null : dropMap.getOres();
        if (oreFilter == null || indexedOres != ores) indexOreFilter(null, null);
        return oreFilter;
    }

    /** 旧存档明确记录没有覆写时，用所在维度，不看现在槽里的方块。 */
    private String legacyTableName() {
        if (legacyMarker.isEmpty()) return filterDimension;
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

    /** 找回这一批的矿表。找不到时保留进度，绝不改用别的矿表。 */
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

    /** GT 的 nextOre 从 dropMap 抽矿，所以抽矿时临时换成这一批的矿表。 */
    @Override
    protected void outputAfterRecipe() {
        if (!getBaseMetaTileEntity().isServerSide()) return;
        final VoidMinerOutputAccessor mining = (VoidMinerOutputAccessor) this;
        final DropMap preview = dropMap;
        final ExVoidMinerFilter filter = cycleDropMap == preview ? getOreFilter()
            : new ExVoidMinerFilter(oreFilterRevision, cycleDropMap.getOres(), null);
        try {
            dropMap = cycleDropMap;
            final Set<ItemId> selections = filter.effectiveSelectionKeys(selected);
            ExMinerYield.distribute(
                ExMinerYield.amount(cycle.multiplier, getMinTier(), cycle.tier),
                cycle.rolls,
                ExMinerYield.drawsPerRound(TIER_MULTIPLIER),
                mining::invokeVmdNextOre,
                ore -> filter.keepsOutput(selections, blacklist, ore),
                backlog::add);
        } finally {
            dropMap = preview;
        }
        recipesDone += cycle.additionalRecipes();
        markDirty();
        drainBacklog(getBaseMetaTileEntity().getTimer());
        updateSlots();
    }

    /** 关机后也要继续排出。 */
    @Override
    protected void runMachine(IGregTechTileEntity tile, long tick) {
        super.runMachine(tile, tick);
        if (backlog.isDue(tick) && drainBacklog(tick) && mMaxProgresstime <= 0) scheduleRecipeCheckImmediate();
    }

    /** 把积压的矿石放进输出总线。返回是否放进了至少一个。 */
    private boolean drainBacklog(long tick) {
        if (backlog.isEmpty()) return false;
        // 第二个参数必须为 true，否则 GT 会把装不下的量也算作已接收。
        final ItemEjectionHelper buses = new ItemEjectionHelper(getOutputBusses(), true);
        final boolean moved = backlog.drain(tick, buses::ejectStack);
        if (moved) {
            buses.commit();
            markDirty();
        }
        return moved;
    }

    /** 等待排出的矿石数量，供界面显示。 */
    public long getPendingOreAmount() {
        return backlog.total();
    }

    /** 拆下控制器时，没排出的矿石跟着物品走，放回去后继续排出。 */
    @Override
    public void setItemNBT(NBTTagCompound tag) {
        super.setItemNBT(tag);
        backlog.save(tag);
    }

    @Override
    public void addAdditionalTooltipInformation(ItemStack stack, List<String> tooltip) {
        super.addAdditionalTooltipInformation(stack, tooltip);
        final long pending = ExOreBacklog.savedTotal(stack.getTagCompound());
        if (pending > 0) {
            tooltip.add(StatCollector.translateToLocalFormatted("vmd.ex.item.pending_ores", formatNumber(pending)));
        }
    }

    /** EX 不用 mOutputItems，读档时清空，避免界面显示旧存档留下的产物。 */
    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        lastDimOverride = tag.getString(LAST_OVERRIDE);
        // 兼容独立版 vmtweak 的存档。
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
        backlog.load(tag);
    }

    /** GTNL 会在父类保存时把 mEUt 改成能源仓的总功率，这里写回实际耗电。 */
    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        tag.setString(LAST_OVERRIDE, lastDimOverride);
        tag.setLong("mEUt", -cycleBaseEuPerTick());
        (mMaxProgresstime > 0 ? cycle : ExMinerCycle.IDLE).save(tag);
        backlog.save(tag);
    }

    /** 不调用父类，避免其他模组在那里换表。 */
    @Override
    public CheckRecipeResult checkProcessing() {
        setCycle(ExMinerCycle.IDLE);
        final int tier = getMaxEnergyHatchTier();
        if (tier < getMinTier()) {
            return CheckRecipeResultRegistry.insufficientPower(ExMinerPower.requiredEuPerTick(getMinTier()));
        }
        final VoidMinerOutputAccessor mining = (VoidMinerOutputAccessor) this;
        // 必须在扣气之前检查。倍率沿用上一批的，读档后按没有气体计算。
        final int multiplier = Math.max(TIER_MULTIPLIER, mining.getVmdOutputMultiplier());
        if (backlog.total() > ExMinerYield.backlogLimit(ExMinerYield.amount(multiplier, getMinTier(), tier))) {
            return CheckRecipeResultRegistry.ITEM_OUTPUT_FULL;
        }
        final boolean batch = isBatchModeEnabled();
        final CheckRecipeResult result = startWithExFilter(mining);
        if (result.wasSuccessful()) {
            cycleDropMap = dropMap;
            setCycle(ExMinerCycle.start(tier, batch, mining.getVmdOutputMultiplier(), filterDimension));
        }
        return result;
    }

    /**
     * 不走 GTNL 的开工入口，它换表时会清空其他维度的勾选。
     * 周期和耗气仍调用 GT 的方法，GTNL 的加速和每次 20 L 的耗气因此有效。
     */
    private CheckRecipeResult startWithExFilter(VoidMinerOutputAccessor mining) {
        vmd$refreshExFilter();
        if (!overrideWarning.isEmpty() || !mining.isVmdMiningAllowed() || mining.getVmdTotalWeight() <= 0) {
            // 这里不能用 stopMachine，它会关掉玩家的开关，矿表恢复后就不会自动继续。
            mMaxProgresstime = 0;
            mProgresstime = 0;
            return SimpleCheckRecipeResult.ofFailurePersistOnShutdown(
                mining.isVmdMiningAllowed() ? "void_miner_no_ores" : "void_miner_wrong_dim");
        }
        if (!ExMinerTables.registered(filterDimension, dropMap) || indexedOres != dropMap.getOres()) {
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
        // WAILA 靠 mEUt 的负号判断是耗电，完整数值从 getActualEnergyUsage 读取。
        mEUt = -(int) Math.min(cycleBaseEuPerTick(), Integer.MAX_VALUE);
    }

    private long cycleBaseEuPerTick() {
        if (mMaxProgresstime <= 0 || cycle.tier < 0) return 0;
        return ExMinerPower.baseEuPerTick(cycle.tier);
    }

    @Override
    public long getActualEnergyUsage() {
        return ExMinerPower.actualEuPerTick(cycleBaseEuPerTick(), mEfficiency);
    }

    @Override
    public long getEUtForDamageCalc() {
        return -cycleBaseEuPerTick();
    }

    /** 自己扣电，不受 GTNL 影响。普通和多安能源仓都算。 */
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

    /** 没有可用的能源仓时为 -1，见 {@link EnergyHatchTiers}。 */
    private int getMaxEnergyHatchTier() {
        return EnergyHatchTiers.exMinerTier(mEnergyHatches, mExoticEnergyHatches);
    }

    /** GT5u 5.09.54 删除了这个方法，这里保留一份。 */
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
