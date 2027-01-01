package com.jdz.vmd.common.tileentities;

import static gtnhintergalactic.recipe.GasSiphonRecipes.calculateEUt;

import java.util.Map;

import com.github.bsideup.jabel.Desugar;

import gregtech.api.enums.GTValues;
import gregtech.api.enums.VoltageIndex;

/** 气体钻机的供电：最高电压档和总功率。 */
@Desugar
public record GasSiphonPower(int voltageTier, long availableEuPerTick) {

    /** 启动所需的功率，取 GT 原配方耗电和 4A ZPM 中较大的一个，不含维护损耗。 */
    public static int baseEuPerTick(int depth, int planetTier) {
        return Math.max(calculateEUt(depth, planetTier), Math.toIntExact(4L * GTValues.V[VoltageIndex.ZPM]));
    }

    /**
     * 实际耗电，为标称功率的 30/32，机器和 NEI 共用。
     * 普通能源仓最多收 2A，按标称功率扣就没有余量抵消线损，存电耗尽后会停机。
     */
    public static long drawEuPerTick(long nominalEuPerTick) {
        return nominalEuPerTick * 30 / 32;
    }

    /** 参数为各电压对应的总电流。 */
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
        // 与 GT 的取档方式相同，高于 MAX 的电压归入 MAX+。
        while (tier <= VoltageIndex.MAX && highestVoltage > GTValues.V[tier]) tier++;
        return new GasSiphonPower(tier, availableEuPerTick);
    }

    /** 最高电压须达到行星等级。 */
    boolean supportsPlanet(int planetTier) {
        return voltageTier >= planetTier;
    }

    /** 供电达到 4 倍时超频，达到 1 倍时正常运行，不够返回 0。比较时计入维护损耗，返回值是标称功率。 */
    long selectBaseEuPerTick(int baseEuPerTick, int efficiency) {
        final long overclockedEuPerTick = 4L * baseEuPerTick;
        if (availableEuPerTick >= actualEuPerTick(overclockedEuPerTick, efficiency)) return overclockedEuPerTick;
        if (availableEuPerTick >= actualEuPerTick(baseEuPerTick, efficiency)) return baseEuPerTick;
        return 0;
    }

    /** 有维护问题时耗电增加，与 GT 的公式相同，效率最低按 10% 算。 */
    static long actualEuPerTick(long baseEuPerTick, int efficiency) {
        return baseEuPerTick * 10_000 / Math.max(1_000, efficiency);
    }
}
