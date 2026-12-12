package com.jdz.vmd.common.tileentities;

import gregtech.api.enums.VoltageIndex;

/** EX 仅在交付端叠乘产量，单堆超过 int 时饱和。GT 已在单抽中计入机器档和气体。 */
final class ExMinerYield {

    private static final int BASE = 16;

    private ExMinerYield() {}

    /** EX I/II 每升一电压档 ×4，EX III ×6。 */
    static int voltageBoost(int minTier) {
        return minTier == VoltageIndex.IV ? 6 : 4;
    }

    /** 机器每升一级已有 GT ×2，故再乘 32，使总升级倍率恰为 64。 */
    static int amount(int raw, int minTier, int energyTier) {
        long value = (long) raw * BASE;
        for (int tier = VoltageIndex.LV; tier < minTier; tier += 2) {
            value = Math.min(Integer.MAX_VALUE, value * 32);
        }
        for (int tier = minTier; tier < energyTier; tier++) {
            value = Math.min(Integer.MAX_VALUE, value * voltageBoost(minTier));
        }
        return (int) Math.min(Integer.MAX_VALUE, value);
    }
}
