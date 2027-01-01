package com.jdz.vmd.common.loaders;

import static gregtech.api.enums.GTValues.RA;
import static gregtech.api.recipe.RecipeMaps.assemblerRecipes;

import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.jdz.vmd.common.tileentities.DrillSelection;

import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.Mods;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.enums.TierEU;
import gregtech.api.util.GTModHandler;
import gregtech.api.util.GTOreDictUnificator;

public class RecipeLoader {

    private static final Logger LOG = LogManager.getLogger("CheaperVoidMiners");

    public static void run() {
        registerVoidMinerConversionRecipes();
        registerDrillerAssemblerRecipes();
        registerSurfaceGasSiphonAssemblerRecipe();
        registerWoodenPumpCraftingRecipe();
        registerWoodenMinerCraftingRecipe();
    }

    /** 虚空矿机 EX 的合成，用 LV 基础采矿机、HV 进阶采矿机和采矿场换取。 */
    private static void registerVoidMinerConversionRecipes() {
        addVoidMinerConversionRecipe(ItemRegistry.VoidMinerEX1, ItemList.Machine_LV_Miner);
        addVoidMinerConversionRecipe(ItemRegistry.VoidMinerEX2, ItemList.Machine_HV_Miner);
        addVoidMinerConversionRecipe(ItemRegistry.VoidMinerEX3, ItemList.OreDrill1);
    }

    private static void addVoidMinerConversionRecipe(ItemStack output, ItemList inputMachine) {
        final ItemStack inputStack = inputMachine.get(1);
        if (inputStack == null) {
            LOG.error(
                "Cannot register shapeless conversion recipe for {}: a required GT item stack is missing (input={})",
                output.getDisplayName(),
                inputMachine.name());
            return;
        }
        GTModHandler.addShapelessCraftingRecipe(output, new Object[] { inputStack });
    }

    /** 虚空流体钻机的组装机配方，编程电路 12。 */
    private static void registerDrillerAssemblerRecipes() {
        validateDrillHeads();

        addDrillerAssemblerRecipe(
            ItemRegistry.VoidFluidDrillerIron,
            ItemList.Casing_ULV,
            Materials.Iron,
            4,
            ItemList.Super_Tank_LV,
            ItemList.Electric_Pump_LV,
            Materials.Iron,
            TierEU.RECIPE_LV,
            100);
        addDrillerAssemblerRecipe(
            ItemRegistry.VoidFluidDrillerSteel,
            ItemList.Casing_SolidSteel,
            Materials.Steel,
            4,
            ItemList.Super_Tank_MV,
            ItemList.Electric_Pump_MV,
            Materials.Steel,
            TierEU.RECIPE_MV,
            200);
        addDrillerAssemblerRecipe(
            ItemRegistry.VoidFluidDrillerTitanium,
            ItemList.Casing_StableTitanium,
            Materials.Titanium,
            4,
            ItemList.Super_Tank_HV,
            ItemList.Electric_Pump_HV,
            Materials.Titanium,
            TierEU.RECIPE_HV,
            400);
        addDrillerAssemblerRecipe(
            ItemRegistry.VoidFluidDrillerNaquadah,
            // 没有硅岩机械方块。
            ItemList.Casing_RobustTungstenSteel,
            Materials.Naquadah,
            8,
            ItemList.Super_Tank_IV,
            ItemList.Electric_Pump_LuV,
            Materials.Naquadah,
            TierEU.RECIPE_LuV,
            800);
        addDrillerAssemblerRecipe(
            ItemRegistry.VoidFluidDrillerInfinity,
            // 没有无尽机械方块。
            ItemList.Casing_MiningNeutronium,
            Materials.Infinity,
            8,
            ItemList.Super_Tank_IV,
            ItemList.Electric_Pump_UV,
            Materials.Infinity,
            TierEU.RECIPE_UV,
            1600);
    }

    /** 提前检查钻头是否存在，缺少时写日志。 */
    private static void validateDrillHeads() {
        for (Materials material : DrillSelection.DRILL_MATERIALS) {
            if (GTOreDictUnificator.get(OrePrefixes.toolHeadDrill, material, 1) == null) {
                LOG.error(
                    "OrePrefixes.toolHeadDrill stack for material {} is missing, Void Fluid Driller recipes may be broken",
                    material.mName);
            }
        }
    }

    /** 地表行星气体钻机的组装机配方，编程电路 1。 */
    private static void registerSurfaceGasSiphonAssemblerRecipe() {
        final ItemStack casingStack = ItemList.Casing_RobustTungstenSteel.get(8);
        final ItemStack frameStack = GTOreDictUnificator.get(OrePrefixes.frameGt, Materials.TungstenSteel, 8);
        final ItemStack tankStack = ItemList.Super_Tank_IV.get(1);
        final ItemStack pumpStack = ItemList.Electric_Pump_LuV.get(1);
        final ItemStack drillStack = GTOreDictUnificator.get(OrePrefixes.toolHeadDrill, Materials.Naquadah, 1);
        final ItemStack vanillaSiphonStack = ItemList.PlanetarySiphon.get(1);
        final ItemStack drillerStack = ItemRegistry.VoidFluidDrillerNaquadah;
        // 数量 0 表示不消耗。
        final ItemStack circuitStack = ItemList.Circuit_Integrated.getWithDamage(0L, 1L);

        if (casingStack == null || frameStack == null
            || tankStack == null
            || pumpStack == null
            || drillStack == null
            || vanillaSiphonStack == null
            || drillerStack == null
            || circuitStack == null) {
            LOG.error(
                "Cannot register assembler recipe for {}: a required item stack is missing (casing={}, frame={}, tank={}, pump={}, drill={}, vanillaSiphon={}, driller={}, circuit={})",
                ItemRegistry.SurfacePlanetaryGasSiphon.getDisplayName(),
                casingStack != null,
                frameStack != null,
                tankStack != null,
                pumpStack != null,
                drillStack != null,
                vanillaSiphonStack != null,
                drillerStack != null,
                circuitStack != null);
            return;
        }

        RA.stdBuilder()
            .itemInputs(
                casingStack,
                frameStack,
                tankStack,
                pumpStack,
                drillStack,
                vanillaSiphonStack,
                drillerStack,
                circuitStack)
            .itemOutputs(ItemRegistry.SurfacePlanetaryGasSiphon)
            .duration(1600)
            .eut(TierEU.RECIPE_UV)
            .addTo(assemblerRecipes);
    }

    private static void addDrillerAssemblerRecipe(ItemStack output, ItemList casing, Materials frameMaterial,
        int frameCount, ItemList superTank, ItemList pump, Materials drillMaterial, long euTier, int durationTicks) {
        final ItemStack casingStack = casing.get(4);
        final ItemStack frameStack = GTOreDictUnificator.get(OrePrefixes.frameGt, frameMaterial, frameCount);
        final ItemStack tankStack = superTank.get(1);
        final ItemStack pumpStack = pump.get(1);
        final ItemStack drillStack = GTOreDictUnificator.get(OrePrefixes.toolHeadDrill, drillMaterial, 1);
        // 数量 0 表示不消耗。
        final ItemStack circuitStack = ItemList.Circuit_Integrated.getWithDamage(0L, 12L);

        if (casingStack == null || frameStack == null
            || tankStack == null
            || pumpStack == null
            || drillStack == null
            || circuitStack == null) {
            LOG.error(
                "Cannot register assembler recipe for {}: a required GT item stack is missing (casing={}, frame={}, tank={}, pump={}, drill={}, circuit={})",
                output.getDisplayName(),
                casingStack != null,
                frameStack != null,
                tankStack != null,
                pumpStack != null,
                drillStack != null,
                circuitStack != null);
            return;
        }

        RA.stdBuilder()
            .itemInputs(casingStack, frameStack, tankStack, pumpStack, drillStack, circuitStack)
            .itemOutputs(output)
            .duration(durationTicks)
            .eut(euTier)
            .addTo(assemblerRecipes);
    }

    /** 木质虚空流体泵的合成。烧制粘土桶来自 Iguana Tweaks，没有安装时跳过。 */
    private static void registerWoodenPumpCraftingRecipe() {
        final ItemStack clayBucket = getFiredClayBucket();
        if (clayBucket == null) {
            LOG.error("Iguana Tweaks fired clay bucket not found, Wooden Void Fluid Pump crafting recipe skipped");
            return;
        }

        GTModHandler.addCraftingRecipe(
            ItemRegistry.VoidFluidPumpWooden,
            GTModHandler.RecipeBits.BUFFERED | GTModHandler.RecipeBits.DO_NOT_CHECK_FOR_COLLISIONS,
            new Object[] { "LPL", "LBL", "LLL", 'L', OrePrefixes.log.get(Materials.Wood), 'P',
                OrePrefixes.pipeMedium.get(Materials.Bronze), 'B', clayBucket });
    }

    /** 木质虚空矿机的合成。 */
    private static void registerWoodenMinerCraftingRecipe() {
        GTModHandler.addCraftingRecipe(
            ItemRegistry.VoidMinerWooden,
            GTModHandler.RecipeBits.BUFFERED | GTModHandler.RecipeBits.DO_NOT_CHECK_FOR_COLLISIONS,
            new Object[] { "LFL", "LSL", "LFL", 'L', OrePrefixes.log.get(Materials.Wood), 'F',
                new ItemStack(Items.flint, 1, 32767), 'S', "stickWood" });
    }

    private static ItemStack getFiredClayBucket() {
        if (!Mods.IguanaTweaksTinkerConstruct.isModLoaded()) return null;
        return GTModHandler.getModItem(Mods.IguanaTweaksTinkerConstruct.ID, "clayBucketFired", 1L, 0);
    }
}
