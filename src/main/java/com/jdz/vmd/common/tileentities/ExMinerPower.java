package com.jdz.vmd.common.tileentities;

import gregtech.api.enums.GTValues;
import gregtech.api.enums.VoltageIndex;

/** EX 矿机和虚空流体钻机的供电规则：消耗 2A，选供电撑得住的最高电压档。 */
final class ExMinerPower {

    private ExMinerPower() {}

    /** 一组相同电压的能源仓能持续供应 2A 的最高档，最多比自身高两档。一档都撑不住时返回 -1。 */
    static int sustainableTier(long voltage, long workingAmps) {
        if (voltage <= 0 || workingAmps <= 0) return -1;
        // 与 GT 的取档方式相同。不调用 GTUtility，避免测试时加载整个 GT。
        int nominal = 0;
        while (nominal < VoltageIndex.MAX && voltage > GTValues.V[nominal]) nominal++;
        final int limit = Math.min(VoltageIndex.MAX, nominal + 2);
        for (int tier = limit; tier >= 0; tier--) {
            // 即 workingAmps * voltage >= required，写成除法防止溢出。
            if (workingAmps > (requiredEuPerTick(tier) - 1) / voltage) return tier;
        }
        return -1;
    }

    /** 选档时按标称电压的 2A 判断。 */
    static long requiredEuPerTick(int tier) {
        return 2L * GTValues.V[tier];
    }

    /**
     * 实际按 VP（标称电压的 30/32）的 2A 扣电，MAX 档会超过 int。
     * 普通能源仓最多收 2A，按标称电压扣就没有余量抵消线损，存电耗尽后会停机。
     */
    static long baseEuPerTick(int tier) {
        return 2L * GTValues.VP[tier];
    }

    /** 有维护问题时耗电增加，与 GT 的公式相同，效率最低按 10% 算。 */
    static long actualEuPerTick(long baseEuPerTick, int efficiency) {
        return baseEuPerTick * 10_000 / Math.max(1000, efficiency);
    }
}
