package com.jdz.vmd.common.tileentities;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.common.collect.BiMap;

import gregtech.GTMod;
import gregtech.api.objects.GTUODimension;
import gregtech.api.objects.GTUOFluid;
import gtneioreplugin.util.DimensionHelper;

/** 读取 GT 的地下流体表，虚空流体钻机、木质虚空流体泵和 NEI 共用。 */
public final class VoidFluidTableHelper {

    /** 主世界的键，对应 GTNEI 的 "Ow"。 */
    public static final String OVERWORLD_DIMENSION_KEY = "0";

    private static final Logger LOG = LogManager.getLogger("CheaperVoidMiners");

    private VoidFluidTableHelper() {}

    /** 键是维度编号，或维度类名的一部分。 */
    public static BiMap<String, GTUODimension> getDimensionList() {
        return GTMod.proxy.mUndergroundOil.getDimensionList();
    }

    /** 没有数据时为 null。 */
    @Nullable
    public static GTUODimension getOverworldDimension() {
        return getDimensionList().get(OVERWORLD_DIMENSION_KEY);
    }

    /** 没有对应维度时为 null。 */
    @Nullable
    public static GTUODimension findDimensionByAbbr(String abbr) {
        for (Map.Entry<String, GTUODimension> entry : getDimensionList().entrySet()) {
            if (abbr.equals(getAbbrForUoKey(entry.getKey()))) return entry.getValue();
        }
        return null;
    }

    /** 没有对应缩写时为 null。 */
    @Nullable
    public static String getAbbrOfDimension(GTUODimension dimension) {
        for (Map.Entry<String, GTUODimension> entry : getDimensionList().entrySet()) {
            if (entry.getValue() == dimension) return getAbbrForUoKey(entry.getKey());
        }
        return null;
    }

    /** 把地下流体表的键转换成 GTNEI 的维度缩写，规则与 {@code GT5UndergroundFluidHelper#init} 相同。 */
    @Nullable
    public static String getAbbrForUoKey(String rawDimension) {
        final Long dimensionId = tryParseDimensionId(rawDimension);
        if (dimensionId != null) {
            return dimensionId == 0L ? "Ow" : null;
        }
        switch (rawDimension) {
            case "aCentauriBb" -> {
                return "CB";
            }
            case "BarnardaC" -> {
                return "BC";
            }
            case "BarnardaE" -> {
                return "BE";
            }
            case "BarnardaF" -> {
                return "BF";
            }
            case "TCetiE" -> {
                return "TE";
            }
        }
        for (DimensionHelper.Dimension record : DimensionHelper.getAllDim()) {
            if (record.trimmedName()
                .equalsIgnoreCase(rawDimension)) return record.abbr();
        }
        return null;
    }

    /**
     * 读取维度编号，不是数字或超出 int 时返回 null。
     * 不用 {@code Integer.parseInt}：大部分键都不是数字，反复抛异常既慢又会刷日志。
     */
    @Nullable
    private static Long tryParseDimensionId(String rawDimension) {
        if (rawDimension == null || rawDimension.isEmpty()) return null;
        int index = 0;
        boolean negative = false;
        final char first = rawDimension.charAt(0);
        if (first == '+' || first == '-') {
            negative = first == '-';
            index = 1;
            if (index == rawDimension.length()) return null;
        }
        // int 最多 10 位。
        if (rawDimension.length() - index > 10) return null;
        long value = 0;
        for (; index < rawDimension.length(); index++) {
            // 不是数字时返回 -1。
            final int digit = Character.digit(rawDimension.charAt(index), 10);
            if (digit < 0) return null;
            value = value * 10 + digit;
        }
        if (negative) value = -value;
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) return null;
        return value;
    }

    /** 按出现概率从高到低，相同时按流体编号。机器和 NEI 必须用同一个顺序，否则编程电路的编号对不上。 */
    public static final Comparator<GTUOFluid> CANDIDATE_ORDER = Comparator
        .comparingInt((GTUOFluid fluid) -> fluid.Chance)
        .reversed()
        .thenComparingInt(
            fluid -> fluid.getFluid()
                .getID());

    /** 该维度能抽取的流体，编程电路 N 对应第 N 项。没有数据时为空列表。 */
    public static List<GTUOFluid> getFluidCandidates(@Nullable GTUODimension dimension) {
        final List<GTUOFluid> candidates = new ArrayList<>();
        if (dimension == null) return candidates;
        for (GTUOFluid fluid : dimension.getFluids()
            .values()) {
            if (fluid.getFluid() != null) candidates.add(fluid);
        }
        candidates.sort(CANDIDATE_ORDER);
        return candidates;
    }
}
