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

/** 钻机产出的一种流体。数量用 long 单独记录，不受 FluidStack 的 int 上限限制。 */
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

    /** 完工时确定是否保留装不下的部分，之后切换销毁模式不影响这一批。 */
    void finish(boolean protect) {
        delivery.finish(protect);
    }

    /** 开工只要求能装下 1 mB，整批可能比输出仓还大。 */
    static boolean hasSpace(FluidStack fluid, List<IOutputHatch> hatches) {
        return deliver(new FluidStack(fluid, 1), hatches, DrillMEDelivery.PROBE) == 1;
    }

    static boolean hasSpace(Fluid fluid, List<IOutputHatch> hatches) {
        return hasSpace(new FluidStack(fluid, 1), hatches);
    }

    Fluid fluidType() {
        return fluid.getFluid();
    }

    boolean drain(List<IOutputHatch> hatches) {
        // 与 GT 相同，锁定了流体的仓优先。
        final List<IOutputHatch> ordered = hatches.size() > 1 ? new ArrayList<>(hatches) : hatches;
        if (ordered.size() > 1) ordered.sort(Comparator.comparing(IOutputHatch::getHatchType));
        final DrillMEDelivery mode = delivery.isProtected() ? DrillMEDelivery.PROTECTED : DrillMEDelivery.UNPROTECTED;
        return delivery.drain(amount -> deliver(new FluidStack(fluid, amount), ordered, mode));
    }

    /** 无人机中心统计用的流体键。 */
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
            // 销毁仓不算可用空间。允许销毁的部分由 DrillDelivery 处理。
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
        // 第二个参数必须为 true，否则 GT 会把装不下的量也算作已接收，后面的仓就分不到了。
        final var transfer = new FluidEjectionHelper(Collections.singletonList(hatch), true, recipeCheck);
        // 开启 Check + Cache 时，GT 会先写出旧缓存。网络离线时写不完，
        // 而 GT 算剩余空间时没有扣掉它，这里不能再用这份空间。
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
