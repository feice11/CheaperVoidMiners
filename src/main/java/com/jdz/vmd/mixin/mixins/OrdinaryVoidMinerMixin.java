package com.jdz.vmd.mixin.mixins;

import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentTranslation;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.cleanroommc.modularui.utils.item.ItemStackHandler;
import com.jdz.vmd.common.tileentities.MTEVoidMinerEXBase;
import com.jdz.vmd.common.tileentities.VoidOreTableHelper;
import com.jdz.vmd.mixin.OrdinaryMinerCycle;
import com.jdz.vmd.mixin.OrdinaryMinerFilter;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import bwcrossmod.galacticgreg.MTEVoidMinerBase;
import bwcrossmod.galacticgreg.VoidMinerUtility;
import bwcrossmod.galacticgreg.VoidMinerUtility.DropMap;
import galacticgreg.api.ModDimensionDef;
import galacticgreg.api.enums.DimensionDef;
import gregtech.api.enums.ItemList;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEEnhancedMultiBlockBase;
import gregtech.api.recipe.check.CheckRecipeResult;
import gtneioreplugin.plugin.item.ItemDimensionDisplay;

/** 在可取消的 HEAD 外保护普通矿机状态，既不探测 GTNL 类，也不替换它的建表逻辑。 */
@SuppressWarnings("rawtypes")
@Mixin(value = MTEVoidMinerBase.class, remap = false)
public abstract class OrdinaryVoidMinerMixin extends MTEEnhancedMultiBlockBase {

    /** GT 实际耗气倍率、批量抽数及旧档无气体时的机器倍率。 */
    @Shadow
    private int multiplier;

    @Shadow
    int batchMultiplier;

    @Shadow
    @Final
    protected byte TIER_MULTIPLIER;

    /** 缺表重试只调用原建表入口，不重复执行父类首 tick。 */
    @Shadow
    protected abstract void calculateDropMap();

    /** 只在普通机成功开工或加载在途存档后持有。 */
    @Unique
    private OrdinaryMinerCycle vmd$cycle;

    /** 已锁定的表无法重建时暂缓运行，不允许回退表消耗已付费的批次。 */
    @Unique
    private long vmd$retryAt = -1;

    protected OrdinaryVoidMinerMixin(String name) {
        super(name);
    }

    /** 损坏的数据棒不能使交互中断或覆盖现有勾选。 */
    @Unique
    private static final Logger VMD$FILTER_LOG = LogManager.getLogger("CheaperVoidMiners");

    /** 通过目标类的公开字段访问两种建表路径最终提交的表。 */
    @Unique
    private MTEVoidMinerBase<?> vmd$ordinaryHost() {
        return (MTEVoidMinerBase<?>) (Object) this;
    }

    /** GT 已保存当前勾选、黑白名单和玩家选定的下一批开关，只补写本批缺失数据。 */
    @Inject(method = "saveNBTData", at = @At("TAIL"), require = 1)
    private void vmd$saveCycle(NBTTagCompound tag, CallbackInfo ci) {
        if (vmd$ordinaryHost() instanceof MTEVoidMinerEXBase) return;
        OrdinaryMinerCycle.save(tag, vmd$cycle, mMaxProgresstime);
    }

    /** 在 GT 恢复进度和过滤槽之后识别是否需要续跑。 */
    @Inject(method = "loadNBTData", at = @At("TAIL"), require = 1)
    private void vmd$loadCycle(NBTTagCompound tag, CallbackInfo ci) {
        if (vmd$ordinaryHost() instanceof MTEVoidMinerEXBase) return;
        vmd$cycle = OrdinaryMinerCycle.load(tag, mMaxProgresstime, TIER_MULTIPLIER);
        vmd$retryAt = -1;
    }

    /** 先追加贫矿，再让实际提供方建表。MUI setSize 替换整个列表，须在调用前快照旧勾选。 */
    @WrapMethod(method = "onFirstTick", require = 1)
    private void vmd$firstTable(IGregTechTileEntity tile, Operation<Void> original) {
        VoidOreTableHelper.appendPoorOresToVoidMinerDropMaps();
        MTEVoidMinerBase<?> miner = vmd$ordinaryHost();
        if (miner instanceof MTEVoidMinerEXBase) {
            original.call(tile);
            return;
        }
        if (tile.isServerSide() && vmd$cycle != null && mMaxProgresstime > 0) {
            vmd$resumeTable(miner, tile, () -> original.call(tile));
            return;
        }
        List<ItemStack> saved = miner.selected.getStacks();
        original.call(tile);
        vmd$restoreRows(miner, saved);
    }

    /** 让原提供者同时恢复表、权重、可采标志与覆写状态；真实槽位留给下一次开工检查。 */
    @Unique
    private void vmd$resumeTable(MTEVoidMinerBase<?> miner, IGregTechTileEntity tile, Runnable build) {
        ItemStackHandler saved = miner.selected;
        miner.selected = new ItemStackHandler();
        try {
            vmd$cycle.rebuild(mInventory, getControllerSlotIndex(), ItemDimensionDisplay::getItem, build);
        } finally {
            miner.selected = saved;
        }
        String resolved = vmd$activeName(miner);
        if (!vmd$cycle.accepts(resolved)) {
            if (vmd$retryAt < 0) {
                VMD$FILTER_LOG.error(
                    "Ordinary miner expected table '{}', got '{}'; pausing cycle",
                    vmd$cycle.dimension,
                    resolved);
            }
            vmd$retryAt = tile.getTimer() + 100;
            return;
        }
        vmd$retryAt = -1;
        multiplier = vmd$cycle.multiplier;
        batchMultiplier = vmd$cycle.batchMultiplier;
        vmd$restoreRows(miner, saved.getStacks());
        if (vmd$cycle.dimension.isEmpty()) {
            // 旧档只补全一次，避免再次读档时改用玩家后来换入的方块。
            vmd$cycle = vmd$captureCycle(resolved, vmd$cycle.batchMode, vmd$cycle);
        }
    }

    /** 两种提供者分别实现耗电方法，在共同的运行入口之前等原矿表恢复。 */
    @Override
    protected void runMachine(IGregTechTileEntity tile, long tick) {
        if (vmd$retryAt >= 0 && mMaxProgresstime > 0 && vmd$cycle != null) {
            if (tile.getTimer() < vmd$retryAt) return;
            vmd$resumeTable(vmd$ordinaryHost(), tile, this::calculateDropMap);
            if (vmd$retryAt >= 0) return;
        }
        super.runMachine(tile, tick);
    }

    /** GTNL 换维度时即使行数相同也会清空槽位；仅在表确实被替换时重排。 */
    @WrapMethod(method = "checkProcessing", require = 1)
    private CheckRecipeResult vmd$processingTable(Operation<CheckRecipeResult> original) {
        MTEVoidMinerBase<?> miner = vmd$ordinaryHost();
        if (miner instanceof MTEVoidMinerEXBase) return original.call();
        DropMap previous = miner.dropMap;
        ItemStackHandler previousSelection = miner.selected;
        List<ItemStack> saved = previousSelection.getStacks();
        CheckRecipeResult result = original.call();
        if (previous != miner.dropMap || previousSelection != miner.selected
            || OrdinaryMinerFilter.changed(saved, miner.selected)) {
            vmd$restoreRows(miner, saved);
        }
        vmd$retryAt = -1;
        vmd$cycle = result.wasSuccessful() ? vmd$captureCycle(vmd$activeName(miner), batchMode, null) : null;
        return result;
    }

    /** 显示方块的缩写足以重建新方块；不保存真实库存引用或任意物品 NBT。 */
    @Unique
    private OrdinaryMinerCycle vmd$captureCycle(String dimension, boolean batch, OrdinaryMinerCycle legacy) {
        if (dimension == null) {
            VMD$FILTER_LOG.error("Cannot snapshot unregistered ordinary miner table");
            return null;
        }
        ItemStack slot = getControllerSlot();
        String marker = null;
        if (slot != null && slot.getItem() instanceof ItemDimensionDisplay) {
            try {
                marker = ItemDimensionDisplay.getDimension(slot);
            } catch (RuntimeException e) {
                // 与两种建表入口一致：读槽异常时采用实际已生效的本地表。
                VMD$FILTER_LOG.warn("Failed to snapshot ordinary miner marker for {}", dimension, e);
            }
        }
        if (legacy != null) return legacy.resolve(marker, dimension);
        return OrdinaryMinerCycle.start(marker, dimension, multiplier, batchMultiplier, batch);
    }

    /** 保持按行存储，既不保留失效槽，也不把旧的第 i 行当作新的第 i 行。 */
    @Unique
    private static void vmd$restoreRows(MTEVoidMinerBase<?> miner, List<ItemStack> saved) {
        miner.selected = OrdinaryMinerFilter.remap(saved, miner.dropMap == null ? null : miner.dropMap.getOres());
    }

    /** 读档后可能先完工；空分布不能进入外部无条件抽矿的 handleOutputs。 */
    @WrapMethod(method = "outputAfterRecipe", require = 1)
    private void vmd$requireDistribution(Operation<Void> original) {
        MTEVoidMinerBase<?> miner = vmd$ordinaryHost();
        if (miner instanceof MTEVoidMinerEXBase) {
            original.call();
            return;
        }
        if (!OrdinaryMinerFilter.usable(miner.dropMap)) return;
        boolean nextBatch = batchMode;
        boolean switchMode = vmd$cycle != null && nextBatch != vmd$cycle.batchMode;
        try {
            // GTNL 直接读 batchMode。临时换字段，不调用会触发配方检查的 setBatchMode。
            if (switchMode) batchMode = vmd$cycle.batchMode;
            original.call();
            vmd$cycle = null;
        } finally {
            if (switchMode) batchMode = nextBatch;
        }
    }

    /** 只使用实际表，绝不因复制或粘贴重算运行中的目标。 */
    @Unique
    private static String vmd$activeName(MTEVoidMinerBase<?> miner) {
        if (!OrdinaryMinerFilter.usable(miner.dropMap)) return null;
        String name = OrdinaryMinerFilter.dimension(VoidMinerUtility.dropMapsByDimName, miner.dropMap);
        if (name != null || VoidMinerUtility.dropMapsByDimName.containsValue(miner.dropMap)) return name;
        return OrdinaryMinerFilter.dimension(VoidMinerUtility.extraDropsByDimName, miner.extraDropMap);
    }

    /** 原版会无条件覆盖物品并提示成功，所以必须在赋值前完成复制。 */
    @WrapMethod(method = "onLeftclick", require = 1)
    private void vmd$writeStick(IGregTechTileEntity tile, EntityPlayer player, Operation<Void> original) {
        MTEVoidMinerBase<?> miner = vmd$ordinaryHost();
        if (miner instanceof MTEVoidMinerEXBase || !tile.isServerSide()) {
            original.call(tile, player);
            return;
        }
        ItemStack stick = player.inventory.getCurrentItem();
        if (!ItemList.Tool_DataStick.isStackEqual(stick, false, true)) {
            original.call(tile, player);
            return;
        }
        NBTTagCompound data = miner.getCopiedData(player);
        if (data == null) return;
        stick.stackTagCompound = data;
        stick.setStackDisplayName("Void Miner Filter Data");
        player.addChatMessage(new ChatComponentTranslation("GT5U.gui.text.data_stick.saved"));
    }

    /** 私人世界不一定有 dimensionDef，且所在世界并不代表抽矿目标。 */
    @WrapMethod(method = "getCopiedData", require = 1)
    private NBTTagCompound vmd$copyFilter(EntityPlayer player, Operation<NBTTagCompound> original) {
        MTEVoidMinerBase<?> miner = vmd$ordinaryHost();
        if (miner instanceof MTEVoidMinerEXBase) return original.call(player);
        if (vmd$retryAt >= 0 && mMaxProgresstime > 0) return null;
        return OrdinaryMinerFilter.copy(vmd$activeName(miner), miner.selected, miner.blacklist);
    }

    /** 解码和重排全部成功后才提交，兼容旧 GT 的目标维度标识。 */
    @WrapMethod(method = "pasteCopiedData", require = 1)
    private boolean vmd$pasteFilter(EntityPlayer player, NBTTagCompound data, Operation<Boolean> original) {
        MTEVoidMinerBase<?> miner = vmd$ordinaryHost();
        if (miner instanceof MTEVoidMinerEXBase) return original.call(player, data);
        if (vmd$retryAt >= 0 && mMaxProgresstime > 0) return false;
        String name = vmd$activeName(miner);
        if (name == null) return false;
        ModDimensionDef def = DimensionDef.getDefByName(name);
        ItemStackHandler next;
        try {
            next = OrdinaryMinerFilter
                .read(data, name, def == null ? null : def.getDimIdentifier(), miner.dropMap.getOres());
        } catch (RuntimeException e) {
            VMD$FILTER_LOG.warn("Invalid void miner filter data for {}", name, e);
            return false;
        }
        if (next == null) return false;
        miner.selected = next;
        miner.blacklist = data.getBoolean("blacklist");
        miner.markDirty();
        return true;
    }
}
