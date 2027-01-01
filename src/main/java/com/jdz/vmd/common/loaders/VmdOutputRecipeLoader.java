package com.jdz.vmd.common.loaders;

import static gregtech.api.enums.GTValues.RA;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.jdz.vmd.api.recipe.VmdRecipeMaps;
import com.jdz.vmd.common.tileentities.GasSiphonPower;
import com.jdz.vmd.common.tileentities.MTESurfacePlanetaryGasSiphon;
import com.jdz.vmd.common.tileentities.MTEVoidMinerWooden;
import com.jdz.vmd.common.tileentities.PlanetaryGasTableHelper;
import com.jdz.vmd.common.tileentities.VoidFluidTableHelper;

import gregtech.api.enums.ItemList;
import gregtech.api.objects.GTUODimension;
import gregtech.api.objects.GTUOFluid;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMapBackend;
import gregtech.api.util.GTModHandler;
import gregtech.api.util.GTUtility;
import gtneioreplugin.plugin.block.ModBlocks;
import gtneioreplugin.util.DimensionHelper;
import gtnhintergalactic.recipe.GasSiphonRecipes;

/**
 * 注册本模组的 NEI 配方，在 GT 加载完后调用，此时地下流体表和矿脉表都已就绪。
 * 机器和 NEI 用同一份数据，编程电路的编号才能对上。
 */
public final class VmdOutputRecipeLoader {

    private static final Logger LOG = LogManager.getLogger("CheaperVoidMiners");

    /** 仅用于显示，不是实际产量。 */
    private static final int FLUID_DISPLAY_AMOUNT_MB = 1000;

    /** 木质机器只开采主世界。 */
    private static final String OVERWORLD_DIMENSION_ABBREVIATION = "Ow";

    private static boolean registered = false;
    private static boolean surfaceGasSiphonRegistered = false;

    private VmdOutputRecipeLoader() {}

    public static void register() {
        if (registered) return;
        registered = true;

        registerFluidDrillerRecipes();
        registerWoodenMinerRecipe();
    }

    /**
     * 地表行星气体钻机，每种气体一条，显示编程电路、采矿管道、基础产量、基础周期和不超频时的耗电。
     *
     * <p>
     * 气体数据由 gtnhintergalactic 在 postInit 填入，加载顺序没有保证。没有数据时先不注册，等 GT 加载完再调用一次。
     */
    public static void registerSurfaceGasSiphonRecipes() {
        if (surfaceGasSiphonRegistered) return;
        if (GasSiphonRecipes.RECIPES.isEmpty()) {
            LOG.warn(
                "GT5u planetary gas list not populated yet, Surface Planetary Gas Siphon NEI registration deferred to the GT-PostLoad fallback");
            return;
        }
        surfaceGasSiphonRegistered = true;

        final List<PlanetaryGasTableHelper.GasEntry> gasTable = PlanetaryGasTableHelper.getEntries();
        if (gasTable.isEmpty()) {
            // 建表时已经写过错误日志。
            LOG.error("Planetary gas table has no valid entries, Surface Planetary Gas Siphon NEI recipes skipped");
            return;
        }

        // 编号从 1 开始，与机器相同。
        for (int i = 0; i < gasTable.size(); i++) {
            final PlanetaryGasTableHelper.GasEntry gas = gasTable.get(i);
            final long baseOutputAmount = MTESurfacePlanetaryGasSiphon.calculateBaseOutputAmount(gas.fluid.amount);
            RA.stdBuilder()
                .itemInputs(
                    // 数量 0 表示不消耗。
                    ItemList.Circuit_Integrated.getWithDamage(0L, i + 1L),
                    // copyAmount 最多只能显示 64 个，所以用 copyAmountUnsafe。
                    GTUtility.copyAmountUnsafe(
                        gas.depth * MTESurfacePlanetaryGasSiphon.MINING_PIPES_PER_DEPTH,
                        getMiningPipeStack()))
                .fluidOutputs(new FluidStack(gas.fluid, (int) Math.min(baseOutputAmount, Integer.MAX_VALUE)))
                .duration(MTESurfacePlanetaryGasSiphon.BASE_PROCESS_TIME_TICKS)
                .eut(GasSiphonPower.drawEuPerTick(GasSiphonPower.baseEuPerTick(gas.depth, gas.planetTier)))
                .addTo(VmdRecipeMaps.surfaceGasSiphonRecipes);
        }

        LOG.info("Surface Planetary Gas Siphon NEI: {} gas recipes registered", gasTable.size());
    }

    /** 没有采矿管道时直接报错。 */
    private static ItemStack getMiningPipeStack() {
        final ItemStack pipe = GTModHandler.getIC2Item("miningPipe", 0);
        if (pipe == null) {
            throw new IllegalStateException("IC2 mining pipe item is missing, cannot register gas siphon NEI recipes");
        }
        return pipe;
    }

    /** 虚空流体钻机和木质虚空流体泵，每个维度一条，第 N 种流体对应编程电路 N。 */
    private static void registerFluidDrillerRecipes() {
        for (String dimAbbreviation : DimensionHelper.getAllDisplayedNames()) {
            final Block marker = ModBlocks.blocks.get(dimAbbreviation);
            if (marker == null) continue;

            final GTUODimension dimension = VoidFluidTableHelper.findDimensionByAbbr(dimAbbreviation);
            final List<GTUOFluid> candidates = VoidFluidTableHelper.getFluidCandidates(dimension);
            if (candidates.isEmpty()) continue;

            final FluidStack[] outputs = new FluidStack[candidates.size()];
            for (int i = 0; i < candidates.size(); i++) {
                outputs[i] = new FluidStack(
                    candidates.get(i)
                        .getFluid(),
                    FLUID_DISPLAY_AMOUNT_MB);
            }

            // 不设置概率，NEI 就不显示概率。
            RA.stdBuilder()
                .itemInputs(toMarkerStack(marker))
                .fluidOutputs(outputs)
                .duration(1)
                .eut(0)
                .addTo(VmdRecipeMaps.voidFluidDrillerRecipes);
        }
    }

    /** 木质虚空矿机，每条矿脉一条，编程电路与机器相同。 */
    private static void registerWoodenMinerRecipe() {
        final Block marker = ModBlocks.blocks.get(OVERWORLD_DIMENSION_ABBREVIATION);
        if (marker == null) {
            LOG.error("No GTNEI dimension display block for the Overworld, Wooden Void Miner NEI recipe skipped");
            return;
        }

        final MTEVoidMinerWooden.OverworldPools pools = MTEVoidMinerWooden.buildOverworldPools();

        for (int i = 0; i < pools.veins.size(); i++) {
            final MTEVoidMinerWooden.OreVein vein = pools.veins.get(i);
            addItemWeightedRecipe(
                VmdRecipeMaps.woodenMinerRecipes,
                new ItemStack[] { toMarkerStack(marker), ItemList.Circuit_Integrated.getWithDamage(1L, i + 1L) },
                toStacks(vein.drops),
                toWeights(vein.drops));
        }

        LOG.info(
            "Wooden Void Miner NEI: {} vein recipes registered, {} Overworld small ore pieces merged into veins, {} unmatched pieces kept in the poor ore pool and mixed pool",
            pools.veins.size(),
            pools.mergedSmallOrePieces,
            pools.unmatchedSmallOrePieces);
    }

    /** 按机器每次的产量显示。必须复制，不能改动机器正在用的物品。 */
    private static List<ItemStack> toStacks(List<MTEVoidMinerWooden.WeightedOre> entries) {
        final List<ItemStack> stacks = new ArrayList<>(entries.size());
        for (MTEVoidMinerWooden.WeightedOre entry : entries) {
            stacks.add(GTUtility.copyAmount(MTEVoidMinerWooden.OUTPUT_PER_CYCLE, entry.stack()));
        }
        return stacks;
    }

    private static List<Float> toWeights(List<MTEVoidMinerWooden.WeightedOre> entries) {
        final List<Float> weights = new ArrayList<>(entries.size());
        for (MTEVoidMinerWooden.WeightedOre entry : entries) {
            weights.add(entry.weight());
        }
        return weights;
    }

    /** 按权重换算成概率。总权重为 0 时平均分配。 */
    private static void addItemWeightedRecipe(RecipeMap<RecipeMapBackend> recipeMap, ItemStack[] inputs,
        List<ItemStack> stacks, List<Float> weights) {
        float totalWeight = 0;
        for (float weight : weights) {
            totalWeight += Math.max(0, weight);
        }

        // 概率从高到低，相同时按物品编号和元数据，与 GT 的虚空采矿场相同。
        final List<Integer> order = new ArrayList<>(stacks.size());
        for (int i = 0; i < stacks.size(); i++) {
            order.add(i);
        }
        order.sort(
            Comparator.<Integer, Float>comparing(index -> weights.get(index), Comparator.reverseOrder())
                .thenComparingInt(
                    index -> Item.getIdFromItem(
                        stacks.get(index)
                            .getItem()))
                .thenComparingInt(
                    index -> stacks.get(index)
                        .getItemDamage()));

        final ItemStack[] outputs = new ItemStack[order.size()];
        final int[] chances = new int[order.size()];
        for (int i = 0; i < order.size(); i++) {
            final int index = order.get(i);
            outputs[i] = stacks.get(index);
            chances[i] = toChance(weights.get(index), totalWeight, order.size());
        }

        RA.stdBuilder()
            .itemInputs(inputs)
            .itemOutputs(outputs)
            .outputChances(chances)
            .duration(1)
            .eut(0)
            .addTo(recipeMap);
    }

    /** 换算成 GT 的概率单位（0.01%），至少为 1。 */
    private static int toChance(float weight, float totalWeight, int entryCount) {
        if (totalWeight > 0) return Math.max(1, Math.round(10_000f * Math.max(0, weight) / totalWeight));
        return Math.max(1, Math.round(10_000f / entryCount));
    }

    /** 数量 0 表示不消耗。 */
    private static ItemStack toMarkerStack(Block marker) {
        final ItemStack markerStack = new ItemStack(marker);
        markerStack.stackSize = 0;
        return markerStack;
    }
}
