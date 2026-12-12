package com.jdz.vmd.common.tileentities;

/** 将钻机的交付阶段映射到 GT 的事务语义，避免把同一 tick 的多个 int 分片视为一笔无限输入。 */
enum DrillMEDelivery {

    /** 开工只检查 1 mB，不提交事务。 */
    PROBE,
    /** 完工仍要让 GT 在元件副本上检查可接收量，只提交通过的部分。 */
    PROTECTED,
    /** 允许销毁时沿用 GT 的非配方事务。 */
    UNPROTECTED;

    /** 每片重新读取物理余量，禁止利用 GT 的同 tick 放行规则向已满的缓存追加。 */
    int deliver(int amount, long space, boolean checkMode, boolean hasCell, Transaction transaction) {
        if (space <= 0) return 0;
        boolean wholeSlice = this == UNPROTECTED && !checkMode && !hasCell;
        int offered = wholeSlice ? amount : (int) Math.min(amount, space);
        return transaction.eject(offered, this != UNPROTECTED, this != PROBE);
    }

    /** 隔离 GT 仓事务与钻机分片策略。 */
    @FunctionalInterface
    interface Transaction {

        /** 按指定的检查模式尝试输入，返回实际接收量；仅完工请求提交。 */
        int eject(int offered, boolean recipeCheck, boolean commit);
    }
}
