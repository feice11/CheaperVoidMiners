package com.jdz.vmd.common.tileentities;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;

import net.minecraftforge.fluids.FluidStack;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import gtnhintergalactic.recipe.GasSiphonRecipes;

/**
 * 气体钻机能抽取的全部气体，数据来自 {@link GasSiphonRecipes#RECIPES}，机器和 NEI 共用。
 * 依次按行星等级、行星编号和深度排序，编程电路 N 对应第 N 项。
 */
public final class PlanetaryGasTableHelper {

    private static final Logger LOG = LogManager.getLogger("CheaperVoidMiners");

    /** 一种气体。 */
    public static final class GasEntry {

        /** 流体和原版产量，只读。 */
        public final FluidStack fluid;
        /** 行星等级：木星 3，土星和天王星 5，海王星 6。 */
        public final int planetTier;
        /** 深度 1 至 4，决定采矿管道数量和原版耗电。 */
        public final int depth;
        /** 行星编号，如 "planet.jupiter"。 */
        public final String planetKey;

        GasEntry(FluidStack fluid, int planetTier, int depth, String planetKey) {
            this.fluid = fluid;
            this.planetTier = planetTier;
            this.depth = depth;
            this.planetKey = planetKey;
        }
    }

    /** null 表示还没有数据。 */
    private static volatile List<GasEntry> cachedEntries;

    private PlanetaryGasTableHelper() {}

    /** 返回气体表，请勿修改。gtnhintergalactic 在 postInit 才填入数据，在此之前返回空表，下次再重试。 */
    public static List<GasEntry> getEntries() {
        List<GasEntry> entries = cachedEntries;
        if (entries == null) {
            synchronized (PlanetaryGasTableHelper.class) {
                entries = cachedEntries;
                if (entries == null) {
                    entries = buildEntries();
                    if (!entries.isEmpty()) {
                        cachedEntries = entries;
                    }
                }
            }
        }
        return entries;
    }

    private static List<GasEntry> buildEntries() {
        final Map<String, GasSiphonRecipes.GasSiphonRecipe> recipes = GasSiphonRecipes.RECIPES;
        if (recipes.isEmpty()) {
            LOG.error(
                "GT5u planetary gas recipe list (gtnhintergalactic GasSiphonRecipes.RECIPES) is empty, Surface Planetary Gas Siphon is unusable");
            return new ArrayList<>();
        }

        final List<Map.Entry<String, GasSiphonRecipes.GasSiphonRecipe>> planets = new ArrayList<>(recipes.entrySet());
        // HashMap 的顺序不固定，必须排序，否则编号会变。
        planets.sort(
            Comparator.<Map.Entry<String, GasSiphonRecipes.GasSiphonRecipe>, Integer>comparing(e -> e.getValue().tier)
                .thenComparing(Entry::getKey));

        final List<GasEntry> entries = new ArrayList<>();
        for (Map.Entry<String, GasSiphonRecipes.GasSiphonRecipe> planet : planets) {
            final GasSiphonRecipes.GasSiphonRecipe recipe = planet.getValue();
            final List<Integer> depths = new ArrayList<>(recipe.depths.keySet());
            depths.sort(Comparator.naturalOrder());
            for (int depth : depths) {
                final FluidStack fluid = recipe.depths.get(depth);
                if (fluid == null || fluid.getFluid() == null || fluid.amount <= 0) {
                    LOG.error(
                        "Invalid gas entry in GT5u GasSiphonRecipes (planet={}, tier={}, depth={}), entry skipped",
                        planet.getKey(),
                        recipe.tier,
                        depth);
                    continue;
                }
                // 复制一份，不改动 GT 的配方。
                entries.add(new GasEntry(new FluidStack(fluid, fluid.amount), recipe.tier, depth, planet.getKey()));
            }
        }

        if (entries.isEmpty()) {
            LOG.error(
                "GT5u planetary gas recipe list contained no valid entries, Surface Planetary Gas Siphon is unusable");
        }
        return entries;
    }
}
