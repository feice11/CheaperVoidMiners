package com.jdz.vmd.mixin;

import java.util.function.Function;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

/** 普通矿机在途批次。只保存建表输入和实际结算参数，选矿及名单模式沿用 GT 自身的存档。 */
public final class OrdinaryMinerCycle {

    /** 独立复合标签，空闲时整体移除，避免旧快照复用。 */
    private static final String KEY = "vmd$ordinaryCycle";
    /** 显式无覆写与旧档完全缺少信息不同，前者必须临时置空控制器。 */
    private static final String LOCAL = "None";
    /** 已扣气后的实际单次倍率。 */
    public final int multiplier;
    /** GT 的实际抽取次数；GTNL 接管时并不一定跟随批量开关。 */
    public final int batchMultiplier;
    /** GTNL 完工时另读此开关，不能使用玩家为下一批选择的模式。 */
    public final boolean batchMode;
    /** 开工时实际使用的注册名，用于拒绝重建后意外回退到别的表。 */
    public final String dimension;
    /** 维度显示方块由缩写唯一确定，不存储可取出的物品。 */
    private final String marker;

    private OrdinaryMinerCycle(String marker, String dimension, int multiplier, int batchMultiplier,
        boolean batchMode) {
        this.marker = marker;
        this.dimension = dimension;
        this.multiplier = multiplier;
        this.batchMultiplier = batchMultiplier;
        this.batchMode = batchMode;
    }

    /** 仅在 GT 或 GTNL 开工成功后调用。 */
    public static OrdinaryMinerCycle start(String marker, String dimension, int multiplier, int batchMultiplier,
        boolean batchMode) {
        if (dimension == null || dimension.isEmpty()) return null;
        return new OrdinaryMinerCycle(
            marker == null ? LOCAL : marker,
            dimension,
            multiplier,
            batchMultiplier,
            batchMode);
    }

    /** 不把停止或已完工的批次带入下一次读档。 */
    public static void save(NBTTagCompound tag, OrdinaryMinerCycle cycle, int duration) {
        if (cycle == null || duration <= 0) {
            tag.removeTag(KEY);
            return;
        }
        NBTTagCompound snapshot = new NBTTagCompound();
        snapshot.setString("marker", cycle.marker);
        snapshot.setString("dimension", cycle.dimension);
        snapshot.setInteger("multiplier", cycle.multiplier);
        snapshot.setInteger("batchMultiplier", cycle.batchMultiplier);
        snapshot.setBoolean("batchMode", cycle.batchMode);
        tag.setTag(KEY, snapshot);
    }

    /** 旧档没有实际扣气记录，不补扣也不推测气体；按 GT/GTNL 周期识别批量。 */
    public static OrdinaryMinerCycle load(NBTTagCompound tag, int duration, int tierMultiplier) {
        if (duration <= 0) return null;
        if (tag.hasKey(KEY)) {
            NBTTagCompound saved = tag.getCompoundTag(KEY);
            int multiplier = saved.getInteger("multiplier");
            int rolls = saved.getInteger("batchMultiplier");
            // GT 会直接按此值分配输出数组；损坏记录只能按已知的 GT 周期恢复。
            if (rolls != 1 && rolls != 16) rolls = duration == 160 ? 16 : 1;
            return new OrdinaryMinerCycle(
                saved.getString("marker"),
                saved.getString("dimension"),
                multiplier > 0 ? multiplier : tierMultiplier,
                rolls,
                saved.getBoolean("batchMode"));
        }
        // GTNL 接管时内置的上次缩写可能仍为 None，优先使用 GTNL 自己保存的状态。
        String marker = tag.getString("mLastDimensionOverride");
        if (marker.isEmpty()) marker = tag.getString("vmd$lastDimOverride");
        if (marker.isEmpty()) marker = tag.getString("vmtweak$lastDimOverride");
        return new OrdinaryMinerCycle(
            marker,
            tag.getString("vmTweak$activeDropMapDimension"),
            tierMultiplier,
            duration == 160 ? 16 : 1,
            duration == 160 || duration == 128);
    }

    /** 临时方块只参与建表。即使建表抛错，也原样归还真实槽位引用。旧档无记录时保留现状。 */
    public void rebuild(ItemStack[] inventory, int index, Function<String, ItemStack> display, Runnable build) {
        if (marker.isEmpty()) {
            build.run();
            return;
        }
        ItemStack actual = inventory[index];
        try {
            inventory[index] = LOCAL.equals(marker) ? null : display.apply(marker);
            build.run();
        } finally {
            inventory[index] = actual;
        }
    }

    /** 补全旧档时，已保存的覆写标识优先于读档时的真实槽位。 */
    public OrdinaryMinerCycle resolve(String currentMarker, String resolved) {
        return start(marker.isEmpty() ? currentMarker : marker, resolved, multiplier, batchMultiplier, batchMode);
    }

    /** 无旧表记录时只接受首次有效解析，其余情况必须与开工目标一致。 */
    public boolean accepts(String resolved) {
        return resolved != null && (dimension.isEmpty() || dimension.equals(resolved));
    }
}
