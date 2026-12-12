package com.jdz.vmd.mixin.mixins;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.cleanroommc.modularui.utils.item.ItemStackHandler;
import com.jdz.vmd.api.IVoidMinerOverride;
import com.jdz.vmd.common.tileentities.ExMinerTables;
import com.jdz.vmd.common.tileentities.ExVoidMinerFilter;
import com.jdz.vmd.common.tileentities.ExVoidMinerFilter.Operation;
import com.jdz.vmd.common.tileentities.ExVoidMinerFilter.View;
import com.jdz.vmd.common.tileentities.MTEVoidMinerEXBase;
import com.jdz.vmd.mixin.ExOverrideRefreshPolicy;
import com.jdz.vmd.mixin.ExOverrideRefreshPolicy.Action;

import bwcrossmod.galacticgreg.MTEVoidMinerBase;
import bwcrossmod.galacticgreg.VoidMinerUtility;
import bwcrossmod.galacticgreg.VoidMinerUtility.DropMap;
import galacticgreg.api.ModDimensionDef;
import galacticgreg.api.enums.DimensionDef;
import gregtech.api.interfaces.IOreMaterial;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEEnhancedMultiBlockBase;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.common.ores.OreManager;
import gtneioreplugin.plugin.item.ItemDimensionDisplay;
import gtneioreplugin.util.DimensionHelper;

/**
 * 控制器槽内的 GTNEI 维度显示方块可覆写矿表，即使机器位于没有矿表的私人维度。
 * 逻辑移植自 Void-Miner-Tweak-Mod；独立版 vmtweak 存在时由 {@code VmdMixinPlugin} 让位。
 */
@SuppressWarnings("rawtypes")
@Mixin(MTEVoidMinerBase.class)
public abstract class VMDVoidMinerBaseMixin extends MTEEnhancedMultiBlockBase implements IVoidMinerOverride {

    // region MTEVoidMinerBase 的 Shadow 字段

    @Shadow(remap = false)
    private float totalWeight;

    @Shadow(remap = false)
    public VoidMinerUtility.DropMap dropMap;

    @Shadow(remap = false)
    public VoidMinerUtility.DropMap extraDropMap;

    @Shadow(remap = false)
    private ModDimensionDef dimensionDef;

    @Shadow(remap = false)
    private boolean canVoidMine;

    @Shadow(remap = false)
    public ItemStackHandler selected;

    @Shadow(remap = false)
    public boolean blacklist;

    // endregion

    // region 维度覆写的独有状态

    /** 记录读取维度覆写槽的异常。 */
    @Unique
    private static final Logger VMD$LOG = LogManager.getLogger("CheaperVoidMiners");

    /** 覆写失败时在 GUI 显示的警告消息（lang 键原文）。 */
    @Unique
    private String vmd$warning = "";

    /** 上一次覆写的维度缩写（如 "Ow"、"Ne"）；"None" 表示无覆写。 */
    @Unique
    private String vmd$lastDimOverride = "None";

    /** 维度覆写每次变化时自增的单调计数器，供 GUI 检测变化刷新过滤面板。 */
    @Unique
    private int vmd$dimChangeVersion = 0;

    /** 维度策略是否已完成首次解析，独立于读档后先完工而延迟建立的产出索引。 */
    @Unique
    private boolean vmd$hasResolvedExFilter;

    /**
     * 最后一次成功生效的 EX marker（null=从未成功或已确认移除覆写）。仅在解析成功或确认移除时更新；
     * 解析失败与槽位空窗期间保持原值，保证 GUI 覆写文本与真实状态一致。
     */
    @Unique
    private String vmd$exMarker;

    /** Session-only counter for rejected EX filter actions; drives a corrective snapshot push; not persisted. */
    @Unique
    private int vmd$exFilterSyncEpoch = 0;

    /**
     * EX 空窗去抖与解析失败节流重试的状态机（见 {@link ExOverrideRefreshPolicy}）。实例级会话态，
     * 不持久化（重启后按 NBT 与槽位内容重建）；字段挂在 TE 实例上，机器实例之间互不共享。
     */
    @Unique
    private ExOverrideRefreshPolicy vmd$refreshPolicy = new ExOverrideRefreshPolicy();

    // endregion

    protected VMDVoidMinerBaseMixin(String aName) {
        super(aName);
    }

    // region calculateDropMap 覆写

    /** 仅当内置建表真正执行后才监听换表，避免覆盖 GTNL 的解析结果。 */
    @Unique
    private boolean vmd$builtInTable;

    /** 贫矿已由外层包装追加；在 GTNL 默认 order 1000 的可取消回调之后才处理内置建表。 */
    @Inject(method = "onFirstTick", at = @At("HEAD"), order = 1100, require = 1, remap = false, cancellable = true)
    private void vmd$onFirstTick(IGregTechTileEntity aBaseMetaTileEntity, CallbackInfo ci) {
        if (ci.isCancelled()) return;
        ci.cancel();
        super.onFirstTick(aBaseMetaTileEntity);
        vmd$recalculateDropMap();
    }

    /** 与首 tick 保持相同注入顺序，仅在外部未接管时解析内置覆写。 */
    @Inject(method = "calculateDropMap", at = @At("HEAD"), order = 1100, require = 1, remap = false, cancellable = true)
    private void vmd$onCalculateDropMap(CallbackInfo ci) {
        if (ci.isCancelled()) return;
        ci.cancel();
        vmd$recalculateDropMap();
    }

    @Unique
    private void vmd$recalculateDropMap() {
        if (vmd$isEx()) {
            if (getBaseMetaTileEntity().isServerSide()) vmd$refreshExDropMap();
            return;
        }
        vmd$builtInTable = true;
        this.dropMap = null;
        this.extraDropMap = null;
        this.totalWeight = 0;
        this.canVoidMine = false;
        this.vmd$warning = "";

        if (getBaseMetaTileEntity() != null) {
            this.dimensionDef = DimensionDef.getDefForWorld(getBaseMetaTileEntity().getWorld());
        }

        String overrideAbbr = vmd$readOverrideSlot();
        boolean hasOverride = !"None".equals(overrideAbbr);

        if (hasOverride) {
            String targetDimName = DimensionHelper.ABBR_TO_INTERNAL.get(overrideAbbr);
            if (targetDimName != null && VoidMinerUtility.dropMapsByDimName.containsKey(targetDimName)) {
                this.canVoidMine = true;
                this.dropMap = VoidMinerUtility.dropMapsByDimName.get(targetDimName);
                this.extraDropMap = VoidMinerUtility.extraDropsByDimName
                    .getOrDefault(targetDimName, new VoidMinerUtility.DropMap());
                this.dropMap.isDistributionCached(this.extraDropMap);
                this.totalWeight = dropMap.getTotalWeight() + extraDropMap.getTotalWeight();
                return;
            }
            // 覆写已尝试但目标维度无矿表数据
            this.vmd$warning = "vmd.gui.override.error";
        }

        if (this.dimensionDef == null || !this.dimensionDef.canBeVoidMined()) {
            // GalacticGreg 未注册的私人维度：放置空矿表，保证 GUI 中过滤齿轮按钮仍然可见。
            this.dropMap = new VoidMinerUtility.DropMap();
            this.extraDropMap = new VoidMinerUtility.DropMap();
            return;
        }

        this.canVoidMine = true;
        String actualDimName = this.dimensionDef.getDimensionName();
        this.dropMap = VoidMinerUtility.dropMapsByDimName.getOrDefault(actualDimName, new VoidMinerUtility.DropMap());
        this.extraDropMap = VoidMinerUtility.extraDropsByDimName
            .getOrDefault(actualDimName, new VoidMinerUtility.DropMap());
        this.dropMap.isDistributionCached(this.extraDropMap);
        this.totalWeight = dropMap.getTotalWeight() + extraDropMap.getTotalWeight();

        if (hasOverride) {
            if (this.totalWeight > 0) {
                this.vmd$warning = "vmd.gui.override.failed";
            } else {
                this.vmd$warning = "vmd.gui.override.error";
            }
        }
    }

    /** Whether this machine uses the EX-only, server-owned ore filter. */
    @Unique
    private boolean vmd$isEx() {
        return (Object) this instanceof MTEVoidMinerEXBase;
    }

    /** 解析 GT 实际产出的矿表，面板和数据棒共享同一份索引和维度标识。 */
    @Unique
    private void vmd$resolveExDropMap(String marker, long nowTick) {
        dimensionDef = DimensionDef.getDefForWorld(getBaseMetaTileEntity().getWorld());
        String target = marker == null ? null : DimensionHelper.ABBR_TO_INTERNAL.get(marker);
        if (target != null && vmd$tryApplyExDropMap(target)) {
            canVoidMine = true;
            vmd$exMarker = marker;
            vmd$lastDimOverride = marker;
            vmd$warning = "";
            vmd$indexExFilter(target);
            vmd$refreshPolicy.onResolveResult(marker, true, nowTick);
            return;
        }
        int failures = vmd$refreshPolicy.onResolveResult(marker, false, nowTick);
        if (failures == ExOverrideRefreshPolicy.MAX_RESOLVE_FAILURES) {
            VMD$LOG.warn("EX override '{}' unavailable after {} attempts; suspending retries", marker, failures);
        } else if (failures == 1) {
            VMD$LOG.warn(
                "EX override '{}' unavailable ({}); retrying every {} ticks",
                marker,
                target == null ? "unknown abbreviation" : "empty or weightless distribution",
                ExOverrideRefreshPolicy.RETRY_INTERVAL_TICKS);
        }
        // 已有旧表则连同勾选和版本一起保留；首次失败仅为 GUI 建立实际维度表或空表。
        if (marker != null && vmd$hasResolvedExFilter) return;
        dropMap = null;
        extraDropMap = null;
        totalWeight = 0;
        boolean canMineActualDimension = dimensionDef != null && dimensionDef.canBeVoidMined();
        canVoidMine = canMineActualDimension;
        String actual = canMineActualDimension ? dimensionDef.getDimensionName() : null;
        boolean applied = actual != null && vmd$tryApplyExDropMap(actual);

        if (marker == null) {
            vmd$exMarker = null;
            vmd$lastDimOverride = "None";
            vmd$warning = "";
        }
        vmd$indexExFilter(applied ? actual : null);
    }

    /** Applies a mineable distribution; an extra-only dimension uses a local base without registering it in GT. */
    @Unique
    private boolean vmd$tryApplyExDropMap(String dimensionName) {
        DropMap base = ExMinerTables.resolve(dimensionName);
        if (base == null) return false;
        dropMap = base;
        extraDropMap = VoidMinerUtility.extraDropsByDimName.get(dimensionName);
        totalWeight = base.getTotalWeight();
        return true;
    }

    /**
     * Updates on initial use or controller-slot change even when checkProcessing is not running.
     * 换表决策（空窗去抖/失败节流/稳态幂等）全部交给 {@link ExOverrideRefreshPolicy}；此处只负责
     * 读取 marker 与执行 RESOLVE 动作。
     */
    @Unique
    private void vmd$refreshExDropMap() {
        String marker = vmd$exMiner().readExMarker();
        final long nowTick = getBaseMetaTileEntity().getWorld()
            .getTotalWorldTime();
        if (vmd$refreshPolicy.onRefresh(!vmd$hasResolvedExFilter, vmd$exMarker, marker, nowTick) == Action.RESOLVE) {
            vmd$resolveExDropMap(marker, nowTick);
        }
        // 换回原表也属于恢复。GT 的空闲检查由事件驱动，只请求复查，不改变玩家的工作开关。
        vmd$warning = vmd$refreshPolicy.blocksStart(marker) ? "vmd.gui.override.error" : "";
        boolean ready = vmd$warning.isEmpty() && canVoidMine && totalWeight > 0;
        if (vmd$refreshPolicy.shouldScheduleCheck(ready, mMaxProgresstime <= 0, isAllowedToWork())) {
            scheduleRecipeCheckImmediate();
        }
    }

    /** 读取控制器槽位中维度方块的维度缩写；变化时更新 {@link #vmd$lastDimOverride} 并清零 totalWeight。 */
    @Unique
    private String vmd$readOverrideSlot() {
        String dimAbbr;
        try {
            dimAbbr = Optional.ofNullable(getControllerSlot())
                .filter(s -> s.getItem() instanceof ItemDimensionDisplay)
                .map(ItemDimensionDisplay::getDimension)
                .orElse("None");
        } catch (RuntimeException e) {
            // 读取失败视为无覆写（vmtweak 回退语义），记 WARN 不中断。
            VMD$LOG.warn("Failed to read the dimension override slot, falling back to no override", e);
            dimAbbr = "None";
        }

        if (!Objects.equals(dimAbbr, vmd$lastDimOverride)) {
            vmd$lastDimOverride = dimAbbr;
            this.totalWeight = 0;
        }
        return dimAbbr;
    }

    // endregion

    // region NBT 持久化

    @Inject(method = "saveNBTData", at = @At("HEAD"), require = 1, remap = false)
    private void vmd$onSaveNBT(NBTTagCompound aNBT, CallbackInfo ci) {
        if (ci.isCancelled()) return;
        aNBT.setString("vmd$lastDimOverride", this.vmd$lastDimOverride);
    }

    @Inject(method = "loadNBTData", at = @At("HEAD"), require = 1, remap = false)
    private void vmd$onLoadNBT(NBTTagCompound aNBT, CallbackInfo ci) {
        if (ci.isCancelled()) return;
        this.vmd$hasResolvedExFilter = false;
        this.vmd$exMarker = null;
        this.vmd$refreshPolicy = new ExOverrideRefreshPolicy();
        this.vmd$lastDimOverride = aNBT.getString("vmd$lastDimOverride");
        if (this.vmd$lastDimOverride.isEmpty() && aNBT.hasKey("vmtweak$lastDimOverride")) {
            // 用户此前安装过独立版 vmtweak：新键缺失时回退读旧键，存档平滑迁移。
            this.vmd$lastDimOverride = aNBT.getString("vmtweak$lastDimOverride");
        }
        if (this.vmd$lastDimOverride.isEmpty()) {
            this.vmd$lastDimOverride = "None";
        }
    }

    // endregion

    // region 处理周期：检测槽位变化

    @Inject(method = "checkProcessing", at = @At("HEAD"), require = 1, remap = false)
    private void vmd$onCheckProcessing(CallbackInfoReturnable<CheckRecipeResult> cir) {
        if (cir.isCancelled()) return;
        if (vmd$isEx() || !vmd$builtInTable) return;
        String prev = vmd$lastDimOverride;
        vmd$readOverrideSlot();
        if (!Objects.equals(prev, vmd$lastDimOverride)) {
            vmd$dimChangeVersion++;
            vmd$recalculateDropMap();
        }
    }

    // endregion

    // region 普通虚空矿机的材料匹配

    /** 非 EX 路径保留同材料的围岩和大小矿宽匹配；未匹配时仍走 GT 原版比较。 */
    @Inject(method = "contains", at = @At("HEAD"), require = 1, remap = false, cancellable = true)
    private static void vmd$onContains(List<ItemStack> list, ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (cir.isCancelled()) return;
        if (vmd$matchesByMaterial(list, stack)) cir.setReturnValue(true);
    }

    /** 逐条比对列表与目标方块的矿物材料，任一条目与目标同材料即命中。 */
    @Unique
    private static boolean vmd$matchesByMaterial(List<ItemStack> list, ItemStack stack) {
        if (list == null || list.isEmpty() || stack == null) return false;
        final IOreMaterial material = OreManager.getMaterial(stack);
        if (material == null) return false;
        for (ItemStack cursor : list) {
            if (cursor == null) continue;
            if (OreManager.getMaterial(cursor) == material) return true;
        }
        return false;
    }

    // endregion

    // region IVoidMinerOverride 接口实现

    /** 仅在 EX 分支调用，取得该控制器唯一的矿表索引。 */
    @Unique
    private MTEVoidMinerEXBase<?> vmd$exMiner() {
        return (MTEVoidMinerEXBase<?>) (Object) this;
    }

    @Unique
    private void vmd$indexExFilter(String dimensionName) {
        vmd$exMiner().indexOreFilter(dimensionName, vmd$exMarker);
        vmd$hasResolvedExFilter = true;
    }

    @Unique
    @Override
    public void vmd$refreshExFilter() {
        if (vmd$isEx() && getBaseMetaTileEntity().isServerSide()) vmd$refreshExDropMap();
    }

    @Unique
    @Override
    public View vmd$getExFilterView() {
        if (!vmd$isEx() || !getBaseMetaTileEntity().isServerSide()) return View.EMPTY;
        vmd$refreshExDropMap();
        return vmd$exMiner().getOreFilter()
            .view(selected, blacklist);
    }

    @Unique
    @Override
    public void vmd$applyExFilterAction(long revision, int row, Operation operation) {
        if (!vmd$isEx() || !getBaseMetaTileEntity().isServerSide()) return;
        vmd$refreshExDropMap();
        final ExVoidMinerFilter filter = vmd$exMiner().getOreFilter();
        if (!filter.accepts(revision, row, operation)) {
            // 请求被拒：自增纪元促面板重推权威快照。
            VMD$LOG.debug(
                "Rejected EX filter action: expected revision {}, actual revision {}, row {}, operation {}",
                revision,
                filter.revision(),
                row,
                operation);
            vmd$exFilterSyncEpoch++;
            return;
        }
        if (operation.isMode()) {
            boolean nextMode = filter.editMode(blacklist, revision, row, operation);
            if (blacklist == nextMode) return;
            blacklist = nextMode;
        } else {
            ItemStackHandler nextSelection = filter.edit(selected, revision, row, operation);
            if (nextSelection == selected) return;
            selected = nextSelection;
        }
        markDirty();
    }

    @Unique
    @Override
    public int vmd$getExFilterSyncEpoch() {
        return vmd$exFilterSyncEpoch;
    }

    @Unique
    @Override
    public int vmd$getDimChangeVersion() {
        return vmd$dimChangeVersion;
    }

    /** @return 当前警告消息（lang 键原文），无警告时为空字符串。 */
    @Unique
    @Override
    public String vmd$getWarning() {
        return vmd$warning;
    }

    /** @return 无覆写空串；成功为维度缩写；警告为带 {@code !} 前缀的 lang 键，本地化由客户端完成。 */
    @Unique
    @Override
    public String vmd$getOverrideDisplayText() {
        if (!vmd$warning.isEmpty()) return "!" + vmd$warning;
        if ("None".equals(vmd$lastDimOverride)) {
            return "";
        }
        return vmd$lastDimOverride;
    }

    // endregion
}
