package com.jdz.vmd;

import org.apache.logging.log4j.Level;

import com.jdz.vmd.api.recipe.VmdRecipeMaps;
import com.jdz.vmd.common.loaders.ItemRegistry;
import com.jdz.vmd.common.loaders.RecipeLoader;
import com.jdz.vmd.common.loaders.VmdOutputRecipeLoader;

import cpw.mods.fml.common.FMLLog;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import gregtech.api.GregTechAPI;

public class CommonProxy {

    public void init(FMLInitializationEvent event) {
        ItemRegistry.run();
        // NEI 可能在 postInit 就读取配方表，要先加载。
        VmdRecipeMaps.register();
        // 等 GT 的矿脉表和石头类型准备好再注册。不能推迟到 loadComplete，那时加载类会崩溃。
        GregTechAPI.sAfterGTPostload.add(this::registerVmdOutputRecipes);
    }

    public void postInit(FMLPostInitializationEvent event) {
        RecipeLoader.run();
        // 气体数据由 gtnhintergalactic 在 postInit 填入。还没填好时不注册，等 GT 加载完再试一次。
        VmdOutputRecipeLoader.registerSurfaceGasSiphonRecipes();
    }

    /** GT 加载完后调用。 */
    private void registerVmdOutputRecipes() {
        FMLLog.log("CheaperVoidMiners", Level.INFO, "GT-PostLoad: registering NEI output recipes");
        VmdOutputRecipeLoader.register();
        VmdOutputRecipeLoader.registerSurfaceGasSiphonRecipes();
        FMLLog.log("CheaperVoidMiners", Level.INFO, "GT-PostLoad: NEI output recipes registered");
    }
}
