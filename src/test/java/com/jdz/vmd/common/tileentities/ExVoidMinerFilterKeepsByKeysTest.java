package com.jdz.vmd.common.tileentities;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

import com.jdz.vmd.common.tileentities.ExVoidMinerFilter.View;

/** 验证 EX 矿机完工时如何根据 GUI 的勾选项决定是否交付抽到的矿石。 */
public class ExVoidMinerFilterKeepsByKeysTest {

    /** 用两种矿物验证勾选多项时每项都参与匹配。 */
    private static final List<Object> SELECTED = Arrays.asList("copper", "tin");

    @Test
    public void whitelistKeepsSelectedOres() {
        assertTrue(ExVoidMinerFilter.keepsByKeys(SELECTED, false, "copper"));
        assertTrue(ExVoidMinerFilter.keepsByKeys(SELECTED, false, "tin"));
        assertFalse(ExVoidMinerFilter.keepsByKeys(SELECTED, false, "iron"));
    }

    @Test
    public void blacklistKeepsUnselectedOres() {
        assertFalse(ExVoidMinerFilter.keepsByKeys(SELECTED, true, "copper"));
        assertFalse(ExVoidMinerFilter.keepsByKeys(SELECTED, true, "tin"));
        assertTrue(ExVoidMinerFilter.keepsByKeys(SELECTED, true, "iron"));
    }

    @Test
    public void emptySelectionKeepsAllOresInBothModes() {
        assertTrue(ExVoidMinerFilter.keepsByKeys(Collections.emptyList(), false, "iron"));
        assertTrue(ExVoidMinerFilter.keepsByKeys(Collections.emptyList(), true, "iron"));
    }

    @Test
    public void tooltipFollowsEffectiveMarksIncludingEmptyWhitelist() {
        BitSet marks = new BitSet();
        View empty = View.received(1, Collections.nCopies(2, null), marks, false);
        assertTrue(empty.keepsRow(1));
        marks.set(0);
        View whitelist = View.received(1, empty.rows, marks, false);
        View blacklist = View.received(1, empty.rows, marks, true);
        assertTrue(whitelist.keepsRow(0));
        assertFalse(whitelist.keepsRow(1));
        assertFalse(blacklist.keepsRow(0));
        assertTrue(blacklist.keepsRow(1));
    }
}
