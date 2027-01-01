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

/** 钻机的产物，分为正在生产和等待排出两部分。停机只取消前者，切换编程电路或销毁模式都不影响后者。 */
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

    /** 全部检查通过后调用。 */
    void start(FluidStack fluid, long amount) {
        inFlight = new DrillFluidOutput(fluid, amount);
    }

    void cancel() {
        inFlight = null;
    }

    boolean hasInFlight() {
        return inFlight != null;
    }

    /** 正在生产的产物，没有时为 null。 */
    @Nullable
    DrillFluidOutput inFlight() {
        return inFlight;
    }

    /** 完工时把产物转入等待排出的队列，并返回它供统计。每批只返回一次，不会重复统计。 */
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

    /** 超出 long 时取最大值。 */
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

    /** 排出队列里的第一项，每 tick 最多一次。返回是否需要存档。 */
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
