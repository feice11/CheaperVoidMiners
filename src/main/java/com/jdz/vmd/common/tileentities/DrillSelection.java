package com.jdz.vmd.common.tileentities;

import static gregtech.api.objects.XSTR.XSTR_INSTANCE;
import static gregtech.api.util.GTOreDictUnificator.get;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.item.ItemStack;

import org.jetbrains.annotations.Nullable;

import com.google.common.collect.ImmutableList;

import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;

/**
 * 共享的钻头选择结果与消耗逻辑。周期成功启动时，在配方处理窗口内尝试消耗。
 * 普通总线直接扣减槽位库存；ME 总线扣减提取引用，由 {@code endRecipeProcessing} 在关窗时向 AE 网络结算差额。
 */
public final class DrillSelection {

    /** 全阶段共享的钻头材质阶梯（列表序 = 钻头阶级 0..4）：钻头项 = 2^(阶级+1)；输入总线取阶级最高者。 */
    public static final ImmutableList<Materials> DRILL_MATERIALS = ImmutableList
        .of(Materials.Iron, Materials.Steel, Materials.Titanium, Materials.Naquadah, Materials.Infinity);

    /** 材质→钻头项惰性缓存（null 占位 = GT 未提供该材质钻头）：预取后选择循环内只做 isItemEqual。 */
    private static final Map<Materials, ItemStack> DRILL_ITEMS = new HashMap<>();

    /** 选中钻头的活跃库存引用（普通总线槽位库存或 ME 总线提取快照），消耗时直接改写。 */
    public final ItemStack stack;
    /** 钻头材质名（仅用于 GUI 显示，不影响选择逻辑）。 */
    public final String materialName;
    /** 钻头阶级（{@link #DRILL_MATERIALS} 列表序 0..4），驱动钻头项 2^(阶级+1)。 */
    public final int rung;

    public DrillSelection(ItemStack stack, String materialName, int rung) {
        this.stack = stack;
        this.materialName = materialName;
        this.rung = rung;
    }

    /** 钻头项：2^(阶级+1)（铁=2、钢=4、钛=8、硅岩=16、无尽=32），无钻头为 1。 */
    public static long bonus(int drillRung) {
        return DrillProduction.drillBonus(drillRung);
    }

    /**
     * @return 材质对应的钻头项，GT 未提供时为 null；结果缓存——首次调用在运行期总线过滤或配方检查，矿典注册
     *         早已全部完成，不存在注册前预取错值。
     */
    @Nullable
    private static ItemStack drillItem(Materials material) {
        ItemStack cached = DRILL_ITEMS.get(material);
        if (cached == null && !DRILL_ITEMS.containsKey(material)) {
            cached = get(OrePrefixes.toolHeadDrill, material, 1);
            DRILL_ITEMS.put(material, cached);
        }
        return cached;
    }

    /** 普通总线自动补货和周期选钻必须认可同一组物品及元数据。 */
    public static boolean isDrill(ItemStack input) {
        return rungOf(input) >= 0;
    }

    private static int rungOf(ItemStack input) {
        for (int rung = DRILL_MATERIALS.size() - 1; rung >= 0; rung--) {
            final ItemStack drill = drillItem(DRILL_MATERIALS.get(rung));
            if (drill != null && input.isItemEqual(drill)) return rung;
        }
        return -1;
    }

    /** 选最高阶钻头，同阶取首个；跳过 GT 未提供的钻头材质，无匹配则返回 null。 */
    @Nullable
    public static DrillSelection findDrill(List<ItemStack> inputs) {
        DrillSelection best = null;
        for (ItemStack input : inputs) {
            if (input == null || input.stackSize <= 0) continue;
            final int rung = rungOf(input);
            if (rung >= 0 && (best == null || rung > best.rung)) {
                best = new DrillSelection(input, DRILL_MATERIALS.get(rung).mName, rung);
            }
        }
        return best;
    }

    /**
     * 周期启动成功时调用：以 {@code chance} 概率消耗 1 个选中的钻头（roll 一次 XSTR），
     * 消耗方式为直接改写 {@link #stack} 的活跃引用并刷新机器槽位（见类注释的 ME 总线兼容语义）。
     */
    public void consumeIfRolled(double chance, MTEMultiBlockBase host) {
        if (XSTR_INSTANCE.nextFloat() >= chance) return;
        if (stack.stackSize <= 1) {
            stack.stackSize = 0;
        } else {
            stack.stackSize--;
        }
        host.updateSlots();
    }
}
