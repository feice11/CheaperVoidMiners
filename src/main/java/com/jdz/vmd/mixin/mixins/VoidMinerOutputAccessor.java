package com.jdz.vmd.mixin.mixins;

import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import bwcrossmod.galacticgreg.MTEVoidMinerBase;

/** 供 EX 读写 GT 虚空矿机的私有运行状态并调用其耗气、抽矿方法。只暴露入口，不改变任何矿机的行为。 */
@Mixin(value = MTEVoidMinerBase.class, remap = false)
public interface VoidMinerOutputAccessor {

    /** GT 当前矿表的总权重，零权重时跳过交付。 */
    @Accessor("totalWeight")
    float getVmdTotalWeight();

    /** EX 换表后同步总权重。 */
    @Accessor("totalWeight")
    void setVmdTotalWeight(float totalWeight);

    /** 是否允许在生效的维度矿表抽矿。 */
    @Accessor("canVoidMine")
    boolean isVmdMiningAllowed();

    /** EX 换表后同步是否允许抽矿。 */
    @Accessor("canVoidMine")
    void setVmdMiningAllowed(boolean allowed);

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
