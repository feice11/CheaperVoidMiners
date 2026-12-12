package com.jdz.vmd.mixin.mixins;

import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import bwcrossmod.galacticgreg.MTEVoidMinerBase;

/** 供 EX 交付读取 GT 虚空矿机的运行状态，沿用开工时的维度检查和气体消耗结果。 */
@Mixin(value = MTEVoidMinerBase.class, remap = false)
public interface VoidMinerOutputAccessor {

    /** GT 当前矿表的总权重，零权重时跳过交付。 */
    @Accessor("totalWeight")
    float getVmdTotalWeight();

    /** 是否允许在生效的维度矿表抽矿。 */
    @Accessor("canVoidMine")
    boolean isVmdMiningAllowed();

    /** GT 按实际消耗的气体和机器等级计算的单次产量。 */
    @Accessor("multiplier")
    int getVmdOutputMultiplier();

    /** 跳过第三方开工换表钩子，但沿用 GT 的气体选择与 GTNL 的实际扣气逻辑。 */
    @Invoker("handleFluidConsumption")
    void invokeVmdHandleFluidConsumption();

    /** 调用 GT 的实际抽矿方法，第三方对该方法的调整沿用在 EX 上。 */
    @Invoker("nextOre")
    ItemStack invokeVmdNextOre();
}
