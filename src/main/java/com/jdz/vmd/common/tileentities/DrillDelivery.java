package com.jdz.vmd.common.tileentities;

import java.util.function.IntUnaryOperator;

import net.minecraft.nbt.NBTTagCompound;

/** 一批流体的输出账目，只按输出仓实际收下的量扣减。 */
final class DrillDelivery {

    /** 每 tick 最多输出 64 份。没轮到的部分留到下一 tick，不算装不下。 */
    static final int SLICES_PER_TICK = 64;

    private long remaining;
    private boolean protectedOutput;

    DrillDelivery(long amount) {
        if (amount <= 0) throw new IllegalArgumentException("Invalid drill output: " + amount);
        remaining = amount;
    }

    void finish(boolean protect) {
        protectedOutput = protect;
    }

    boolean isProtected() {
        return protectedOutput;
    }

    long remaining() {
        return remaining;
    }

    /** 一份没有被全部收下，说明输出仓都满了，这一 tick 不再继续。 */
    boolean drain(IntUnaryOperator transfer) {
        long before = remaining;
        for (int i = 0; i < SLICES_PER_TICK && remaining > 0; i++) {
            int offered = (int) Math.min(remaining, Integer.MAX_VALUE);
            int accepted = transfer.applyAsInt(offered);
            if (accepted < 0 || accepted > offered) {
                throw new IllegalStateException("Invalid drill transfer: " + accepted + "/" + offered);
            }
            remaining -= accepted;
            if (accepted < offered) {
                if (!protectedOutput) remaining = 0;
                break;
            }
        }
        return before != remaining;
    }

    void save(NBTTagCompound tag) {
        tag.setLong("Remaining", remaining);
        tag.setBoolean("Protected", protectedOutput);
    }

    static DrillDelivery load(NBTTagCompound tag) {
        DrillDelivery delivery = new DrillDelivery(tag.getLong("Remaining"));
        delivery.finish(tag.getBoolean("Protected"));
        return delivery;
    }
}
