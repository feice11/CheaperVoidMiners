package com.jdz.vmd.api.recipe;

import net.minecraft.item.ItemStack;

import com.jdz.vmd.common.tileentities.DrillSelection;
import com.jdz.vmd.common.tileentities.IntegratedCircuitInputs;

import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMapBackend;
import gregtech.api.recipe.RecipeMapBackendPropertiesBuilder;
import gregtech.api.recipe.RecipeMapBuilder;

/**
 * 本模组的 NEI 配方表，只用于显示和输入总线过滤，机器不靠它匹配配方。
 * NEI 在 postInit 读取配方表，所以要提前调用 {@link #register()}。
 */
public final class VmdRecipeMaps {

    /** NEI 页面只放得下 3 × 3 个物品槽，更多的输出由 NEI 自动补上。 */
    public static final int MAX_ITEM_OUTPUTS = 9;

    /** GTNH 2.9.0 每个维度最多 5 种流体，留出余量给自定义配置。 */
    public static final int MAX_FLUID_OUTPUTS = 12;

    /** 虚空流体钻机和木质虚空流体泵，每个维度一条。 */
    public static final RecipeMap<RecipeMapBackend> voidFluidDrillerRecipes = RecipeMapBuilder
        .of("vmd.recipe.voidfluiddriller", VmdRecipeMaps::drillBackend)
        .maxIO(1, 0, 0, MAX_FLUID_OUTPUTS)
        .minInputs(1, 0)
        .frontend(VmdFrontend::new)
        .neiHandlerInfo(
            builder -> builder.setHeight(240)
                .setMultipleWidgetsAllowed(false))
        .build();

    /**
     * 木质虚空矿机，每条矿脉一条，含归入它的贫矿。
     * 不设置进度条，否则找不到贴图。
     */
    public static final RecipeMap<RecipeMapBackend> woodenMinerRecipes = RecipeMapBuilder.of("vmd.recipe.woodenminer")
        .maxIO(2, MAX_ITEM_OUTPUTS, 0, 0)
        .minInputs(1, 0)
        .frontend(VmdFrontend::new)
        .neiHandlerInfo(
            builder -> builder.setHeight(240)
                .setMultipleWidgetsAllowed(false))
        .build();

    /** 地表行星气体钻机，每种气体一条。 */
    public static final RecipeMap<RecipeMapBackend> surfaceGasSiphonRecipes = RecipeMapBuilder
        .of("vmd.recipe.surfacegassiphon", VmdRecipeMaps::drillBackend)
        .maxIO(2, 0, 0, 1)
        .minInputs(1, 0)
        .frontend(VmdFrontend::new)
        .neiHandlerInfo(
            builder -> builder.setHeight(240)
                .setMultipleWidgetsAllowed(false))
        .build();

    /** 让输入总线也接受钻头和编程电路。NEI 里不把钻头列为原料。 */
    private static RecipeMapBackend drillBackend(RecipeMapBackendPropertiesBuilder properties) {
        return new RecipeMapBackend(properties) {

            @Override
            public boolean containsInput(ItemStack item) {
                return IntegratedCircuitInputs.isIntegratedCircuit(item) || DrillSelection.isDrill(item)
                    || super.containsInput(item);
            }
        };
    }

    private VmdRecipeMaps() {}

    /** 空方法，调用它只是为了加载这个类。 */
    public static void register() {}
}
