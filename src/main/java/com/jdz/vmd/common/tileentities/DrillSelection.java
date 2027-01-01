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
 * 选中的钻头。
 * 必须在配方处理期间消耗：stack 是输入总线里的原物品，ME 总线在 {@code endRecipeProcessing} 时按它的变化结算。
 */
public final class DrillSelection {

    /** 钻头材质，按阶级从低到高。 */
    public static final ImmutableList<Materials> DRILL_MATERIALS = ImmutableList
        .of(Materials.Iron, Materials.Steel, Materials.Titanium, Materials.Naquadah, Materials.Infinity);

    /** GT 没有提供某种钻头时存 null。 */
    private static final Map<Materials, ItemStack> DRILL_ITEMS = new HashMap<>();

    /** 输入总线中的原物品，直接修改数量就会消耗。 */
    public final ItemStack stack;
    /** 材质名，仅用于界面显示。 */
    public final String materialName;
    /** 阶级，即在 {@link #DRILL_MATERIALS} 中的位置。 */
    public final int rung;

    public DrillSelection(ItemStack stack, String materialName, int rung) {
        this.stack = stack;
        this.materialName = materialName;
        this.rung = rung;
    }

    /** 产量倍率，没有钻头时传 -1。 */
    public static long bonus(int drillRung) {
        return DrillProduction.drillBonus(drillRung);
    }

    /** 缓存可以一直使用，因为首次调用时矿物词典已经注册完毕。 */
    @Nullable
    private static ItemStack drillItem(Materials material) {
        ItemStack cached = DRILL_ITEMS.get(material);
        if (cached == null && !DRILL_ITEMS.containsKey(material)) {
            cached = get(OrePrefixes.toolHeadDrill, material, 1);
            DRILL_ITEMS.put(material, cached);
        }
        return cached;
    }

    /** 输入总线的自动补货也用它判断。 */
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

    /** 取阶级最高的钻头，没有时返回 null。 */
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

    /** 按概率消耗 1 个钻头，每次启动成功后调用。 */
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
