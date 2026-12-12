package com.jdz.vmd.mixin;

import static com.jdz.vmd.mixin.GtnlEmptyFilterRefresh.Action.CLOSE;
import static com.jdz.vmd.mixin.GtnlEmptyFilterRefresh.Action.DISPOSE;
import static com.jdz.vmd.mixin.GtnlEmptyFilterRefresh.Action.NONE;
import static com.jdz.vmd.mixin.GtnlEmptyFilterRefresh.Action.REOPEN;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import com.cleanroommc.modularui.value.sync.ModularSyncManager;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;

/** 用同一个 MUI 会话的主面板、覆写同步值和弹窗注册表驱动缓存生命周期。 */
public class GtnlEmptyFilterRefreshTest {

    private final ModularSyncManager session = new ModularSyncManager(false);
    private final PanelSyncManager main = new PanelSyncManager(session, true);
    private final PanelSyncManager popup = new PanelSyncManager(session, false);
    private final StringSyncValue override = new StringSyncValue(() -> "");

    private int version;

    private GtnlEmptyFilterRefresh watch() {
        main.syncValue("gtnl$voidMinerOverrideText", override);
        return GtnlEmptyFilterRefresh.forPanel(main, () -> false, () -> version);
    }

    @Test
    public void ignoresClient() {
        PanelSyncManager client = new PanelSyncManager(new ModularSyncManager(true), true);
        client.syncValue("gtnl$voidMinerOverrideText", new StringSyncValue(() -> ""));
        assertNull(GtnlEmptyFilterRefresh.forPanel(client, () -> false, () -> version));
    }

    @Test
    public void openEmptyCacheWaitsForServerOverrideAndCloseAcknowledgement() {
        GtnlEmptyFilterRefresh refresh = watch();
        refresh.onBuilt(popup, null, null);
        assertEquals(NONE, refresh.tick(true, null, () -> null));
        override.setValue("!vmtweak.gui.override.error", false, false);
        assertEquals(NONE, refresh.tick(true, main, () -> null));
        override.setValue("Ow", false, false);
        assertEquals(CLOSE, refresh.tick(true, main, () -> null));
        assertEquals(NONE, refresh.tick(true, main, () -> null));
        assertEquals(NONE, refresh.tick(true, main, () -> null));
        assertEquals(DISPOSE, refresh.tick(false, main, () -> null));
        assertEquals(REOPEN, refresh.tick(false, main, () -> null));
        assertEquals(NONE, refresh.tick(true, main, () -> null));
        override.setValue("Ne", false, false);
        assertEquals(NONE, refresh.tick(true, main, () -> null));
    }

    @Test
    public void closedEmptyCacheIsDisposedOnceWithoutReopeningEvenBetweenTicks() {
        GtnlEmptyFilterRefresh refresh = watch();
        refresh.onBuilt(popup, null, null);
        override.setValue("Ow", false, false);
        assertEquals(DISPOSE, refresh.tick(false, main, () -> null));
        assertEquals(NONE, refresh.tick(false, main, () -> null));
        assertEquals(NONE, refresh.tick(true, main, () -> null));
    }

    @Test
    public void uncachedAndMatchingPreviewsNeverNeedCompensation() {
        GtnlEmptyFilterRefresh refresh = watch();
        override.setValue("Ow", false, false);
        assertEquals(NONE, refresh.tick(false, main, () -> null));
        override.setValue("", false, false);
        popup.syncValue("selected", new StringSyncValue(() -> ""));
        refresh.onBuilt(popup, main, null);
        override.setValue("Ne", false, false);
        assertEquals(NONE, refresh.tick(true, main, () -> null));
    }

    @Test
    public void validDimensionWithoutOresStillMakesNextSwitchGtnlsResponsibility() {
        GtnlEmptyFilterRefresh refresh = watch();
        refresh.onBuilt(popup, null, null);
        override.setValue("Ow", false, false);
        assertEquals(NONE, refresh.tick(true, null, () -> null));
        override.setValue("Ne", false, false);
        assertEquals(NONE, refresh.tick(true, main, () -> null));
        refresh.onBuilt(popup, null, null);
        override.setValue("Ow", false, false);
        assertEquals(NONE, refresh.tick(false, main, () -> null));
    }

    @Test
    public void subsequentDimensionChangeOrManualOpenCancelsPendingWork() {
        GtnlEmptyFilterRefresh refresh = watch();
        refresh.onBuilt(popup, null, null);
        override.setValue("Ow", false, false);
        assertEquals(CLOSE, refresh.tick(true, main, () -> null));
        override.setValue("Ne", false, false);
        assertEquals(NONE, refresh.tick(false, main, () -> null));
        assertEquals(NONE, refresh.tick(false, main, () -> null));

        override.setValue("", false, false);
        refresh.onBuilt(new PanelSyncManager(session, false), null, null);
        override.setValue("Ow", false, false);
        assertEquals(CLOSE, refresh.tick(true, main, () -> null));
        assertEquals(DISPOSE, refresh.tick(false, main, () -> null));
        assertEquals(NONE, refresh.tick(true, main, () -> null));
        assertEquals(NONE, refresh.tick(false, main, () -> null));
    }

    @Test
    public void previewChangesBeforeFirstSuccessfulRecipe() {
        GtnlEmptyFilterRefresh refresh = watch();
        popup.syncValue("selected", new StringSyncValue(() -> ""));
        Object first = new Object();
        Object second = new Object();
        refresh.onBuilt(popup, first, null);
        assertEquals(NONE, refresh.tick(true, null, () -> first));
        assertEquals(CLOSE, refresh.tick(true, null, () -> second));
        override.setValue("Ne", false, false);
        assertEquals(DISPOSE, refresh.tick(false, second, () -> second));
        assertEquals(REOPEN, refresh.tick(false, second, () -> second));
    }

    @Test
    public void firstActiveTableReplacesDifferentCachedNonEmptyPreview() {
        GtnlEmptyFilterRefresh refresh = watch();
        popup.syncValue("selected", new StringSyncValue(() -> ""));
        refresh.onBuilt(popup, new Object(), null);
        override.setValue("Ne", false, false);
        assertEquals(DISPOSE, refresh.tick(false, new Object(), () -> null));
    }

    /** 同一台机器保持 A 生效，B 预览撤销后只刷新一次；关闭的缓存不主动重开。 */
    @Test
    public void revertedPreviewRespectsOpenAndClosedCachesForBothOwners() {
        for (boolean external : new boolean[] { false, true }) {
            for (boolean local : new boolean[] { false, true }) {
                for (boolean open : new boolean[] { false, true }) {
                    ModularSyncManager ui = new ModularSyncManager(false);
                    PanelSyncManager root = new PanelSyncManager(ui, true);
                    PanelSyncManager panel = new PanelSyncManager(ui, false);
                    if (external) {
                        root.syncValue("gtnl$voidMinerOverrideText", new StringSyncValue(() -> local ? "" : "Ow"));
                    }
                    panel.syncValue("selected", new StringSyncValue(() -> ""));
                    GtnlEmptyFilterRefresh refresh = GtnlEmptyFilterRefresh.forPanel(root, () -> local, () -> version);
                    Object a = new Object();
                    Object b = new Object();
                    refresh.onBuilt(panel, b, a);
                    assertEquals(NONE, refresh.tick(open, a, () -> b));
                    if (open) {
                        assertEquals(CLOSE, refresh.tick(true, a, () -> a));
                        assertEquals(NONE, refresh.tick(true, a, () -> a));
                    }
                    assertEquals(DISPOSE, refresh.tick(false, a, () -> a));
                    assertEquals(open ? REOPEN : NONE, refresh.tick(false, a, () -> a));
                    refresh.onBuilt(panel, a, a);
                    assertEquals(NONE, refresh.tick(true, a, () -> a));
                }
            }
        }
    }

    @Test
    public void externalCommitOwnsRefreshEvenBeforeTextSyncOrDuringClose() {
        GtnlEmptyFilterRefresh refresh = watch();
        override.setValue("Ow", false, false);
        Object a = new Object();
        Object b = new Object();
        refresh.onBuilt(popup, null, a);
        assertEquals(NONE, refresh.tick(true, b, () -> b));
        refresh.onBuilt(popup, null, a);
        assertEquals(CLOSE, refresh.tick(true, a, () -> a));
        assertEquals(NONE, refresh.tick(false, b, () -> b));
        assertEquals(NONE, refresh.tick(false, b, () -> b));
    }

    @Test
    public void builtInVersionAndReversalShareOneCloseCycle() {
        GtnlEmptyFilterRefresh refresh = GtnlEmptyFilterRefresh.forPanel(main, () -> true, () -> version);
        Object a = new Object();
        Object b = new Object();
        refresh.onBuilt(popup, null, a);
        assertEquals(CLOSE, refresh.tick(true, a, () -> a));
        version++;
        assertEquals(NONE, refresh.tick(true, b, () -> b));
        assertEquals(DISPOSE, refresh.tick(false, b, () -> b));
        assertEquals(REOPEN, refresh.tick(false, b, () -> b));
        popup.syncValue("selected", new StringSyncValue(() -> ""));
        refresh.onBuilt(popup, b, b);
        assertEquals(NONE, refresh.tick(true, b, () -> b));
        version++;
        assertEquals(DISPOSE, refresh.tick(false, a, () -> a));
        assertEquals(NONE, refresh.tick(false, a, () -> a));
    }

    @Test
    public void revertingToEmptyLocalTableClosesNonEmptyPreview() {
        GtnlEmptyFilterRefresh refresh = GtnlEmptyFilterRefresh.forPanel(main, () -> false, () -> version);
        Object b = new Object();
        popup.syncValue("selected", new StringSyncValue(() -> ""));
        refresh.onBuilt(popup, b, null);
        assertEquals(NONE, refresh.tick(true, null, () -> b));
        assertEquals(CLOSE, refresh.tick(true, null, () -> null));
        assertEquals(DISPOSE, refresh.tick(false, null, () -> null));
        assertEquals(REOPEN, refresh.tick(false, null, () -> null));
    }
}
