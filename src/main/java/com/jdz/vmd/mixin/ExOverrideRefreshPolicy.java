package com.jdz.vmd.mixin;

import java.util.Objects;

/**
 * 决定 EX 何时换矿表、何时重试。
 *
 * <ul>
 * <li>更换维度方块时，槽位会短暂为空。空置满 {@link #NULL_MARKER_DEBOUNCE_TICKS} tick 才算取出，之前保持原来的矿表。</li>
 * <li>目标维度没有矿表时，每 {@link #RETRY_INTERVAL_TICKS} tick 重试一次，连续失败 {@link #MAX_RESOLVE_FAILURES} 次后
 * 停止。换成别的方块、取出后重新放入或解析成功，都会重新计数。</li>
 * </ul>
 * 每台机器一个实例，状态不存档。下文的 marker 是槽里方块的维度缩写，null 表示没有方块。
 */
public final class ExOverrideRefreshPolicy {

    public enum Action {
        /** 立即解析矿表。 */
        RESOLVE,
        /** 槽位刚空，先保持原来的矿表。 */
        DEBOUNCE_HOLD,
        /** 解析失败不久，等待下次重试。 */
        THROTTLE_HOLD,
        /** 失败次数已达上限，不再重试。 */
        GIVE_UP,
        /** 没有变化。 */
        NOOP
    }

    /** 槽位空置多久才算取出方块，单位 tick。 */
    public static final int NULL_MARKER_DEBOUNCE_TICKS = 20;

    /** 解析失败后的重试间隔，单位 tick。 */
    public static final long RETRY_INTERVAL_TICKS = 100;

    /** 连续失败的上限。矿表在启动时生成，之后不会变，一直重试只会刷日志。 */
    public static final int MAX_RESOLVE_FAILURES = 10;

    /** 最近解析失败的维度缩写，没有失败时为 null。 */
    private String failedMarker;

    /** failedMarker 连续失败的次数。 */
    private int failedCount;

    /** 最近一次失败的世界时间。 */
    private long failedMarkerTick;

    /** 槽位变空的世界时间，-1 表示不在空置期。 */
    private long nullMarkerSinceTick = -1;

    /** 上次刷新时是否因为没有矿表而无法开始。 */
    private boolean waitingForTarget;

    /**
     * 每次刷新时调用，返回该做什么。
     *
     * @param filterAbsent 还没有确定过矿表，必须立即解析
     * @param activeMarker 正在生效的维度缩写，没有覆写时为 null
     * @param marker       槽里方块的维度缩写；没有方块时为 null；读不出时为空串
     * @param nowTick      当前世界时间
     */
    public Action onRefresh(boolean filterAbsent, String activeMarker, String marker, long nowTick) {
        if (filterAbsent) return Action.RESOLVE;
        if (marker == null) {
            if (activeMarker == null && failedMarker == null) {
                nullMarkerSinceTick = -1;
                return Action.NOOP;
            }
            if (nullMarkerSinceTick < 0) nullMarkerSinceTick = nowTick;
            if (nowTick - nullMarkerSinceTick < NULL_MARKER_DEBOUNCE_TICKS) {
                return Action.DEBOUNCE_HOLD;
            }
            return Action.RESOLVE;
        }
        nullMarkerSinceTick = -1;
        if (Objects.equals(activeMarker, marker)) return Action.NOOP;
        if (marker.equals(failedMarker)) {
            if (failedCount >= MAX_RESOLVE_FAILURES) return Action.GIVE_UP;
            if (nowTick - failedMarkerTick < RETRY_INTERVAL_TICKS) {
                return Action.THROTTLE_HOLD;
            }
            return Action.RESOLVE;
        }
        return Action.RESOLVE;
    }

    /** 目标还没确定时不能开始新的一批，换方块的空置期也算。 */
    public boolean blocksStart(String marker) {
        if (marker == null) return nullMarkerSinceTick >= 0 || failedMarker != null;
        return marker.equals(failedMarker);
    }

    /** 矿表从不可用变为可用时返回一次 true。GT 不会轮询空闲的机器，需要主动请求检查。 */
    public boolean shouldScheduleCheck(boolean targetReady, boolean idle, boolean allowedToWork) {
        boolean recovered = waitingForTarget && targetReady;
        waitingForTarget = !targetReady;
        return recovered && idle && allowedToWork;
    }

    /**
     * 记录解析结果。成功或 marker 为 null 时清除失败记录。
     *
     * @return 这个 marker 连续失败的次数，成功时为 0
     */
    public int onResolveResult(String marker, boolean success, long nowTick) {
        if (marker == null) {
            failedMarker = null;
            failedCount = 0;
            nullMarkerSinceTick = -1;
            return 0;
        }
        if (success) {
            failedMarker = null;
            failedCount = 0;
            nullMarkerSinceTick = -1;
            return 0;
        }
        failedCount = marker.equals(failedMarker) ? failedCount + 1 : 1;
        failedMarker = marker;
        failedMarkerTick = nowTick;
        return failedCount;
    }
}
