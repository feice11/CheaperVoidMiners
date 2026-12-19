package com.jdz.vmd.common.tileentities;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.Nullable;

import gregtech.api.interfaces.IOutputHatch;

/** 分开记录在制和待排产物：停机仅取消在制，改电路和切换模式不会取消已保护的余量。 */
final class PendingDrillOutputs {

    private final String inFlightKey;
    private final String pendingKey;
    private DrillFluidOutput inFlight;
    private final Deque<DrillFluidOutput> queue = new ArrayDeque<>();
    private long lastAttempt = Long.MIN_VALUE;

    PendingDrillOutputs(String inFlightKey, String pendingKey) {
        this.inFlightKey = inFlightKey;
        this.pendingKey = pendingKey;
    }

    /** 仅在所有开工检查通过后登记整周期产量。 */
    void start(FluidStack fluid, long amount) {
        inFlight = new DrillFluidOutput(fluid, amount);
    }

    void cancel() {
        inFlight = null;
    }

    boolean hasInFlight() {
        return inFlight != null;
    }

    /** 只读查看在制产物，供流体显示回退与终端同步使用；无在制时为 null。 */
    @Nullable
    DrillFluidOutput inFlight() {
        return inFlight;
    }

    /** 仅在制转待排的瞬间交出一次完整产量供统计，重试和读回待排队列不会再次触发。 */
    @Nullable
    DrillFluidOutput finish(boolean protect) {
        DrillFluidOutput completed = inFlight;
        if (completed == null) return null;
        complete(completed, protect);
        inFlight = null;
        return completed;
    }

    boolean isEmpty() {
        return queue.isEmpty();
    }

    /** 旧存档的多项输出按顺序交付，显示总量时不允许 long 回绕。 */
    long remaining() {
        long total = 0;
        for (DrillFluidOutput output : queue) {
            if (Long.MAX_VALUE - total < output.remaining()) return Long.MAX_VALUE;
            total += output.remaining();
        }
        return total;
    }

    void complete(FluidStack[] outputs, boolean protect) {
        for (FluidStack output : outputs) {
            if (output != null && output.amount > 0) complete(new DrillFluidOutput(output, output.amount), protect);
        }
    }

    private void complete(DrillFluidOutput output, boolean protect) {
        output.finish(protect);
        queue.addLast(output);
    }

    /** 每 tick 只给队首一次分片预算，防止完工钩子和机器重试各排一次。返回是否需要写盘。 */
    boolean drain(long tick, List<IOutputHatch> hatches) {
        if (queue.isEmpty() || lastAttempt == tick) return false;
        lastAttempt = tick;
        DrillFluidOutput output = queue.getFirst();
        boolean changed = output.drain(hatches);
        if (output.remaining() == 0) queue.removeFirst();
        return changed;
    }

    void save(NBTTagCompound tag) {
        if (inFlight != null) tag.setTag(inFlightKey, inFlight.save());
        else tag.removeTag(inFlightKey);
        NBTTagList pending = new NBTTagList();
        for (DrillFluidOutput output : queue) pending.appendTag(output.save());
        tag.setTag(pendingKey, pending);
    }

    void load(NBTTagCompound tag) {
        inFlight = tag.hasKey(inFlightKey, Constants.NBT.TAG_COMPOUND)
            ? DrillFluidOutput.load(tag.getCompoundTag(inFlightKey))
            : null;
        NBTTagList pending = tag.getTagList(pendingKey, Constants.NBT.TAG_COMPOUND);
        queue.clear();
        lastAttempt = Long.MIN_VALUE;
        for (int i = 0; i < pending.tagCount(); i++) {
            DrillFluidOutput output = DrillFluidOutput.load(pending.getCompoundTagAt(i));
            if (output != null) queue.addLast(output);
        }
    }
}
