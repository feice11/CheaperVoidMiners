package com.jdz.vmd.common.tileentities;

import java.util.function.LongUnaryOperator;

import net.minecraft.nbt.NBTTagCompound;

/** 一批流体的输出账目，只按输出仓实际收下的量扣减。 */
final class DrillDelivery {

    /** 每 tick 最多把输出仓轮流试 64 遍。没轮到的部分留到下一 tick，不算装不下。 */
    static final int PASSES_PER_TICK = 64;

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

    /**
     * 有的输出仓每次最多收 int 上限，所以要重复试，直到一点都收不下。
     *
     * @param transfer 把剩余的量依次交给各个输出仓，返回实际收下的量
     */
    boolean drain(LongUnaryOperator transfer) {
        final long before = remaining;
        for (int i = 0; i < PASSES_PER_TICK && remaining > 0; i++) {
            final long accepted = transfer.applyAsLong(remaining);
            if (accepted < 0 || accepted > remaining) {
                throw new IllegalStateException("Invalid drill transfer: " + accepted + "/" + remaining);
            }
            if (accepted == 0) {
                if (!protectedOutput) remaining = 0;
                break;
            }
            remaining -= accepted;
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
