package com.jdz.vmd.common.tileentities;

/** 向 ME 输出仓输出的三种方式。 */
enum DrillMEDelivery {

    /** 开工检查，只试 1 mB，不真正输出。 */
    PROBE,
    /** 保留装不下的部分：按 GT 的配方规则检查。 */
    PROTECTED,
    /** 销毁装不下的部分：按 GT 的普通规则输出。 */
    UNPROTECTED;

    /**
     * 与 GT 相同：没装元件也没开 Check Mode 的仓，只要还有空间就一次收下全部，其余的仓只收剩余空间。
     * 不能拆成几份交给前者，第一份就会用完空间，后面的会被拒收。
     */
    long deliver(long amount, long space, boolean checkMode, boolean hasCell, Transaction transaction) {
        // GT 允许同一 tick 继续往满的缓存里加，这里不允许。
        if (space <= 0) return 0;
        final long offered = checkMode || hasCell ? Math.min(amount, space) : amount;
        return transaction.eject(offered, this != UNPROTECTED, this != PROBE);
    }

    @FunctionalInterface
    interface Transaction {

        /** @return 实际接收的量。commit 为 false 时只检查。 */
        long eject(long offered, boolean recipeCheck, boolean commit);
    }
}
