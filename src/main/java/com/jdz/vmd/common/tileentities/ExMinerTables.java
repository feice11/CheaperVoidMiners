package com.jdz.vmd.common.tileentities;

import java.util.Map;

import bwcrossmod.galacticgreg.VoidMinerUtility;
import bwcrossmod.galacticgreg.VoidMinerUtility.DropMap;

/** 开工和读档使用同一套 EX 注册表解析规则，额外矿表独立存在时不污染 GT 注册表。 */
public final class ExMinerTables {

    private ExMinerTables() {}

    /** 获取可供 GT nextOre 抽取的已合并分布，缺表或空表不能充当有效目标。 */
    public static DropMap resolve(String name) {
        DropMap base = VoidMinerUtility.dropMapsByDimName.get(name);
        DropMap extra = VoidMinerUtility.extraDropsByDimName.get(name);
        if (base == null) {
            if (extra == null) return null;
            base = new DropMap();
        }
        base.isDistributionCached(extra);
        return base.getOres() != null && base.getOres().length > 0 && base.getTotalWeight() > 0 ? base : null;
    }

    /** 开工前核验原表仍在注册表中；仅额外矿表的维度使用本地合并分布。 */
    public static boolean registered(String name, DropMap base, DropMap extra) {
        if (name == null || base == null) return false;
        DropMap registeredBase = VoidMinerUtility.dropMapsByDimName.get(name);
        if (registeredBase != null) return registeredBase == base;
        return extra != null && VoidMinerUtility.extraDropsByDimName.get(name) == extra;
    }

    /** 外置 vmtweak 可能实际回退到本地维度，以 GT 最终选中的表而不是槽位推断注册名。 */
    static <T> String registeredName(Map<String, T> bases, Map<String, T> extras, T base, T extra) {
        if (base != null) {
            for (Map.Entry<String, T> entry : bases.entrySet()) {
                if (entry.getValue() == base) return entry.getKey();
            }
        }
        if (extra != null) {
            for (Map.Entry<String, T> entry : extras.entrySet()) {
                if (entry.getValue() == extra) return entry.getKey();
            }
        }
        return null;
    }
}
