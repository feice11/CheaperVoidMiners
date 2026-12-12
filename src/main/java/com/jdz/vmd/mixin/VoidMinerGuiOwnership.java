package com.jdz.vmd.mixin;

import com.cleanroommc.modularui.value.sync.PanelSyncManager;

/** 按当前窗口实际注册的同步项判断普通矿机 GUI 的归属，不依赖 GTNL 类或全局开关。 */
public final class VoidMinerGuiOwnership {

    /** GTNL 覆写行的同步键；补刷新只读该行，不另注册同步值。 */
    static final String EXTERNAL_OVERRIDE = "gtnl$voidMinerOverrideText";

    private VoidMinerGuiOwnership() {}

    /** 弹窗有独立的同步表，但与终端共用同一会话；始终查询该会话的主面板。 */
    public static boolean hasExternalOverride(PanelSyncManager panel) {
        return panel.getModularSyncManager()
            .getMainPSM()
            .findSyncHandlerNullable(EXTERNAL_OVERRIDE) != null;
    }
}
