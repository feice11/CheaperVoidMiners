package com.jdz.vmd.api;

import com.jdz.vmd.common.tileentities.ExVoidMinerFilter.Operation;
import com.jdz.vmd.common.tileentities.ExVoidMinerFilter.View;

/**
 * EX 虚空矿机维度覆写与过滤的公开契约，只由本模组的 {@code MTEVoidMinerEXBase} 实现，
 * GT 原版和其他模组的虚空矿机不实现它。供 EX 面板与外部调用方使用，方法前缀统一为 vmd$。
 */
public interface IVoidMinerOverride {

    /** @return 当前警告消息（lang 键原文），无警告时为空字符串。 */
    String vmd$getWarning();

    /** @return 无覆写空串；成功为维度缩写；警告为带 {@code !} 前缀的 lang 键，本地化由客户端完成。 */
    String vmd$getOverrideDisplayText();

    /** Refreshes the server's EX ore table while the controller is stopped or its filter is closed. */
    void vmd$refreshExFilter();

    /** Refreshes the EX view on the server and returns its rows, revision and current selection. */
    View vmd$getExFilterView();

    /** Applies an EX filter action only if its revision and row still identify the current server table. */
    void vmd$applyExFilterAction(long revision, int row, Operation operation);

    /** @return EX 过滤动作被拒绝时自增的会话级计数器（不持久化）；面板据此强制重推权威快照纠正乐观勾选。 */
    int vmd$getExFilterSyncEpoch();
}
