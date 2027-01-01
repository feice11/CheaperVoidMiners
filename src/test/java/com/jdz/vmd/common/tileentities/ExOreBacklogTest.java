package com.jdz.vmd.common.tileentities;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ObjectIntIdentityMap;
import net.minecraft.util.RegistryNamespaced;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import cpw.mods.fml.relauncher.ReflectionHelper;
import gregtech.api.enums.VoltageIndex;

/** 输出总线装不下的矿石要留下来，不多也不少。 */
public class ExOreBacklogTest {

    /** 物品编号表的字段名（反混淆名）。 */
    private static final String ITEM_IDS = "underlyingIntegerMap";

    private final Item ore = new Item();
    private ObjectIntIdentityMap gameItemIds;

    /** 读档要按编号找回物品，测试期间换上临时的编号表，不改动游戏的注册表。 */
    @Before
    public void useTestItemIds() {
        gameItemIds = ReflectionHelper.getPrivateValue(RegistryNamespaced.class, Item.itemRegistry, ITEM_IDS);
        ObjectIntIdentityMap testItemIds = new ObjectIntIdentityMap();
        testItemIds.func_148746_a(ore, 1);
        ReflectionHelper.setPrivateValue(RegistryNamespaced.class, Item.itemRegistry, testItemIds, ITEM_IDS);
    }

    @After
    public void restoreGameItemIds() {
        ReflectionHelper.setPrivateValue(RegistryNamespaced.class, Item.itemRegistry, gameItemIds, ITEM_IDS);
    }

    private ItemStack stack(int meta, int size) {
        return new ItemStack(ore, size, meta);
    }

    private static NBTTagCompound saved(ExOreBacklog backlog) {
        NBTTagCompound tag = new NBTTagCompound();
        backlog.save(tag);
        return tag;
    }

    private static ExOreBacklog reload(ExOreBacklog backlog) {
        ExOreBacklog loaded = new ExOreBacklog();
        loaded.load(saved(backlog));
        return loaded;
    }

    /** 每格最多 64 个的输出总线。 */
    private static final class Bus {

        private final ItemStack[] slots;
        private final Map<Integer, Long> received = new HashMap<>();

        private Bus(int size) {
            slots = new ItemStack[size];
        }

        private int insert(ItemStack offered) {
            int before = offered.stackSize;
            for (int i = 0; i < slots.length && offered.stackSize > 0; i++) {
                if (slots[i] == null) slots[i] = offered.splitStack(0);
                if (slots[i].getItemDamage() != offered.getItemDamage()) continue;
                int moved = Math.min(64 - slots[i].stackSize, offered.stackSize);
                slots[i].stackSize += moved;
                offered.stackSize -= moved;
            }
            int accepted = before - offered.stackSize;
            if (accepted > 0) received.merge(offered.getItemDamage(), (long) accepted, Long::sum);
            return accepted;
        }

        private void empty() {
            for (int i = 0; i < slots.length; i++) slots[i] = null;
        }
    }

    /** EX I 用 LV 供电，批处理模式，一个 16 格的总线。一批的种类和数量都超过总线。 */
    @Test
    public void batchLargerThanTheBusArrivesCompleteAcrossReloads() {
        Random random = new Random(1);
        Map<Integer, Long> mined = new HashMap<>();
        ExOreBacklog backlog = new ExOreBacklog();
        ExMinerYield.distribute(
            ExMinerYield.amount(4, VoltageIndex.LV, VoltageIndex.LV),
            ExMinerCycle.BATCH_ROLLS,
            ExMinerYield.drawsPerRound(4),
            () -> stack(random.nextInt(75), 1),
            kept -> kept.getItemDamage() % 5 != 0,
            output -> {
                mined.merge(output.getItemDamage(), (long) output.stackSize, Long::sum);
                backlog.add(output);
            });
        long total = mined.values()
            .stream()
            .mapToLong(Long::longValue)
            .sum();
        assertEquals(total, backlog.total());

        Bus bus = new Bus(16);
        ExOreBacklog current = backlog;
        int attempts = 0;
        while (!current.isEmpty()) {
            assertTrue(current.drain(0, bus::insert));
            assertFalse("Full bus must refuse more", current.drain(0, bus::insert));
            bus.empty();
            current = reload(current);
            attempts++;
        }
        assertTrue(attempts > 1);
        assertEquals(mined, bus.received);
    }

    @Test
    public void amountsBeyondIntSurviveSavingAndAreOfferedInSlices() {
        ExOreBacklog backlog = new ExOreBacklog();
        ItemStack tagged = stack(3, Integer.MAX_VALUE);
        tagged.setTagCompound(new NBTTagCompound());
        tagged.getTagCompound()
            .setString("grade", "rich");
        for (int i = 0; i < 3; i++) backlog.add(tagged);
        backlog.add(stack(3, 5));
        long total = 3L * Integer.MAX_VALUE + 5;
        assertEquals(total, backlog.total());
        assertEquals(total, ExOreBacklog.savedTotal(saved(backlog)));

        ExOreBacklog loaded = reload(backlog);
        assertEquals(total, loaded.total());
        long[] received = new long[2];
        assertTrue(loaded.drain(0, offered -> {
            received[offered.hasTagCompound() ? 1 : 0] += offered.stackSize;
            return offered.stackSize;
        }));
        assertEquals(5, received[0]);
        assertEquals(3L * Integer.MAX_VALUE, received[1]);
        assertTrue(loaded.isEmpty());
        assertFalse(loaded.drain(0, offered -> { throw new AssertionError("Ore delivered twice"); }));
    }

    @Test
    public void emptyBacklogLeavesNoTagAndOldSavesLoadEmpty() {
        ExOreBacklog backlog = new ExOreBacklog();
        backlog.add(stack(1, 64));
        NBTTagCompound tag = saved(backlog);
        assertFalse(tag.hasNoTags());
        backlog.drain(0, offered -> offered.stackSize);
        backlog.save(tag);
        assertTrue(tag.hasNoTags());

        backlog.add(stack(1, 64));
        backlog.load(new NBTTagCompound());
        assertTrue(backlog.isEmpty());
        assertEquals(0, ExOreBacklog.savedTotal(null));
    }

    @Test
    public void blockedOreDoesNotHoldBackOthersAndIsRetriedLater() {
        ExOreBacklog backlog = new ExOreBacklog();
        backlog.add(stack(1, 100));
        backlog.add(stack(2, 100));
        assertTrue(backlog.isDue(0));
        assertTrue(backlog.drain(40, offered -> offered.getItemDamage() == 1 ? 0 : offered.stackSize));
        assertEquals(100, backlog.total());
        assertFalse(backlog.isDue(47));
        assertTrue(backlog.isDue(48));
        // 读档后计时从头开始，不能一直等到原来的时间。
        assertTrue(reload(backlog).isDue(0));
        assertFalse(backlog.drain(48, offered -> 0));
        assertEquals(100, backlog.total());
    }

    @Test
    public void unknownItemsAreSkippedWithoutLosingTheRest() {
        ExOreBacklog backlog = new ExOreBacklog();
        backlog.add(new ItemStack(new Item(), 10, 0));
        backlog.add(stack(2, 20));
        assertEquals(20, reload(backlog).total());
    }
}
