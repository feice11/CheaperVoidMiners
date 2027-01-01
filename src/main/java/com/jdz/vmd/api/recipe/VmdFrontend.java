package com.jdz.vmd.api.recipe;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.ParametersAreNonnullByDefault;

import com.gtnewhorizons.modularui.api.math.Pos2d;

import gregtech.api.recipe.BasicUIPropertiesBuilder;
import gregtech.api.recipe.NEIRecipePropertiesBuilder;
import gregtech.api.recipe.RecipeMapFrontend;
import gregtech.api.util.MethodsReturnNonnullByDefault;

/**
 * NEI 的流体输出布局。GT 默认排成一行，超过 3 个就会超出页面，这里改为每行 3 个、向上换行。
 * 物品输出沿用 GT 的布局。
 */
@ParametersAreNonnullByDefault
@MethodsReturnNonnullByDefault
public class VmdFrontend extends RecipeMapFrontend {

    /** 第 4 列会超出 NEI 页面。 */
    private static final int GRID_COLUMNS = 3;

    /** 与 GT 默认的起点相同。 */
    private static final int FLUID_BASE_X = 106;

    /** 与 GT 默认的起点相同，从这里向上换行。 */
    private static final int FLUID_BASE_Y = 62;

    /** 槽位尺寸，含边框。 */
    private static final int SLOT_STRIDE = 18;

    public VmdFrontend(BasicUIPropertiesBuilder uiPropertiesBuilder, NEIRecipePropertiesBuilder neiPropertiesBuilder) {
        super(uiPropertiesBuilder, neiPropertiesBuilder);
    }

    @Override
    public List<Pos2d> getFluidOutputPositions(int fluidOutputCount) {
        return getUpwardGridPositions(fluidOutputCount);
    }

    /** 从左到右，排满一行再向上一行。 */
    private static List<Pos2d> getUpwardGridPositions(int outputCount) {
        List<Pos2d> results = new ArrayList<>();
        for (int i = 1; i < outputCount + 1; i++) {
            int x = FLUID_BASE_X + ((i - 1) % GRID_COLUMNS) * SLOT_STRIDE;
            int y = FLUID_BASE_Y - ((i - 1) / GRID_COLUMNS) * SLOT_STRIDE;
            results.add(new Pos2d(x, y));
        }
        return results;
    }
}
