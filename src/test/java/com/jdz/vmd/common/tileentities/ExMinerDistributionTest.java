package com.jdz.vmd.common.tileentities;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IntSummaryStatistics;
import java.util.Iterator;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.IntStream;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import gregtech.api.enums.VoltageIndex;

/** 用确定的矿序列验证 EX 每轮独立抽取、过滤和整批合并。 */
public class ExMinerDistributionTest {

    /** 每抽使用唯一的 meta，按抽取序号还原交付量，过滤掉的位置保留零。 */
    private static int[] distinctDraws(int amount, int rounds, int draws, Predicate<ItemStack> keep) {
        Item ore = new Item();
        int[] amounts = new int[rounds * draws];
        Iterator<Integer> indices = IntStream.range(0, amounts.length)
            .iterator();
        ExMinerYield.distribute(amount, rounds, draws, () -> new ItemStack(ore, 1, indices.next()), keep, stack -> {
            assertSame(ore, stack.getItem());
            assertTrue(stack.stackSize > 0);
            assertEquals(0, amounts[stack.getItemDamage()]);
            amounts[stack.getItemDamage()] = stack.stackSize;
        });
        assertFalse(indices.hasNext());
        return amounts;
    }

    @Test
    public void eachMachinePreservesItsYieldAcrossSixteenIndependentRounds() {
        assertBatch(4, VoltageIndex.LV, 8);
        assertBatch(8, VoltageIndex.HV, 16);
        assertBatch(16, VoltageIndex.IV, 32);
    }

    private static void assertBatch(int multiplier, int tier, int expectedDraws) {
        int draws = ExMinerYield.drawsPerRound(multiplier);
        assertEquals(expectedDraws, draws);
        int amount = ExMinerYield.amount(multiplier, tier, tier);
        int[] amounts = distinctDraws(amount, 16, draws, stack -> true);
        for (int size : amounts) assertEquals(amount / draws, size);
    }

    @Test
    public void rejectedDrawsAreNeitherRetriedNorRedistributed() {
        int amount = ExMinerYield.amount(4, VoltageIndex.LV, VoltageIndex.LV);
        int draws = ExMinerYield.drawsPerRound(4);
        int[] amounts = distinctDraws(amount, 1, draws, stack -> stack.getItemDamage() % 2 == 0);
        assertArrayEquals(new int[] { 8, 0, 8, 0, 8, 0, 8, 0 }, amounts);
    }

    @Test
    public void onlyEqualItemsWithMatchingMetaAndNbtMerge() {
        Item ore = new Item();
        ItemStack base = tagged(ore, 1, 3);
        ItemStack otherItem = tagged(new Item(), 1, 3);
        ItemStack otherMeta = tagged(ore, 2, 3);
        ItemStack otherTag = tagged(ore, 1, 4);
        Iterator<ItemStack> sequence = Arrays
            .asList(base, otherItem, otherMeta, otherTag, base, otherMeta, otherTag, base)
            .iterator();
        List<ItemStack> output = new ArrayList<>();
        int amount = ExMinerYield.amount(4, VoltageIndex.LV, VoltageIndex.LV);
        ExMinerYield.distribute(
            amount,
            1,
            8,
            () -> sequence.next()
                .copy(),
            stack -> true,
            output::add);

        assertEquals(4, output.size());
        assertOutput(output, base, 24);
        assertOutput(output, otherItem, 8);
        assertOutput(output, otherMeta, 16);
        assertOutput(output, otherTag, 16);
    }

    private static void assertOutput(List<ItemStack> output, ItemStack ore, int size) {
        ItemStack expected = ore.copy();
        expected.stackSize = size;
        assertTrue(
            output.stream()
                .anyMatch(stack -> ItemStack.areItemStacksEqual(expected, stack)));
    }

    private static ItemStack tagged(Item item, int meta, int grade) {
        ItemStack stack = new ItemStack(item, 1, meta);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("grade", grade);
        stack.setTagCompound(tag);
        return stack;
    }

    @Test
    public void saturatedRoundPreservesEveryUnitAndDiffersByAtMostOnePerDraw() {
        int amount = ExMinerYield.amount(16 * 64, VoltageIndex.IV, VoltageIndex.MAX);
        int[] amounts = distinctDraws(amount, 1, ExMinerYield.drawsPerRound(16), stack -> true);
        IntSummaryStatistics stats = Arrays.stream(amounts)
            .summaryStatistics();
        assertEquals(Integer.MAX_VALUE, stats.getSum());
        assertTrue(stats.getMin() > 0);
        assertEquals(1, stats.getMax() - stats.getMin());
    }

    @Test
    public void mergedBatchSplitsIntoPositiveStacksWithoutLosingTheRemainder() {
        int amount = ExMinerYield.amount(16 * 64, VoltageIndex.IV, VoltageIndex.ZPM);
        long total = 16L * amount;
        Item ore = new Item();
        List<ItemStack> output = new ArrayList<>();
        int draws = ExMinerYield.drawsPerRound(16);
        ExMinerYield.distribute(amount, 16, draws, () -> new ItemStack(ore), stack -> true, output::add);

        assertEquals(1 + (total - 1) / Integer.MAX_VALUE, output.size());
        long delivered = 0;
        for (ItemStack stack : output) {
            assertSame(ore, stack.getItem());
            assertTrue(stack.stackSize > 0);
            delivered += stack.stackSize;
        }
        assertEquals(total, delivered);
    }
}
