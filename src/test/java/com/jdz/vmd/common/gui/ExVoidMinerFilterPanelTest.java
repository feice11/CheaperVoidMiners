package com.jdz.vmd.common.gui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import net.minecraft.item.Item;

import org.junit.Test;

import com.cleanroommc.modularui.value.BoolValue;
import com.jdz.vmd.common.tileentities.ExVoidMinerFilter.Operation;
import com.jdz.vmd.common.tileentities.ExVoidMinerFilter.View;

import gregtech.api.util.GTUtility.ItemId;

/** 直接驱动面板绑定的 MUI 值；连续点击期间不给客户端推送新快照。 */
public class ExVoidMinerFilterPanelTest {

    @Test
    public void repeatedClicksSendOneToggleEachAndOnlySnapshotsChangeTheDisplay() {
        List<ItemId> rows = Collections.singletonList(ItemId.create(new Item(), 7, null));
        AtomicReference<View> current = new AtomicReference<>(View.received(5, rows, new BitSet(), false));
        List<Operation> requests = new ArrayList<>();
        BoolValue.Dynamic ore = ExVoidMinerFilterPanel.toggle(current::get, 0, requests::add);
        BoolValue.Dynamic mode = ExVoidMinerFilterPanel.toggle(current::get, -1, requests::add);
        for (BoolValue.Dynamic button : new BoolValue.Dynamic[] { ore, mode }) {
            button.setIntValue(1 - button.getIntValue());
            button.setIntValue(1 - button.getIntValue());
            assertFalse(button.getBoolValue());
        }
        assertEquals(
            Arrays.asList(Operation.TOGGLE, Operation.TOGGLE, Operation.TOGGLE_MODE, Operation.TOGGLE_MODE),
            requests);

        BitSet marks = new BitSet();
        marks.set(0);
        current.set(View.received(5, rows, marks, true));
        assertTrue(ore.getBoolValue());
        assertTrue(mode.getBoolValue());
        assertEquals(4, requests.size());
    }
}
