package com.jdz.vmd.common.tileentities;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import appeng.items.storage.ItemVoidStorageCell;
import gregtech.api.enums.OutputHatchType;
import gregtech.api.interfaces.IOutputHatch;
import gregtech.api.util.FluidEjectionHelper;
import gregtech.api.util.GTUtility;
import gregtech.common.tileentities.machines.multi.drone.production.RecordUtil;
import gregtech.common.tileentities.machines.outputme.MTEHatchOutputME;

/** 钻机单种产物：保留流体标识和 NBT，实际数量独立于 FluidStack 的 int 上限。 */
final class DrillFluidOutput {

    private static final Logger LOG = LogManager.getLogger("CheaperVoidMiners");

    private final FluidStack fluid;
    private final DrillDelivery delivery;

    DrillFluidOutput(FluidStack fluid, long amount) {
        this(fluid, new DrillDelivery(amount));
    }

    private DrillFluidOutput(FluidStack fluid, DrillDelivery delivery) {
        this.fluid = new FluidStack(fluid, 1);
        this.delivery = delivery;
    }

    /** 完工时锁定保护，不随之后的模式切换改变。 */
    void finish(boolean protect) {
        delivery.finish(protect);
    }

    /** 整周期可能超过单仓上限；只要求真实仓能接收 1 mB。 */
    static boolean hasSpace(FluidStack fluid, List<IOutputHatch> hatches) {
        return deliver(new FluidStack(fluid, 1), hatches, DrillMEDelivery.PROBE) == 1;
    }

    /** 开工检查只关心流体种类：自管 long 周期无法先构造整周期栈，与气体钻机同样以 1 mB 探测。 */
    static boolean hasSpace(Fluid fluid, List<IOutputHatch> hatches) {
        return hasSpace(new FluidStack(fluid, 1), hatches);
    }

    /** 在制流体的种类，供显示与统计回退；有效 FluidStack 的流体均已注册，不为 null。 */
    Fluid fluidType() {
        return fluid.getFluid();
    }

    boolean drain(List<IOutputHatch> hatches) {
        // 对齐 GT 的锁定仓优先顺序；排序一次供本 tick 的所有分片复用。
        final List<IOutputHatch> ordered = hatches.size() > 1 ? new ArrayList<>(hatches) : hatches;
        if (ordered.size() > 1) ordered.sort(Comparator.comparing(IOutputHatch::getHatchType));
        final DrillMEDelivery mode = delivery.isProtected() ? DrillMEDelivery.PROTECTED : DrillMEDelivery.UNPROTECTED;
        return delivery.drain(amount -> deliver(new FluidStack(fluid, amount), ordered, mode));
    }

    /** 无人机按 GT 原生流体键聚合；库存流体引用不向外暴露。 */
    long productionKey() {
        return RecordUtil.packFluid(fluid);
    }

    long remaining() {
        return delivery.remaining();
    }

    NBTTagCompound save() {
        final NBTTagCompound tag = fluid.writeToNBT(new NBTTagCompound());
        delivery.save(tag);
        return tag;
    }

    static DrillFluidOutput load(NBTTagCompound tag) {
        final FluidStack fluid = GTUtility.loadFluid(tag);
        if (fluid == null || tag.getLong("Remaining") <= 0) {
            LOG.error("Invalid saved drill output: {}", tag);
            return null;
        }
        return new DrillFluidOutput(fluid, DrillDelivery.load(tag));
    }

    private static int deliver(FluidStack stack, List<IOutputHatch> hatches, DrillMEDelivery mode) {
        final int initial = stack.amount;
        for (IOutputHatch hatch : hatches) {
            // 销毁仓不计入真实容量；由交付账目统一处理允许销毁的溢出量。
            if (hatch.getHatchType() == OutputHatchType.Void) continue;
            if (hatch instanceof MTEHatchOutputME meHatch) {
                final var provider = meHatch.getProvider();
                final ItemStack cell = meHatch.getCellStack();
                if (cell != null && cell.getItem() instanceof ItemVoidStorageCell) continue;
                if (mode != DrillMEDelivery.UNPROTECTED && provider.canVoidOverflow()) continue;
                stack.amount -= mode.deliver(
                    stack.amount,
                    provider.getPhysicalSpace(),
                    meHatch.getCheckMode(),
                    cell != null,
                    (offered, recipeCheck, commit) -> eject(hatch, stack, offered, recipeCheck, commit));
            } else {
                boolean probe = mode == DrillMEDelivery.PROBE;
                stack.amount -= eject(hatch, stack, stack.amount, probe, !probe);
            }
            if (stack.amount == 0) break;
        }
        return initial - stack.amount;
    }

    private static int eject(IOutputHatch hatch, FluidStack stack, int offered, boolean recipeCheck, boolean commit) {
        // 第二个参数必须为 true，否则 GT 会把被拒量也算作已接收，后续仓将拿不到余量。
        final var transfer = new FluidEjectionHelper(Collections.singletonList(hatch), true, recipeCheck);
        // Check+Cache 初始化配方事务时会先冲刷旧缓存。离线等原因导致冲刷不完时，
        // GT 的元件副本尚未包含这些预占量，不能再次分配同一份空间。
        if (recipeCheck && hatch instanceof MTEHatchOutputME meHatch
            && meHatch.shouldCheckCell()
            && meHatch.getProvider()
                .getCachedAmount() > 0)
            return 0;
        final int accepted = transfer.ejectStack(new FluidStack(stack, offered));
        if (commit && accepted > 0) transfer.commit();
        return accepted;
    }
}
