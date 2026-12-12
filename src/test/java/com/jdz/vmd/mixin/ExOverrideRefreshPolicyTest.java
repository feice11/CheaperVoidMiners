package com.jdz.vmd.mixin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.jdz.vmd.mixin.ExOverrideRefreshPolicy.Action;

/**
 * 直接调用 {@link ExOverrideRefreshPolicy} 的完整状态机验证：槽位空窗去抖、失败节流重试与次数上限
 * （GIVE_UP）、稳态幂等，以及修复针对的边界序列（null→非null→null、失败→成功、失败→取出方块、
 * GIVE_UP→取出→放回重置计数）。纯逻辑断言，无 Minecraft 依赖。
 */
public class ExOverrideRefreshPolicyTest {

    private final ExOverrideRefreshPolicy policy = new ExOverrideRefreshPolicy();

    /** 运行末尾开始的空窗跨过完工 tick；不重开旧表，确认移除时只唤醒一次。 */
    @Test
    public void runningRemovalBlocksRestartUntilOriginalDeadline() {
        long deadline = 70 + ExOverrideRefreshPolicy.NULL_MARKER_DEBOUNCE_TICKS;
        for (long tick = 70; tick < deadline; tick++) {
            assertSame(Action.DEBOUNCE_HOLD, policy.onRefresh(false, "A", null, tick));
            assertTrue(policy.blocksStart(null));
            assertFalse(policy.shouldScheduleCheck(!policy.blocksStart(null), tick >= 75, true));
        }
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", null, deadline));
        policy.onResolveResult(null, false, deadline);
        assertFalse(policy.blocksStart(null));
        assertTrue(policy.shouldScheduleCheck(!policy.blocksStart(null), true, true));
        assertFalse(policy.shouldScheduleCheck(true, true, true));
    }

    @Test
    public void replacementConfirmedDuringIdleWindowRestartsWithoutWaitingForRemoval() {
        assertSame(Action.DEBOUNCE_HOLD, policy.onRefresh(false, "A", null, 90));
        assertFalse(policy.shouldScheduleCheck(!policy.blocksStart(null), true, true));
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 91));
        policy.onResolveResult("B", true, 91);
        assertTrue(policy.shouldScheduleCheck(!policy.blocksStart("B"), true, true));
        assertFalse(policy.shouldScheduleCheck(true, true, true));
    }

    /** 首次构建（矿表缺失）必须立即解析，无论 marker 内容。 */
    @Test
    public void firstBuildResolvesImmediately() {
        assertSame(Action.RESOLVE, policy.onRefresh(true, null, "B", 0));
        assertSame(Action.RESOLVE, policy.onRefresh(true, null, null, 0));
        assertSame(Action.RESOLVE, policy.onRefresh(true, "A", "", 0));
    }

    /** 已生效 marker 反复 refresh 保持稳态幂等（不再重建、不再 bump revision）。 */
    @Test
    public void activeMarkerSteadyStateIsNoop() {
        assertSame(Action.RESOLVE, policy.onRefresh(false, null, "B", 0));
        policy.onResolveResult("B", true, 0);
        for (long t = 1; t <= 5; t++) {
            assertSame(Action.NOOP, policy.onRefresh(false, "B", "B", t));
        }
    }

    /** 无覆写稳态：activeMarker 与 marker 均为 null 且无失败态时不计时、不动作。 */
    @Test
    public void noOverrideSteadyStateIsNoop() {
        policy.onResolveResult(null, false, 0);
        assertSame(Action.NOOP, policy.onRefresh(false, null, null, 5));
        assertSame(Action.NOOP, policy.onRefresh(false, null, null, 1000));
    }

    /** 槽位空窗去抖：连续 20 tick 为 null 才判定确无覆写，窗口内维持现表。 */
    @Test
    public void nullWindowDebouncesBeforeFallback() {
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 0));
        policy.onResolveResult("B", true, 0);
        final long start = 100;
        for (int t = 0; t < ExOverrideRefreshPolicy.NULL_MARKER_DEBOUNCE_TICKS; t++) {
            assertSame(Action.DEBOUNCE_HOLD, policy.onRefresh(false, "B", null, start + t));
        }
        assertSame(
            Action.RESOLVE,
            policy.onRefresh(false, "B", null, start + ExOverrideRefreshPolicy.NULL_MARKER_DEBOUNCE_TICKS));
    }

    /** 去抖窗口内方块放回：立即恢复正常解析，计数复位。 */
    @Test
    public void itemPlacedBackDuringDebounceResolvesImmediately() {
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 0));
        policy.onResolveResult("B", true, 0);
        assertSame(Action.DEBOUNCE_HOLD, policy.onRefresh(false, "B", null, 100));
        assertSame(Action.NOOP, policy.onRefresh(false, "B", "B", 101));
        assertSame(Action.DEBOUNCE_HOLD, policy.onRefresh(false, "B", null, 102));
    }

    /**
     * 失败重试上限：同一 marker 连续失败 9 次后期满仍 RESOLVE；第 10 次失败后进入 GIVE_UP 且持续
     * 静默（节流窗口内外均不再解析）。onResolveResult 返回值即日志所需的进度计数。
     */
    @Test
    public void failedMarkerRetriesUpToLimitThenGivesUp() {
        long tick = 0;
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", tick));
        int count = policy.onResolveResult("B", false, tick);
        assertEquals(1, count);
        for (int i = 2; i <= ExOverrideRefreshPolicy.MAX_RESOLVE_FAILURES; i++) {
            tick += ExOverrideRefreshPolicy.RETRY_INTERVAL_TICKS;
            // 第 9 次失败后（count=9 < 10）期满仍 RESOLVE；第 10 次重试亦是。
            assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", tick));
            count = policy.onResolveResult("B", false, tick);
            assertEquals(i, count);
        }
        // 第 10 次失败后：节流窗口内外均 GIVE_UP，持续静默。
        assertSame(Action.GIVE_UP, policy.onRefresh(false, "A", "B", tick + 1));
        assertSame(
            Action.GIVE_UP,
            policy.onRefresh(false, "A", "B", tick + ExOverrideRefreshPolicy.RETRY_INTERVAL_TICKS));
        assertSame(
            Action.GIVE_UP,
            policy.onRefresh(false, "A", "B", tick + 10 * ExOverrideRefreshPolicy.RETRY_INTERVAL_TICKS));
    }

    /** GIVE_UP 后取出方块：去抖期满确认移除清空失败态，放回同 marker 重新获得完整重试机会。 */
    @Test
    public void giveUpThenItemRemovedAndReplacedResetsRetryCount() {
        long tick = 0;
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", tick));
        policy.onResolveResult("B", false, tick);
        for (int i = 2; i <= ExOverrideRefreshPolicy.MAX_RESOLVE_FAILURES; i++) {
            tick += ExOverrideRefreshPolicy.RETRY_INTERVAL_TICKS;
            assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", tick));
            policy.onResolveResult("B", false, tick);
        }
        assertSame(Action.GIVE_UP, policy.onRefresh(false, "A", "B", tick + 1));
        // 取出方块：去抖期满确认移除 → 失败态（含计数）清零。
        final long remove = tick + 100;
        for (int t = 0; t < ExOverrideRefreshPolicy.NULL_MARKER_DEBOUNCE_TICKS; t++) {
            assertSame(Action.DEBOUNCE_HOLD, policy.onRefresh(false, "A", null, remove + t));
        }
        assertSame(
            Action.RESOLVE,
            policy.onRefresh(false, "A", null, remove + ExOverrideRefreshPolicy.NULL_MARKER_DEBOUNCE_TICKS));
        assertEquals(
            0,
            policy.onResolveResult(null, false, remove + ExOverrideRefreshPolicy.NULL_MARKER_DEBOUNCE_TICKS));
        assertSame(Action.NOOP, policy.onRefresh(false, null, null, remove + 21));
        // 放回同 marker：重新 RESOLVE，失败计数从 1 重新计（期满重试而非 GIVE_UP）。
        final long replace = remove + 25;
        assertSame(Action.RESOLVE, policy.onRefresh(false, null, "B", replace));
        assertEquals(1, policy.onResolveResult("B", false, replace));
        assertSame(Action.THROTTLE_HOLD, policy.onRefresh(false, null, "B", replace + 50));
        assertSame(
            Action.RESOLVE,
            policy.onRefresh(false, null, "B", replace + ExOverrideRefreshPolicy.RETRY_INTERVAL_TICKS));
    }

    /** 中途成功清零计数：后续同一 marker 再失败时从 1 重新计（节流重试而非 GIVE_UP）。 */
    @Test
    public void successClearsFailureCount() {
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 0));
        policy.onResolveResult("B", false, 0);
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 100));
        policy.onResolveResult("B", false, 100);
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 200));
        policy.onResolveResult("B", false, 200);
        // 成功：activeMarker 变为 "B"，失败计数清零。
        assertEquals(0, policy.onResolveResult("B", true, 250));
        assertSame(Action.NOOP, policy.onRefresh(false, "B", "B", 251));
        // 换新 marker 失败：计数从 1 重新计，期满重试而非 GIVE_UP。
        assertSame(Action.RESOLVE, policy.onRefresh(false, "B", "D", 300));
        assertEquals(1, policy.onResolveResult("D", false, 300));
        assertSame(Action.THROTTLE_HOLD, policy.onRefresh(false, "B", "D", 350));
        assertSame(Action.RESOLVE, policy.onRefresh(false, "B", "D", 400));
    }

    /** 失败态不阻塞其他 marker：换新星球立即解析；新 marker 失败计数从 1 重新计。 */
    @Test
    public void newMarkerFailureCountStartsFromOne() {
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 0));
        policy.onResolveResult("B", false, 0);
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 100));
        policy.onResolveResult("B", false, 100);
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 200));
        policy.onResolveResult("B", false, 200);
        // 换 C：立即解析，C 的失败计数从 1 开始。
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "C", 205));
        assertEquals(1, policy.onResolveResult("C", false, 205));
        assertSame(Action.THROTTLE_HOLD, policy.onRefresh(false, "A", "C", 250));
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "C", 305));
    }

    /** 失败态不阻塞其他 marker：换新星球立即解析；旧失败 marker 在成功后被清除，再出现时走正常解析。 */
    @Test
    public void failureDoesNotBlockOtherMarkers() {
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 0));
        policy.onResolveResult("B", false, 0);
        assertSame(Action.THROTTLE_HOLD, policy.onRefresh(false, "A", "B", 1));
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "C", 1));
        policy.onResolveResult("C", true, 1);
        assertSame(Action.NOOP, policy.onRefresh(false, "C", "C", 2));
        assertSame(Action.RESOLVE, policy.onRefresh(false, "C", "B", 3));
    }

    /** 修复主场景（失败→取出方块）：失败态下取出方块仍正确进入去抖，期满确认移除后进入无覆写稳态。 */
    @Test
    public void failureThenItemRemovedEntersDebounceThenSteadyNoOverride() {
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 0));
        policy.onResolveResult("B", false, 0);
        final long start = 10;
        for (int t = 0; t < ExOverrideRefreshPolicy.NULL_MARKER_DEBOUNCE_TICKS; t++) {
            assertSame(Action.DEBOUNCE_HOLD, policy.onRefresh(false, "A", null, start + t));
        }
        assertSame(
            Action.RESOLVE,
            policy.onRefresh(false, "A", null, start + ExOverrideRefreshPolicy.NULL_MARKER_DEBOUNCE_TICKS));
        policy.onResolveResult(null, false, 30);
        assertSame(Action.NOOP, policy.onRefresh(false, null, null, 31));
        // 放回原失败 marker：失败态已随"确认移除"清除，立即正常解析。
        assertSame(Action.RESOLVE, policy.onRefresh(false, null, "B", 32));
    }

    /** 修复主场景（失败→成功）：失败 marker 重试成功后清除失败态并进入稳态。 */
    @Test
    public void failedMarkerResolvesAfterRetrySuccess() {
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 0));
        policy.onResolveResult("B", false, 0);
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 100));
        policy.onResolveResult("B", true, 100);
        assertSame(Action.NOOP, policy.onRefresh(false, "B", "B", 101));
        assertSame(Action.NOOP, policy.onRefresh(false, "B", "B", 500));
    }

    /** GIVE_UP 态下 marker 回到已生效的 activeMarker：稳态 NOOP 优先于失败终态；换回失败 marker 仍 GIVE_UP。 */
    @Test
    public void steadyStateNoopOverridesGiveUp() {
        assertSame(Action.RESOLVE, policy.onRefresh(false, null, "A", 0));
        policy.onResolveResult("A", true, 0);
        long tick = 0;
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", tick));
        policy.onResolveResult("B", false, tick);
        for (int i = 2; i <= ExOverrideRefreshPolicy.MAX_RESOLVE_FAILURES; i++) {
            tick += ExOverrideRefreshPolicy.RETRY_INTERVAL_TICKS;
            assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", tick));
            policy.onResolveResult("B", false, tick);
        }
        assertSame(Action.GIVE_UP, policy.onRefresh(false, "A", "B", tick + 1));
        // 方块换回 activeMarker 的维度：稳态 NOOP（非 GIVE_UP）。
        assertSame(Action.NOOP, policy.onRefresh(false, "A", "A", tick + 2));
        // 再换回失败 marker：失败态未被清除，仍 GIVE_UP。
        assertSame(Action.GIVE_UP, policy.onRefresh(false, "A", "B", tick + 3));
    }

    /** 空窗计数在 null→非null→null 往返间正确复位：第二个空窗重新计满 20 tick。 */
    @Test
    public void debounceCounterResetsBetweenWindows() {
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 0));
        policy.onResolveResult("B", true, 0);
        assertSame(Action.DEBOUNCE_HOLD, policy.onRefresh(false, "B", null, 10));
        assertSame(Action.DEBOUNCE_HOLD, policy.onRefresh(false, "B", null, 11));
        assertSame(Action.NOOP, policy.onRefresh(false, "B", "B", 12));
        assertSame(Action.DEBOUNCE_HOLD, policy.onRefresh(false, "B", null, 13));
        final long nearEnd = 13 + ExOverrideRefreshPolicy.NULL_MARKER_DEBOUNCE_TICKS - 1;
        assertSame(Action.DEBOUNCE_HOLD, policy.onRefresh(false, "B", null, nearEnd));
        assertSame(Action.RESOLVE, policy.onRefresh(false, "B", null, nearEnd + 1));
    }

    /** 读取异常标记（""）按普通 marker 处理：失败进入节流，期满重试，不产生特殊路径。 */
    @Test
    public void readFailureMarkerBehavesLikeNormalMarker() {
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "", 0));
        policy.onResolveResult("", false, 0);
        assertSame(Action.THROTTLE_HOLD, policy.onRefresh(false, "A", "", 1));
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "", 100));
    }

    @Test
    public void failedMarkerCannotStartOnOldTableEvenAfterRetryLimit() {
        for (int i = 0; i < ExOverrideRefreshPolicy.MAX_RESOLVE_FAILURES; i++) {
            long tick = i * ExOverrideRefreshPolicy.RETRY_INTERVAL_TICKS;
            assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", tick));
            policy.onResolveResult("B", false, tick);
            assertTrue(policy.blocksStart("B"));
        }
        assertSame(Action.GIVE_UP, policy.onRefresh(false, "A", "B", 2000));
        assertTrue(policy.blocksStart("B"));
        assertFalse(policy.blocksStart("A"));
        assertTrue(policy.blocksStart(null));
        policy.onResolveResult(null, false, 2100);
        assertFalse(policy.blocksStart(null));
    }

    /** 逐 tick 驱动首次失败至重试成功，GUI 重复查询不会额外触发配方检查。 */
    @Test
    public void idleServerSchedulesExactlyOneCheckOnRecovery() {
        assertSame(Action.RESOLVE, policy.onRefresh(true, null, "B", 0));
        policy.onResolveResult("B", false, 0);
        for (long tick = 0; tick < 100; tick++) {
            assertSame(Action.THROTTLE_HOLD, policy.onRefresh(false, null, "B", tick));
            assertFalse(policy.shouldScheduleCheck(!policy.blocksStart("B"), true, true));
        }
        assertSame(Action.RESOLVE, policy.onRefresh(false, null, "B", 100));
        policy.onResolveResult("B", true, 100);
        assertTrue(policy.shouldScheduleCheck(!policy.blocksStart("B"), true, true));
        assertFalse(policy.shouldScheduleCheck(true, true, true));
    }

    /** 达到上限后换回原表无需重建。关机或有在途批次时不额外触发开工。 */
    @Test
    public void returnToActiveTableRespectsManualShutdownAndInFlightCycles() {
        for (int i = 0; i < 10; i++) policy.onResolveResult("B", false, i * 100L);
        assertSame(Action.GIVE_UP, policy.onRefresh(false, "A", "B", 1000));
        assertFalse(policy.shouldScheduleCheck(!policy.blocksStart("B"), true, true));
        assertSame(Action.NOOP, policy.onRefresh(false, "A", "A", 1001));
        assertTrue(policy.shouldScheduleCheck(!policy.blocksStart("A"), true, true));
        assertFalse(policy.shouldScheduleCheck(false, true, true));
        assertFalse(policy.shouldScheduleCheck(true, true, false));
        assertFalse(policy.shouldScheduleCheck(true, true, true));
        assertFalse(policy.shouldScheduleCheck(false, false, true));
        assertFalse(policy.shouldScheduleCheck(true, false, true));
    }
}
