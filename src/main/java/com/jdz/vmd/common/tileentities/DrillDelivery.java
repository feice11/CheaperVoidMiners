package com.jdz.vmd.common.tileentities;

import java.util.function.IntUnaryOperator;

import net.minecraft.nbt.NBTTagCompound;

/** 单笔钻机交付账目。仅按实际接收量扣减，沿用气体钻机原有的 long 存档格式。 */
final class DrillDelivery {

    /** 每 tick 至多提交 64 个 int 分片；未用完的产量不是被仓拒收的溢出量。 */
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

    /** 满额接收才继续交付下一片。部分接收说明所有可用仓已遍历，停止本 tick 重试。 */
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
