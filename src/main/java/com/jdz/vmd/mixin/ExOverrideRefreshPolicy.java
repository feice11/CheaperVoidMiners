package com.jdz.vmd.mixin;

import java.util.Objects;

/**
 * EX 维度覆写刷新的状态机决策器：槽位空窗去抖与解析失败节流重试。
 *
 * <p>
 * 动机：{@code VMDVoidMinerBaseMixin} 原实现把"解析失败"当作"已处理"（记录 marker 后本会话永不重试），
 * 且槽位空窗（取出/替换维度方块的中间 tick）被当作"确认移除覆写"立即换表，两者共同造成换星球后
 * 过滤表停留/回退到错误矿表且会话内无法恢复。本类把瞬态与失败从"终态"改为"待重试态"：
 * </p>
 * <ul>
 * <li>空窗去抖：marker 短暂为 null 时维持现表；连续 {@link #NULL_MARKER_DEBOUNCE_TICKS} tick 仍为
 * null 才判定确无覆写（按世界 tick 计时，与 refresh 调用频率无关）；</li>
 * <li>失败节流与重试上限：解析失败后进入 {@link #RETRY_INTERVAL_TICKS} 节流重试态，同一 marker 每
 * 100 tick 重试一次（marker 数据驱动，不假设任何具体维度）；连续 {@link #MAX_RESOLVE_FAILURES} 次
 * 失败后停止自动重试（矿表是启动期静态数据，对配置性缺失的维度重试必然失败，无限重试只产生日志
 * 噪音），换 marker、重新放入方块或解析成功后自动恢复解析机会。</li>
 * </ul>
 * <p>
 * 状态全部为实例字段：每台机器（TE）一个实例，机器之间互不干扰；会话态，不持久化（重启后按
 * NBT 与槽位内容重建）。对任何永远解析失败的 marker 均稳定：节流重试、达上限后静默（GIVE_UP），
 * 不崩溃、不影响其他 marker 的正常解析。
 * </p>
 */
public final class ExOverrideRefreshPolicy {

    /** refresh 决策动作。 */
    public enum Action {
        /** 立即执行解析（首次构建、去抖期满、重试期满或 marker 变化）。 */
        RESOLVE,
        /** 槽位空窗去抖窗口内：维持现表，等待方块放回或去抖期满。 */
        DEBOUNCE_HOLD,
        /** 解析失败节流窗口内：维持现表，等待重试间隔期满。 */
        THROTTLE_HOLD,
        /**
         * 静默终态：同一 marker 连续失败达 {@link #MAX_RESOLVE_FAILURES} 次后停止自动重试——不再
         * 解析、不再产生日志。换 marker、重新放入方块（经确认移除覆写后重放）或解析成功后离开此态。
         */
        GIVE_UP,
        /** 稳态：当前 marker 已成功生效且无失败态，无需任何动作。 */
        NOOP
    }

    /**
     * 槽位空窗去抖长度（世界 tick）：取出/替换维度方块的正常操作耗时远短于此值，期间维持现表
     * （不换表、不 bump revision、不改覆写镜像状态）。
     */
    public static final int NULL_MARKER_DEBOUNCE_TICKS = 20;

    /** 解析失败后的重试间隔（世界 tick）：失败 marker 每 100 tick 重试一次。 */
    public static final long RETRY_INTERVAL_TICKS = 100;

    /**
     * 同一 marker 连续解析失败的重试次数上限：达到后进入 GIVE_UP 静默终态。动机——矿表是启动期
     * 静态数据（BartWorks FMLLoadComplete 阶段生成），对配置性缺失的维度（如无矿表的私人维度
     * 缩写）重试必然失败，无限重试只产生重复日志噪音。
     */
    public static final int MAX_RESOLVE_FAILURES = 10;

    /**
     * 最近一次解析失败的 marker（null 表示当前无失败态）；与空窗计时一并由 {@link #onResolveResult}
     * 维护。实例会话态，非持久化。
     */
    private String failedMarker;

    /**
     * {@link #failedMarker} 的连续失败次数：同一 marker 失败累加，换 marker 重置为 1，成功或确认
     * 移除覆写时清零。达到 {@link #MAX_RESOLVE_FAILURES} 后 onRefresh 返回 GIVE_UP。
     */
    private int failedCount;

    /** 最近一次失败尝试时的世界 tick，用于节流窗口计算。 */
    private long failedMarkerTick;

    /**
     * 槽位空窗（marker == null）开始时的世界 tick；-1 表示当前不处于空窗。按真实世界 tick 计时，
     * 不依赖 refresh 的调用频率。
     */
    private long nullMarkerSinceTick = -1;

    /** 记录上次刷新是否因目标不可用而无法开工，包含首次建表失败和无矿表的实际维度。 */
    private boolean waitingForTarget;

    /**
     * 依据当前输入与内部状态给出本次 refresh 的动作。
     *
     * @param filterAbsent 是否尚未完成首次维度解析；此时必须立即解析
     * @param activeMarker 最后一次成功解析并生效的 marker（{@code vmd$exMarker}），确认移除后为 null；
     *                     失败期间保持旧值
     * @param marker       本次读取到的槽位 marker（null=槽位无维度方块，""=读取异常，其余为缩写）
     * @param nowTick      当前世界 tick，用于去抖与节流计时
     * @return 本次 refresh 应执行的动作
     */
    public Action onRefresh(boolean filterAbsent, String activeMarker, String marker, long nowTick) {
        if (filterAbsent) return Action.RESOLVE;
        if (marker == null) {
            if (activeMarker == null && failedMarker == null) {
                // 已处于"无覆写"稳态：不再计时、不再重建，保持幂等。
                nullMarkerSinceTick = -1;
                return Action.NOOP;
            }
            if (nullMarkerSinceTick < 0) nullMarkerSinceTick = nowTick;
            if (nowTick - nullMarkerSinceTick < NULL_MARKER_DEBOUNCE_TICKS) {
                // 短暂空窗（取出/替换方块）：维持现表，不换表、不 bump、不改覆写镜像状态。
                return Action.DEBOUNCE_HOLD;
            }
            // 连续 NULL_MARKER_DEBOUNCE_TICKS 仍为 null：判定确无覆写。
            return Action.RESOLVE;
        }
        nullMarkerSinceTick = -1;
        if (Objects.equals(activeMarker, marker)) return Action.NOOP;
        if (marker.equals(failedMarker)) {
            // 连续失败达上限：静默终态，不再解析、不再产生日志（不更新 failedMarkerTick）。
            if (failedCount >= MAX_RESOLVE_FAILURES) return Action.GIVE_UP;
            if (nowTick - failedMarkerTick < RETRY_INTERVAL_TICKS) {
                // 同一失败 marker 的节流窗口：维持现表，等下一次重试。
                return Action.THROTTLE_HOLD;
            }
            // 节流期满且未达上限：重试解析。
            return Action.RESOLVE;
        }
        return Action.RESOLVE;
    }

    /** 旧表仅供显示和在途批次使用；正常移除的去抖空窗也必须等到目标确认才可开工。 */
    public boolean blocksStart(String marker) {
        if (marker == null) return nullMarkerSinceTick >= 0 || failedMarker != null;
        return marker.equals(failedMarker);
    }

    /** GT 的事件模式不会轮询空闲机器。只在不可用转为可用时请求一次复查，不代替玩家开机。 */
    public boolean shouldScheduleCheck(boolean targetReady, boolean idle, boolean allowedToWork) {
        boolean recovered = waitingForTarget && targetReady;
        waitingForTarget = !targetReady;
        return recovered && idle && allowedToWork;
    }

    /**
     * 解析结果反馈：marker 为 null（确认移除覆写完成，或首次无覆写构建）时复位全部失败态；成功清除
     * 失败态；失败进入/刷新失败态（同一 marker 连续计数累加，新 marker 从 1 重计）。
     *
     * @return 该 marker 更新后的连续失败次数（成功或确认移除返回 0），供调用方输出重试进度日志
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
