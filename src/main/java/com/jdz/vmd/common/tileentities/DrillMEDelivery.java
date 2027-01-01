package com.jdz.vmd.common.tileentities;

/** 向 ME 输出仓输出的三种方式。一 tick 会输出多份，不能让 GT 当成同一笔，否则会超量接收。 */
enum DrillMEDelivery {

    /** 开工检查，只试 1 mB，不真正输出。 */
    PROBE,
    /** 保留装不下的部分：按 GT 的配方规则检查，只输出能装下的量。 */
    PROTECTED,
    /** 销毁装不下的部分：按 GT 的普通规则输出。 */
    UNPROTECTED;

    /** 每份都重新读取剩余空间，满了就不再输出。GT 允许同一 tick 继续往满的缓存里加。 */
    int deliver(int amount, long space, boolean checkMode, boolean hasCell, Transaction transaction) {
        if (space <= 0) return 0;
        boolean wholeSlice = this == UNPROTECTED && !checkMode && !hasCell;
        int offered = wholeSlice ? amount : (int) Math.min(amount, space);
        return transaction.eject(offered, this != UNPROTECTED, this != PROBE);
    }

    @FunctionalInterface
    interface Transaction {

        /** @return 实际接收的量。commit 为 false 时只检查。 */
        int eject(int offered, boolean recipeCheck, boolean commit);
    }
}
