package com.jdz.vmd.mixin.mixins;

import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import bwcrossmod.galacticgreg.MTEVoidMinerBase;

/** 让 EX 访问 GT 虚空矿机的私有字段和方法，不改变任何矿机的行为。 */
@Mixin(value = MTEVoidMinerBase.class, remap = false)
public interface VoidMinerOutputAccessor {

    @Accessor("totalWeight")
    float getVmdTotalWeight();

    @Accessor("totalWeight")
    void setVmdTotalWeight(float totalWeight);

    @Accessor("canVoidMine")
    boolean isVmdMiningAllowed();

    @Accessor("canVoidMine")
    void setVmdMiningAllowed(boolean allowed);

    /** 每轮产量，已含机型和气体倍率。 */
    @Accessor("multiplier")
    int getVmdOutputMultiplier();

    /** 选气体并扣气，GTNL 对扣气的修改仍然有效。 */
    @Invoker("handleFluidConsumption")
    void invokeVmdHandleFluidConsumption();

    /** 抽一次矿。 */
    @Invoker("nextOre")
    ItemStack invokeVmdNextOre();
}
