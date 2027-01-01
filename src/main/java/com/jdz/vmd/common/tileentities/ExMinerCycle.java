package com.jdz.vmd.common.tileentities;

import java.util.Objects;
import java.util.function.Function;

import net.minecraft.nbt.NBTTagCompound;

import gregtech.api.enums.VoltageIndex;

/** 一批生产开始时锁定的数据。之后换维度、切换批处理或读档都不影响这一批。 */
final class ExMinerCycle {

    private static final String TIER = "vmd$exCycleEnergyTier";
    private static final String ROLLS = "vmd$exCycleRolls";
    private static final String MULTIPLIER = "vmd$exCycleMultiplier";
    private static final String DIMENSION = "vmd$exCycleDimension";
    private static final String COUNT_ON_FINISH = "vmd$exCycleCountOnFinish";
    static final int BATCH_ROLLS = 16;
    static final ExMinerCycle IDLE = new ExMinerCycle(-1, 0, 0, null, false);

    /** 运行的电压档。旧存档没有记录时，等结构检查通过后补上。 */
    final int tier;
    /** 本批轮数，普通 1，批处理 16。 */
    final int rolls;
    /** 每轮产量，已含 GT 的机型和气体倍率，不含 EX 自己的倍率（见 {@link ExMinerYield}）。 */
    final int multiplier;
    /** 矿表注册名。空闲时，或旧存档没有记录时为 null。 */
    final String dimension;
    /** 完工时是否补记其余轮数。 */
    private final boolean countOnFinish;

    private ExMinerCycle(int tier, int rolls, int multiplier, String dimension, boolean countOnFinish) {
        this.tier = tier;
        this.rolls = rolls;
        this.multiplier = multiplier;
        this.dimension = dimension;
        this.countOnFinish = countOnFinish;
    }

    /** 开始成功、气体扣完之后调用。 */
    static ExMinerCycle start(int tier, boolean batch, int multiplier, String dimension) {
        return new ExMinerCycle(tier, batch ? BATCH_ROLLS : 1, multiplier, Objects.requireNonNull(dimension), true);
    }

    /** GT 完工时自己会记 1 次，这里补上其余轮数。 */
    int additionalRecipes() {
        return countOnFinish ? rolls - 1 : 0;
    }

    /**
     * 读取存档。旧存档缺少的数据按周期时长推断：GT 批处理为 160 tick，GTNL 为 128 tick。
     * 缺少气体倍率时按没有气体处理，不再扣气。
     */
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
        // GTNL 覆写失败时会退回所在维度。这里存的是矿表注册名，不是维度缩写。
        if (dimension.isEmpty() && !hasRolls && explicitMarker(tag).isEmpty()) {
            dimension = tag.getString("vmTweak$activeDropMapDimension");
        }
        // 早期 GTNL 的批处理没有记录轮数，需要补记。存过轮数的版本在开始时已经记过。
        boolean countOnFinish = tag.getBoolean(COUNT_ON_FINISH) || (!hasRolls && duration == 128);
        return new ExMinerCycle(tier, rolls, multiplier, dimension.isEmpty() ? null : dimension, countOnFinish);
    }

    /** “None” 表示玩家没有覆写，和“没有记录”不同，优先于 GTNL 的记录。 */
    private static String explicitMarker(NBTTagCompound tag) {
        String marker = tag.getString("vmd$lastDimOverride");
        return marker.isEmpty() ? tag.getString("vmtweak$lastDimOverride") : marker;
    }

    /** 旧存档里的维度缩写。存过轮数的版本不看 GTNL 的记录，它可能已经过期。 */
    static String legacyMarker(NBTTagCompound tag) {
        String marker = explicitMarker(tag);
        return marker.isEmpty() && !tag.hasKey(ROLLS) ? tag.getString("mLastDimensionOverride") : marker;
    }

    ExMinerCycle resolveTier(int energyTier) {
        return tier < 0 && rolls > 0 ? new ExMinerCycle(energyTier, rolls, multiplier, dimension, countOnFinish) : this;
    }

    /** 只在没有记录时补上，不改已经锁定的维度。 */
    ExMinerCycle resolveDimension(String name) {
        return dimension == null && rolls > 0 && name != null
            ? new ExMinerCycle(tier, rolls, multiplier, name, countOnFinish)
            : this;
    }

    /** 只找本批的矿表，找不到就返回 null，不换成别的表。 */
    <T> T restoreTable(Function<String, T> registry) {
        return dimension == null ? null : registry.apply(dimension);
    }

    /** 空闲时要清掉标签里上一批的数据。 */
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
