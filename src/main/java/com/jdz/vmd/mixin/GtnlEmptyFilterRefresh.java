package com.jdz.vmd.mixin;

import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;

/** 每个服务端窗口独立跟踪过滤预览。内置换表共用关闭流程，GTNL 已有版本的换表仍交给它处理。 */
public final class GtnlEmptyFilterRefresh {

    /** 每次服务端更新至多执行一个面板动作。 */
    public enum Action {
        NONE,
        CLOSE,
        DISPOSE,
        REOPEN
    }

    /** 关闭并不清缓存，收到关闭回执后才能安全丢弃。 */
    private enum State {
        IDLE,
        CACHED,
        CLOSING,
        DISPOSED
    }

    /** GTNL 的主窗口同步项；内置窗口没有该项。 */
    private final StringSyncValue override;
    /** 本地不可采时 GTNL 首次提交不递增版本，需要另行观察。 */
    private final boolean needsFirstCommit;
    /** 内置版本只在本窗口拥有换表刷新权时读取。 */
    private final IntSupplier version;
    private int builtVersion;
    private State state = State.IDLE;
    /** 区分已提交的空表和从未提交维度。 */
    private boolean awaitingFirst;
    private String target;
    /** 构建时真实表和预览表分别记录，不能将尚未撤销的预览当成过期缓存。 */
    private Object committed;
    private Object preview;

    private GtnlEmptyFilterRefresh(StringSyncValue override, boolean needsFirstCommit, IntSupplier version) {
        this.override = override;
        this.needsFirstCommit = needsFirstCommit;
        this.version = version;
    }

    /** 两种服务端均需识别预览撤销，客户端只响应面板消息。 */
    public static GtnlEmptyFilterRefresh forPanel(PanelSyncManager main, BooleanSupplier canMineLocal,
        IntSupplier version) {
        if (main.isClient()) return null;
        StringSyncValue override = main
            .findSyncHandlerNullable(VoidMinerGuiOwnership.EXTERNAL_OVERRIDE, StringSyncValue.class);
        return new GtnlEmptyFilterRefresh(override, override != null && !canMineLocal.getAsBoolean(), version);
    }

    /** active 必须在进入临时预览前取得；空弹窗没有 selected 同步项。 */
    public void onBuilt(PanelSyncManager popup, Object shown, Object active) {
        preview = popup.findSyncHandlerNullable("selected") == null ? null : shown;
        committed = active;
        if (override == null) builtVersion = version.getAsInt();
        target = needsFirstCommit ? dimension() : null;
        awaitingFirst = needsFirstCommit && target == null && active == null;
        state = State.CACHED;
    }

    /** 无覆写或警告均未在不可采的本地世界建立有效维度。 */
    private String dimension() {
        String value = override.getValue();
        return value.isEmpty() || value.startsWith("!") ? null : value;
    }

    /** 已关闭的缓存只丢弃；打开的等关闭回执后丢弃，再隔一次更新重开。 */
    public Action tick(boolean open, Object active, Supplier<?> slot) {
        if (state == State.IDLE) return Action.NONE;
        boolean firstCommit = awaitingFirst && dimension() != null;
        if (firstCommit) {
            awaitingFirst = false;
            target = dimension();
            committed = active;
        } else if (!awaitingFirst && override != null
            && (active != committed || (target != null && !target.equals(dimension())))) {
                // 外部版本监听负责正常提交；实际表可能先于同步文本发生变化。
                state = State.IDLE;
                return Action.NONE;
            }
        if (state == State.CACHED) {
            boolean changed = override == null && version.getAsInt() != builtVersion;
            if (!changed) {
                // 首次确认以实际表为准；尚未生效的预览只在槽位目标改变时失效。
                boolean followSlot = !firstCommit && (awaitingFirst || preview != committed);
                Object expected = followSlot ? slot.get() : committed;
                if (preview == expected) return Action.NONE;
            }
            state = open ? State.CLOSING : State.IDLE;
            return open ? Action.CLOSE : Action.DISPOSE;
        }
        if (state == State.CLOSING) {
            if (open) return Action.NONE;
            state = State.DISPOSED;
            return Action.DISPOSE;
        }
        state = State.IDLE;
        return open ? Action.NONE : Action.REOPEN;
    }
}
