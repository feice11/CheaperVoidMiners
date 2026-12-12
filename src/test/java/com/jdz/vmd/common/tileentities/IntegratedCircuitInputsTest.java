package com.jdz.vmd.common.tileentities;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

/** 用局部物品替代 GT 注册表，实际验证普通总线、控制器和 ME 混排时的选择与引用。 */
public class IntegratedCircuitInputsTest {

    private final Item circuit = new Item();

    @Test
    public void controllerBeforeMeDoesNotOverrideGhostOrDetachDrill() {
        ItemStack controller = new ItemStack(circuit, 1, 3);
        ItemStack ghost = new ItemStack(circuit, 0, 7);
        ItemStack drill = new ItemStack(new Item(), 2, 0);
        List<ItemStack> stored = new ArrayList<>(Arrays.asList(drill, controller, ghost));
        List<ItemStack> buses = IntegratedCircuitInputs.busInputs(stored, controller);
        assertEquals(7, IntegratedCircuitInputs.readFirstConfig(buses, stack -> stack.getItem() == circuit));
        assertSame(ghost, buses.get(1));
        assertSame(drill, buses.get(0));
        buses.get(0).stackSize--;
        assertEquals(1, drill.stackSize);
    }

    @Test
    public void identicalBusCircuitIsNotTheControllerAndZeroStillTakesPrecedence() {
        ItemStack controller = new ItemStack(circuit, 1, 0);
        ItemStack bus = controller.copy();
        ItemStack me = new ItemStack(circuit, 1, 8);
        List<ItemStack> stored = new ArrayList<>(Arrays.asList(bus, controller, me));
        List<ItemStack> buses = IntegratedCircuitInputs.busInputs(stored, controller);
        assertEquals(2, buses.size());
        assertSame(bus, buses.get(0));
        assertEquals(0, IntegratedCircuitInputs.readFirstConfig(buses, stack -> stack.getItem() == circuit));
    }

    @Test
    public void controllerAloneDoesNotSelectARecipe() {
        ItemStack controller = new ItemStack(circuit, 1, 4);
        List<ItemStack> stored = new ArrayList<>();
        stored.add(controller);
        assertEquals(0, IntegratedCircuitInputs.readFirstConfig(IntegratedCircuitInputs.busInputs(stored, controller)));
    }
}
