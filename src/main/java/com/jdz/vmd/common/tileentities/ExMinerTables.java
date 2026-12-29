package com.jdz.vmd.common.tileentities;

import java.util.HashMap;
import java.util.Map;

import com.github.bsideup.jabel.Desugar;

import bwcrossmod.galacticgreg.VoidMinerUtility;
import bwcrossmod.galacticgreg.VoidMinerUtility.DropMap;
import gregtech.api.util.GTUtility.ItemId;

/**
 * EX 专用矿表：GT 的维度矿表、额外矿表和贫矿合并成的独立副本。
 * GT 的注册表由所有虚空矿机共用，这里只读取，不添加或删除条目，其他矿机因此不会抽到贫矿。
 */
public final class ExMinerTables {

    /** 只在服务端主线程按需建立。GT 的矿表在启动时生成，之后不变，每个维度只需合并一次。 */
    private static final Map<String, Entry> TABLES = new HashMap<>();

    private ExMinerTables() {}

    /** 合并时所用的 GT 矿表，用于发现注册表被替换。 */
    @Desugar
    private record Entry(DropMap base, DropMap extra, DropMap merged) {

        private boolean isCurrent(String name) {
            return base == VoidMinerUtility.dropMapsByDimName.get(name)
                && extra == VoidMinerUtility.extraDropsByDimName.get(name);
        }
    }

    /** 获取可供 GT nextOre 抽取的合并分布。GT 没有该维度的矿表或合并后为空时，不能充当有效目标。 */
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
            // 任何 GT 虚空矿机首 tick 都会做同一步：并入额外矿表并固定行序。重复调用无效果。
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

    /** 开工前核验原表仍与注册表一致。 */
    public static boolean registered(String name, DropMap table) {
        final Entry known = TABLES.get(name);
        return known != null && known.merged() == table && known.isCurrent(name);
    }

    /** 普通矿机面板的行来自 GT 的共用矿表，数据棒按这个顺序写槽位。没有共用矿表时返回 null。 */
    static ItemId[] sharedOres(String name) {
        final DropMap base = VoidMinerUtility.dropMapsByDimName.get(name);
        return base == null ? null : base.getOres();
    }
}
