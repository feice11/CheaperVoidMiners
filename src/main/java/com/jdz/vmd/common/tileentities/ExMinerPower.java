package com.jdz.vmd.common.tileentities;

import gregtech.api.enums.GTValues;
import gregtech.api.enums.VoltageIndex;

/** EX 矿机与虚空流体钻机共用的 2A 折档、基础功率和维护耗电规则。 */
final class ExMinerPower {

    private ExMinerPower() {}

    /** 满维护效率，结构校验按此判档。 */
    static final int FULL_EFFICIENCY = 10_000;

    /** 同电压组最多提升两档，只选择计入维护损耗后仍能持续供应 2A 的档位。 */
    static int sustainableTier(long voltage, long workingAmps, int efficiency) {
        if (voltage <= 0 || workingAmps <= 0) return -1;
        // 与 GT 的向上取档一致；仅依赖标称电压表，避免加载 GTUtility 的整个运行时依赖链。
        int nominal = 0;
        while (nominal < VoltageIndex.MAX && voltage > GTValues.V[nominal]) nominal++;
        final int limit = Math.min(VoltageIndex.MAX, nominal + 2);
        for (int tier = limit; tier >= 0; tier--) {
            // amps * voltage >= required，改用除法以支持超大电压和安培。
            if (workingAmps > (requiredEuPerTick(tier, efficiency) - 1) / voltage) return tier;
        }
        return -1;
    }

    /** 判档门槛为标称电压的 2A，并计入维护损耗。 */
    static long requiredEuPerTick(int tier, int efficiency) {
        return actualEuPerTick(2L * GTValues.V[tier], efficiency);
    }

    /**
     * 实际功耗取 GT 实用电压（VP，标称的 30/32）的 2A，MaxV 的结果超过 int。
     * 普通能源仓最多只收 2A，按标称电压扣满时，任何线损都会耗尽存电并断电停机。
     */
    static long baseEuPerTick(int tier) {
        return 2L * GTValues.VP[tier];
    }

    /** GT 按维护效率的整数公式扣电，效率最低按 10% 计算。 */
    static long actualEuPerTick(long baseEuPerTick, int efficiency) {
        return baseEuPerTick * FULL_EFFICIENCY / Math.max(1000, efficiency);
    }
}
