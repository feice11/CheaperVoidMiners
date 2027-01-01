package com.jdz.vmd.api;

import com.jdz.vmd.common.tileentities.ExVoidMinerFilter.Operation;
import com.jdz.vmd.common.tileentities.ExVoidMinerFilter.View;

/** EX 虚空矿机的维度覆写和过滤接口，供过滤面板和外部调用。只由 {@code MTEVoidMinerEXBase} 实现。 */
public interface IVoidMinerOverride {

    /** @return 警告的 lang 键，没有警告时为空串 */
    String vmd$getWarning();

    /** @return 生效的维度缩写；没有覆写时为空串；有警告时为 {@code !} 加 lang 键 */
    String vmd$getOverrideDisplayText();

    /** 按控制器槽里的维度方块更新矿表。仅服务端。 */
    void vmd$refreshExFilter();

    /** 当前矿表的行、版本号和勾选。仅服务端。 */
    View vmd$getExFilterView();

    /** 执行一次过滤操作。版本号或行号与当前矿表对不上时拒绝。 */
    void vmd$applyExFilterAction(long revision, int row, Operation operation);

    /** @return 操作被拒绝的次数，不存档。面板发现它变了就重新同步，改回客户端抢先显示的勾选。 */
    int vmd$getExFilterSyncEpoch();
}
