package com.jdz.vmd.mixin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.jdz.vmd.mixin.ExOverrideRefreshPolicy.Action;

/** 换维度方块和重试的规则。 */
public class ExOverrideRefreshPolicyTest {

    private final ExOverrideRefreshPolicy policy = new ExOverrideRefreshPolicy();

    /** 运行中取出方块，完工后也不能用旧矿表开始，确认取出时只请求一次检查。 */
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

    /** 第一次必须立即解析。 */
    @Test
    public void firstBuildResolvesImmediately() {
        assertSame(Action.RESOLVE, policy.onRefresh(true, null, "B", 0));
        assertSame(Action.RESOLVE, policy.onRefresh(true, null, null, 0));
        assertSame(Action.RESOLVE, policy.onRefresh(true, "A", "", 0));
    }

    /** 没有变化时不重新解析。 */
    @Test
    public void activeMarkerSteadyStateIsNoop() {
        assertSame(Action.RESOLVE, policy.onRefresh(false, null, "B", 0));
        policy.onResolveResult("B", true, 0);
        for (long t = 1; t <= 5; t++) {
            assertSame(Action.NOOP, policy.onRefresh(false, "B", "B", t));
        }
    }

    /** 一直没有方块时什么也不做。 */
    @Test
    public void noOverrideSteadyStateIsNoop() {
        policy.onResolveResult(null, false, 0);
        assertSame(Action.NOOP, policy.onRefresh(false, null, null, 5));
        assertSame(Action.NOOP, policy.onRefresh(false, null, null, 1000));
    }

    /** 空置满 20 tick 才算取出。 */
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

    /** 20 tick 内放回，计时重置。 */
    @Test
    public void itemPlacedBackDuringDebounceResolvesImmediately() {
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 0));
        policy.onResolveResult("B", true, 0);
        assertSame(Action.DEBOUNCE_HOLD, policy.onRefresh(false, "B", null, 100));
        assertSame(Action.NOOP, policy.onRefresh(false, "B", "B", 101));
        assertSame(Action.DEBOUNCE_HOLD, policy.onRefresh(false, "B", null, 102));
    }

    /** 连续失败 10 次后不再重试。 */
    @Test
    public void failedMarkerRetriesUpToLimitThenGivesUp() {
        long tick = 0;
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", tick));
        int count = policy.onResolveResult("B", false, tick);
        assertEquals(1, count);
        for (int i = 2; i <= ExOverrideRefreshPolicy.MAX_RESOLVE_FAILURES; i++) {
            tick += ExOverrideRefreshPolicy.RETRY_INTERVAL_TICKS;
            // 第 9 次失败后仍会重试。
            assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", tick));
            count = policy.onResolveResult("B", false, tick);
            assertEquals(i, count);
        }
        // 第 10 次失败后不再重试。
        assertSame(Action.GIVE_UP, policy.onRefresh(false, "A", "B", tick + 1));
        assertSame(
            Action.GIVE_UP,
            policy.onRefresh(false, "A", "B", tick + ExOverrideRefreshPolicy.RETRY_INTERVAL_TICKS));
        assertSame(
            Action.GIVE_UP,
            policy.onRefresh(false, "A", "B", tick + 10 * ExOverrideRefreshPolicy.RETRY_INTERVAL_TICKS));
    }

    /** 停止重试后，取出方块再放回可以重新开始。 */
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
        // 取出方块，失败次数清零。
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
        // 放回后重新计数。
        final long replace = remove + 25;
        assertSame(Action.RESOLVE, policy.onRefresh(false, null, "B", replace));
        assertEquals(1, policy.onResolveResult("B", false, replace));
        assertSame(Action.THROTTLE_HOLD, policy.onRefresh(false, null, "B", replace + 50));
        assertSame(
            Action.RESOLVE,
            policy.onRefresh(false, null, "B", replace + ExOverrideRefreshPolicy.RETRY_INTERVAL_TICKS));
    }

    /** 成功后失败次数清零。 */
    @Test
    public void successClearsFailureCount() {
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 0));
        policy.onResolveResult("B", false, 0);
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 100));
        policy.onResolveResult("B", false, 100);
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 200));
        policy.onResolveResult("B", false, 200);
        assertEquals(0, policy.onResolveResult("B", true, 250));
        assertSame(Action.NOOP, policy.onRefresh(false, "B", "B", 251));
        // 换一个方块后从 1 重新计数。
        assertSame(Action.RESOLVE, policy.onRefresh(false, "B", "D", 300));
        assertEquals(1, policy.onResolveResult("D", false, 300));
        assertSame(Action.THROTTLE_HOLD, policy.onRefresh(false, "B", "D", 350));
        assertSame(Action.RESOLVE, policy.onRefresh(false, "B", "D", 400));
    }

    /** 换方块后立即解析，失败次数从 1 重新计数。 */
    @Test
    public void newMarkerFailureCountStartsFromOne() {
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 0));
        policy.onResolveResult("B", false, 0);
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 100));
        policy.onResolveResult("B", false, 100);
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 200));
        policy.onResolveResult("B", false, 200);
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "C", 205));
        assertEquals(1, policy.onResolveResult("C", false, 205));
        assertSame(Action.THROTTLE_HOLD, policy.onRefresh(false, "A", "C", 250));
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "C", 305));
    }

    /** 换方块并成功后，之前失败的方块也能重新解析。 */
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

    /** 失败后取出方块，空置满 20 tick 后恢复为没有方块。 */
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
        // 放回之前失败的方块，立即解析。
        assertSame(Action.RESOLVE, policy.onRefresh(false, null, "B", 32));
    }

    /** 重试成功后恢复正常。 */
    @Test
    public void failedMarkerResolvesAfterRetrySuccess() {
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 0));
        policy.onResolveResult("B", false, 0);
        assertSame(Action.RESOLVE, policy.onRefresh(false, "A", "B", 100));
        policy.onResolveResult("B", true, 100);
        assertSame(Action.NOOP, policy.onRefresh(false, "B", "B", 101));
        assertSame(Action.NOOP, policy.onRefresh(false, "B", "B", 500));
    }

    /** 停止重试后，换回正在生效的方块不需要解析；再换回失败的方块，仍不重试。 */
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
        assertSame(Action.NOOP, policy.onRefresh(false, "A", "A", tick + 2));
        assertSame(Action.GIVE_UP, policy.onRefresh(false, "A", "B", tick + 3));
    }

    /** 第二次空置重新计满 20 tick。 */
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

    /** 读不出的方块（空串）与其他失败一样重试。 */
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

    /** 重试成功时只请求一次检查，反复打开界面不会多次请求。 */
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

    /** 停止重试后换回原来的方块，不需要重建矿表。关机或正在生产时不请求检查。 */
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
