package com.jdz.vmd.mixin;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.cleanroommc.modularui.value.sync.ModularSyncManager;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;

/** 使用真实 MUI 主面板和子面板验证本次构建的归属，不启动或模拟 GTNL。 */
public class VoidMinerGuiOwnershipTest {

    @Test
    public void popupFollowsMainPanelOnBothSidesOnlyAfterRegistration() {
        for (boolean client : new boolean[] { false, true }) {
            ModularSyncManager session = new ModularSyncManager(client);
            PanelSyncManager main = new PanelSyncManager(session, true);
            PanelSyncManager popup = new PanelSyncManager(session, false);
            assertFalse(VoidMinerGuiOwnership.hasExternalOverride(main));
            assertFalse(VoidMinerGuiOwnership.hasExternalOverride(popup));
            main.syncValue("gtnl$voidMinerOverrideText", new StringSyncValue(() -> ""));
            assertTrue(VoidMinerGuiOwnership.hasExternalOverride(main));
            assertTrue(VoidMinerGuiOwnership.hasExternalOverride(popup));
            PanelSyncManager other = new PanelSyncManager(new ModularSyncManager(client), true);
            assertFalse(VoidMinerGuiOwnership.hasExternalOverride(other));
        }
    }

    @Test
    public void unrelatedKeysAndChildRegistrationsDoNotClaimTheMainPanel() {
        ModularSyncManager session = new ModularSyncManager(false);
        PanelSyncManager main = new PanelSyncManager(session, true);
        PanelSyncManager popup = new PanelSyncManager(session, false);
        main.syncValue("vmd$overrideText", new StringSyncValue(() -> "Ow"));
        main.syncValue("gtnl$voidMinerOverrideText", 1, new StringSyncValue(() -> "Ow"));
        popup.syncValue("gtnl$voidMinerOverrideText", new StringSyncValue(() -> "Ow"));
        assertFalse(VoidMinerGuiOwnership.hasExternalOverride(main));
        assertFalse(VoidMinerGuiOwnership.hasExternalOverride(popup));
    }
}
