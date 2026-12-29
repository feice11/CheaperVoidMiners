package com.jdz.vmd.common.tileentities;

import java.util.Objects;
import java.util.function.Function;

import net.minecraft.nbt.NBTTagCompound;

import gregtech.api.enums.VoltageIndex;

/** EX 开工快照：完工和续跑不再读取可切换的批量开关或 GT 未持久化的气体状态。 */
final class ExMinerCycle {

    private static final String TIER = "vmd$exCycleEnergyTier";
    private static final String ROLLS = "vmd$exCycleRolls";
    private static final String MULTIPLIER = "vmd$exCycleMultiplier";
    private static final String DIMENSION = "vmd$exCycleDimension";
    private static final String COUNT_ON_FINISH = "vmd$exCycleCountOnFinish";
    static final int BATCH_ROLLS = 16;
    static final ExMinerCycle IDLE = new ExMinerCycle(-1, 0, 0, null, false);

    /** 2A 计费档；旧档缺失时由首次成功的结构校验补齐。 */
    final int tier;
    /** 本周期的轮数，普通模式 1 轮，批量模式 16 轮。EX 各档每轮分别抽取 8、16、32 次。 */
    final int rolls;
    /** GT 实际扣气后的每轮原始总量，已包含机器 TIER_MULTIPLIER。ExMinerYield 计入 EX 倍率后再拆分到每次抽取。 */
    final int multiplier;
    /** 实际抽矿表的注册名；仅空闲和未迁移的旧档没有记录。 */
    final String dimension;
    /** 新版周期和未预记的 GTNL 旧批次在完工时补记，迁移后随周期持久化。 */
    private final boolean countOnFinish;

    private ExMinerCycle(int tier, int rolls, int multiplier, String dimension, boolean countOnFinish) {
        this.tier = tier;
        this.rolls = rolls;
        this.multiplier = multiplier;
        this.dimension = dimension;
        this.countOnFinish = countOnFinish;
    }

    /** 只在开工成功后捕获实际批量与耗气结果。 */
    static ExMinerCycle start(int tier, boolean batch, int multiplier, String dimension) {
        return new ExMinerCycle(tier, batch ? BATCH_ROLLS : 1, multiplier, Objects.requireNonNull(dimension), true);
    }

    /** GT 在 outputAfterRecipe 返回后统一计一次。 */
    int additionalRecipes() {
        return countOnFinish ? rolls - 1 : 0;
    }

    /** 旧档不得用当前气仓补扣或追认加成；GT/GTNL 的批量周期分别为 160/128 tick。 */
    static ExMinerCycle load(NBTTagCompound tag, int duration, int minTier, int machineMultiplier) {
        if (duration <= 0) return IDLE;
        int tier = tag.getInteger(TIER);
        if (tier < minTier || tier > VoltageIndex.MAX) tier = -1;
        int rolls = tag.getInteger(ROLLS);
        if (rolls != 1 && rolls != BATCH_ROLLS) rolls = duration == 160 || duration == 128 ? BATCH_ROLLS : 1;
        int multiplier = tag.getInteger(MULTIPLIER);
        if (multiplier <= 0) multiplier = machineMultiplier;
        boolean hasRolls = tag.hasKey(ROLLS);
        String dimension = tag.getString(DIMENSION);
        // GTNL 覆写失败时会回退到本地。实际表是注册名，不能当作维度缩写再次解析。
        if (dimension.isEmpty() && !hasRolls && explicitMarker(tag).isEmpty()) {
            dimension = tag.getString("vmTweak$activeDropMapDimension");
        }
        // 早期 GTNL 取消了 GT 设置 batchMultiplier 的逻辑；写入过轮数的中间版则已预记。
        boolean countOnFinish = tag.getBoolean(COUNT_ON_FINISH) || (!hasRolls && duration == 128);
        return new ExMinerCycle(tier, rolls, multiplier, dimension.isEmpty() ? null : dimension, countOnFinish);
    }

    /** 内置和独立版的显式 None 都表示所在维度，优先于 GTNL 的状态。 */
    private static String explicitMarker(NBTTagCompound tag) {
        String marker = tag.getString("vmd$lastDimOverride");
        return marker.isEmpty() ? tag.getString("vmtweak$lastDimOverride") : marker;
    }

    /** 仅在没有锁定矿表时解析旧覆写；中间版已记录轮数，GTNL 留存的请求和实际表均可能过期。 */
    static String legacyMarker(NBTTagCompound tag) {
        String marker = explicitMarker(tag);
        return marker.isEmpty() && !tag.hasKey(ROLLS) ? tag.getString("mLastDimensionOverride") : marker;
    }

    /** 仅补缺失的计费档，不改已锁定的周期数据。 */
    ExMinerCycle resolveTier(int energyTier) {
        return tier < 0 && rolls > 0 ? new ExMinerCycle(energyTier, rolls, multiplier, dimension, countOnFinish) : this;
    }

    /** 旧档仅允许首次补全矿表；重建结构或刷新槽位不能覆盖已付费的目标。 */
    ExMinerCycle resolveDimension(String name) {
        return dimension == null && rolls > 0 && name != null
            ? new ExMinerCycle(tier, rolls, multiplier, name, countOnFinish)
            : this;
    }

    /** 读档和缺表重试只查本批的注册名，不得用当前预览或其他可用表替代。 */
    <T> T restoreTable(Function<String, T> registry) {
        return dimension == null ? null : registry.apply(dimension);
    }

    /** 保存进行中的周期；空闲时清除复用标签中的上一批数据。 */
    void save(NBTTagCompound tag) {
        if (tier >= 0) tag.setInteger(TIER, tier);
        else tag.removeTag(TIER);
        if (dimension != null) tag.setString(DIMENSION, dimension);
        else tag.removeTag(DIMENSION);
        if (countOnFinish) tag.setBoolean(COUNT_ON_FINISH, true);
        else tag.removeTag(COUNT_ON_FINISH);
        if (rolls > 0) {
            tag.setInteger(ROLLS, rolls);
            tag.setInteger(MULTIPLIER, multiplier);
        } else {
            tag.removeTag(ROLLS);
            tag.removeTag(MULTIPLIER);
        }
    }
}
