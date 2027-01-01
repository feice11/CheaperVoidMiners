package com.jdz.vmd.common.tileentities;

import java.util.HashMap;
import java.util.Map;

import com.github.bsideup.jabel.Desugar;

import bwcrossmod.galacticgreg.VoidMinerUtility;
import bwcrossmod.galacticgreg.VoidMinerUtility.DropMap;
import gregtech.api.util.GTUtility.ItemId;

/**
 * EX 专用的矿表，由 GT 的维度矿表、额外矿表和贫矿合并而成。
 * GT 的矿表由所有虚空矿机共用，这里只读取，贫矿只加进 EX 的副本。
 */
public final class ExMinerTables {

    /** 每个维度只合并一次，仅服务端主线程访问。 */
    private static final Map<String, Entry> TABLES = new HashMap<>();

    private ExMinerTables() {}

    /** 记住合并时用的 GT 矿表，以便发现它被替换。 */
    @Desugar
    private record Entry(DropMap base, DropMap extra, DropMap merged) {

        private boolean isCurrent(String name) {
            return base == VoidMinerUtility.dropMapsByDimName.get(name)
                && extra == VoidMinerUtility.extraDropsByDimName.get(name);
        }
    }

    /** 取得该维度的矿表。没有矿石时返回 null。 */
    public static DropMap resolve(String name) {
        final Entry known = TABLES.get(name);
        if (known != null && known.isCurrent(name)) return known.merged();
        final DropMap base = VoidMinerUtility.dropMapsByDimName.get(name);
        final DropMap extra = VoidMinerUtility.extraDropsByDimName.get(name);
        if (base == null && extra == null) return null;
        final DropMap merged = new DropMap();
        if (base == null) {
            copy(extra, merged);
        } else {
            // 这会把额外矿表并进 GT 的共用矿表并固定行序，和普通虚空矿机第一 tick 做的一样。
            // 重复调用没有影响，所以谁先建表都行。
            base.isDistributionCached(extra);
            copy(base, merged);
        }
        VoidOreTableHelper.forEachPoorOre(name, merged::addDrop);
        merged.isDistributionCached(null);
        if (merged.getOres() == null || merged.getOres().length == 0 || merged.getTotalWeight() <= 0) return null;
        TABLES.put(name, new Entry(base, extra, merged));
        return merged;
    }

    private static void copy(DropMap from, DropMap to) {
        for (Map.Entry<ItemId, Float> ore : from.getInternalMap()
            .entrySet()) {
            to.addDrop(
                ore.getKey()
                    .getItemStack(),
                ore.getValue());
        }
    }

    /** 矿表是否仍与 GT 的注册表一致。 */
    public static boolean registered(String name, DropMap table) {
        final Entry known = TABLES.get(name);
        return known != null && known.merged() == table && known.isCurrent(name);
    }

    /** 普通矿机面板的行序，数据棒按它写槽位。没有矿表时返回 null。 */
    static ItemId[] sharedOres(String name) {
        final DropMap base = VoidMinerUtility.dropMapsByDimName.get(name);
        if (base != null) return base.getOres();
        // 只有额外矿表时，普通矿机也是这样建行的。
        final DropMap extraOnly = new DropMap();
        extraOnly.isDistributionCached(VoidMinerUtility.extraDropsByDimName.get(name));
        return extraOnly.getOres();
    }
}
