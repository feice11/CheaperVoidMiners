package com.jdz.vmd.mixin;

import java.util.Locale;

/**
 * 无人机中心生产面板的数值缩写补充。
 *
 * <p>
 * GT5u 5.09.54.277 的 {@code DroneCentreGuiUtil.formatValueWithUnits} 用 {@code log(value) / log(1000)} 取指数，
 * 单位表 {@code "KMGTP"} 只到 10¹⁵，指数为 6（约 10¹⁸ 起，含饱和值 {@link Long#MAX_VALUE}）时取单位越界，
 * 整个生产面板加载失败。long 的最大指数就是 6，补一个 E 即可覆盖全部取值；其余输入原样交还 GT，
 * 输出逐字不变。
 * </p>
 */
public final class DroneValueFormat {

    /** GT 单位表能覆盖的最大指数。 */
    private static final int GT_MAX_EXP = 5;
    /** long 正数在 GT 算法下可能得到的唯一越界指数，对应单位 E。 */
    private static final int EXA_EXP = 6;
    private static final double EXA = Math.pow(1000, EXA_EXP);

    private DroneValueFormat() {}

    /** 与 GT 同一算法判断是否会越界；只有越界时才接管，避免改动其他数值的显示。 */
    public static boolean exceedsGtUnits(long value) {
        return value >= 1000 && (int) (Math.log(value) / Math.log(1000)) > GT_MAX_EXP;
    }

    /** 按 GT 的格式规则输出 E 档：整数不带小数，否则保留一位。 */
    public static String formatExa(long value) {
        double formattedValue = value / EXA;
        if (formattedValue == Math.floor(formattedValue)) {
            return String.format(Locale.ROOT, "%.0fE", formattedValue);
        }
        return String.format(Locale.ROOT, "%.1fE", formattedValue);
    }
}
