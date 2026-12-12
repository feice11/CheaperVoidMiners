package com.jdz.vmd.common.tileentities;

import java.util.List;
import java.util.function.Predicate;

import net.minecraft.item.ItemStack;

import org.jetbrains.annotations.Nullable;

import gregtech.api.enums.ItemList;

/** 多方块机器共用的普通集成电路配置读取。 */
public final class IntegratedCircuitInputs {

    private IntegratedCircuitInputs() {}

    /** 集成电路匹配口径单点定义：GT 的通配元数据、忽略 NBT 规则（数量为 0 的幽灵电路仍可匹配）。 */
    public static boolean isIntegratedCircuit(@Nullable ItemStack stack) {
        return stack != null && ItemList.Circuit_Integrated.isStackEqual(stack, true, true);
    }

    /**
     * GT 返回独立列表，控制器引用可能插在普通总线与 ME 之间。只剔除同一引用，不按物品相等性过滤，
     * 也不重扫 ME 或复制堆栈，以保留幽灵电路及可由 endRecipeProcessing 结算的钻头引用。
     */
    static List<ItemStack> busInputs(List<ItemStack> stored, @Nullable ItemStack controller) {
        if (controller != null) stored.removeIf(stack -> stack == controller);
        return stored;
    }

    /** 按非 null 输入列表的顺序，返回首个普通集成电路的配置；没有匹配项时为 0。 */
    static int readFirstConfig(List<ItemStack> inputs) {
        return readFirstConfig(inputs, IntegratedCircuitInputs::isIntegratedCircuit);
    }

    /** 将 GT 注册表匹配与总线顺序、配置 0 和幽灵堆栈的选择规则分开。 */
    static int readFirstConfig(List<ItemStack> inputs, Predicate<ItemStack> circuit) {
        for (ItemStack stack : inputs) {
            if (circuit.test(stack)) {
                return stack.getItemDamage();
            }
        }
        return 0;
    }
}
