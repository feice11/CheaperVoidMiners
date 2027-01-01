package com.jdz.vmd.common.tileentities;

import java.util.List;
import java.util.function.Predicate;

import net.minecraft.item.ItemStack;

import org.jetbrains.annotations.Nullable;

import gregtech.api.enums.ItemList;

/** 从输入总线读取编程电路。 */
public final class IntegratedCircuitInputs {

    private IntegratedCircuitInputs() {}

    /** 数量为 0 的幽灵电路也算。 */
    public static boolean isIntegratedCircuit(@Nullable ItemStack stack) {
        return stack != null && ItemList.Circuit_Integrated.isStackEqual(stack, true, true);
    }

    /**
     * 去掉控制器槽里的物品，只留输入总线的。
     * 按引用比较，不能按物品比较或复制，否则会误删幽灵电路，或使钻头无法消耗。
     */
    static List<ItemStack> busInputs(List<ItemStack> stored, @Nullable ItemStack controller) {
        if (controller != null) stored.removeIf(stack -> stack == controller);
        return stored;
    }

    /** 第一张编程电路的编号，没有时为 0。 */
    static int readFirstConfig(List<ItemStack> inputs) {
        return readFirstConfig(inputs, IntegratedCircuitInputs::isIntegratedCircuit);
    }

    /** 供测试替换编程电路的判断方式。 */
    static int readFirstConfig(List<ItemStack> inputs, Predicate<ItemStack> circuit) {
        for (ItemStack stack : inputs) {
            if (circuit.test(stack)) {
                return stack.getItemDamage();
            }
        }
        return 0;
    }
}
