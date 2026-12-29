package com.jdz.vmd.common.tileentities;

import static gtnhintergalactic.recipe.GasSiphonRecipes.calculateEUt;

import java.util.Map;

import com.github.bsideup.jabel.Desugar;

import gregtech.api.enums.GTValues;
import gregtech.api.enums.VoltageIndex;

/** 地表气体钻机的输入电压档、可持续供电功率与配方耗电规则。 */
@Desugar
public record GasSiphonPower(int voltageTier, long availableEuPerTick) {

    /** 满维护时的基础开工门槛，取 GT 原配方耗电与 4A ZPM（524288 EU/t）中的较大值。 */
    public static int baseEuPerTick(int depth, int planetTier) {
        return Math.max(calculateEUt(depth, planetTier), Math.toIntExact(4L * GTValues.V[VoltageIndex.ZPM]));
    }

    /**
     * 运行和 NEI 共用的满维护耗电，按 GT 实用电压（VP，标称的 30/32）折算。
     * 普通能源仓每个最多收 2A，按标称功率扣电时没有余量补线损，缓存耗尽后会断电停机。
     */
    public static long drawEuPerTick(long nominalEuPerTick) {
        return nominalEuPerTick * 30 / 32;
    }

    /** 用最高有效输入电压查 GT 档位，各组按实际电压和工作安培合计功率。 */
    static GasSiphonPower fromVoltageGroups(Map<Long, Long> ampsByVoltage) {
        long highestVoltage = 0;
        long availableEuPerTick = 0;
        for (Map.Entry<Long, Long> group : ampsByVoltage.entrySet()) {
            final long voltage = group.getKey();
            final long workingAmps = group.getValue();
            if (voltage <= 0 || workingAmps <= 0) continue;
            highestVoltage = Math.max(highestVoltage, voltage);
            if (workingAmps > (Long.MAX_VALUE - availableEuPerTick) / voltage) {
                availableEuPerTick = Long.MAX_VALUE;
            } else {
                availableEuPerTick += voltage * workingAmps;
            }
        }

        if (highestVoltage == 0) return new GasSiphonPower(-1, 0);
        int tier = 0;
        // 与 GT 取档一致，超过 MAX 标称电压的输入归入 Max+。
        while (tier <= VoltageIndex.MAX && highestVoltage > GTValues.V[tier]) tier++;
        return new GasSiphonPower(tier, availableEuPerTick);
    }

    /** 气体所需的行星档由最高输入电压档满足。 */
    boolean supportsPlanet(int planetTier) {
        return voltageTier >= planetTier;
    }

    /** 满维护时，无损超频需要四倍基础功率。按维护效率优先选择超频，其次基础模式，返回标称功率，供电不足返回 0。 */
    long selectBaseEuPerTick(int baseEuPerTick, int efficiency) {
        final long overclockedEuPerTick = 4L * baseEuPerTick;
        if (availableEuPerTick >= actualEuPerTick(overclockedEuPerTick, efficiency)) return overclockedEuPerTick;
        if (availableEuPerTick >= actualEuPerTick(baseEuPerTick, efficiency)) return baseEuPerTick;
        return 0;
    }

    /** 开工功率检查和运行扣电均按维护效率换算，效率下限为 10%。 */
    static long actualEuPerTick(long baseEuPerTick, int efficiency) {
        return baseEuPerTick * 10_000 / Math.max(1_000, efficiency);
    }
}
