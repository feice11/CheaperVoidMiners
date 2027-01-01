package com.jdz.vmd.mixin;

import java.util.Locale;

/**
 * 修正无人机中心的数字显示。
 * GT 的单位只到 P，约 10¹⁸ 起会越界，使整个生产面板无法打开。这里补上单位 E，其他数字仍由 GT 显示。
 */
public final class DroneValueFormat {

    /** 对应单位 P。 */
    private static final int GT_MAX_EXP = 5;
    /** 对应单位 E，long 不会更大。 */
    private static final int EXA_EXP = 6;
    private static final double EXA = Math.pow(1000, EXA_EXP);

    private DroneValueFormat() {}

    /** 算法与 GT 相同，只有会越界的数字才由本模组处理。 */
    public static boolean exceedsGtUnits(long value) {
        return value >= 1000 && (int) (Math.log(value) / Math.log(1000)) > GT_MAX_EXP;
    }

    /** 与 GT 的格式相同，整数不带小数，否则保留一位。 */
    public static String formatExa(long value) {
        double formattedValue = value / EXA;
        if (formattedValue == Math.floor(formattedValue)) {
            return String.format(Locale.ROOT, "%.0fE", formattedValue);
        }
        return String.format(Locale.ROOT, "%.1fE", formattedValue);
    }
}
