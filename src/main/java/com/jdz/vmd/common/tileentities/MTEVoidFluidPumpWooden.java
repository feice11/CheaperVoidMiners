package com.jdz.vmd.common.tileentities;

import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_WATER_PUMP;

import java.util.List;

import net.minecraft.util.StatCollector;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import com.jdz.vmd.api.recipe.VmdRecipeMaps;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.objects.GTUODimension;
import gregtech.api.objects.GTUOFluid;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.render.TextureFactory;

/**
 * 木质虚空流体泵，抽取主世界的地下流体，存在自己的储罐里。
 * 用编程电路选择流体，编号的顺序与 NEI 相同。没有电路或编号无效时不工作。
 */
// 显示名走语言文件。
@IMetaTileEntity.SkipGenerateName
public class MTEVoidFluidPumpWooden extends MTEVoidWoodenBase {

    private static boolean warnedNoOverworldTable = false;

    public MTEVoidFluidPumpWooden(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional, "", 1, 0);
    }

    public MTEVoidFluidPumpWooden(String aName, ITexture[][][] aTextures) {
        super(aName, new String[] { "" }, aTextures, 1, 0);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity iGregTechTileEntity) {
        return new MTEVoidFluidPumpWooden(this.mName, this.mTextures);
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return VmdRecipeMaps.voidFluidDrillerRecipes;
    }

    // ==== 储罐 ====

    @Override
    public boolean canTankBeFilled() {
        return false;
    }

    @Override
    public boolean canTankBeEmptied() {
        return true;
    }

    @Override
    public int getCapacity() {
        return TANK_CAPACITY_MB;
    }

    @Override
    protected int getFluidOutputSlotCount() {
        return 1;
    }

    // ==== 生产 ====

    @Override
    public int checkRecipe() {
        final GTUODimension overworld = VoidFluidTableHelper.getOverworldDimension();
        final List<GTUOFluid> candidates = VoidFluidTableHelper.getFluidCandidates(overworld);
        if (candidates.isEmpty()) {
            if (!warnedNoOverworldTable) {
                warnedNoOverworldTable = true;
                log().warn("Underground fluid table has no usable Overworld entry, Wooden Void Fluid Pump idles");
            }
            return DID_NOT_FIND_RECIPE;
        }

        final int config = readCircuitConfig();
        if (config < 1 || config > candidates.size()) return DID_NOT_FIND_RECIPE;
        final Fluid fluid = candidates.get(config - 1)
            .getFluid();
        if (fluid == null) return DID_NOT_FIND_RECIPE;

        final FluidStack output = new FluidStack(fluid, PRODUCTION_AMOUNT_MB);
        // 储罐已满，或还有另一种流体。
        if (!canOutput(output)) return DID_NOT_FIND_RECIPE;

        mOutputFluid = output;
        mMaxProgresstime = getProductionCycleTicks();
        return FOUND_AND_SUCCESSFULLY_USED_RECIPE;
    }

    @Override
    protected ITexture getFrontOverlay() {
        return TextureFactory.builder()
            .addIcon(OVERLAY_FRONT_WATER_PUMP)
            .extFacing()
            .build();
    }

    // ==== 提示 ====

    @Override
    public String[] getDescription() {
        return new String[] { StatCollector.translateToLocal("vmd.pump.desc.1"),
            StatCollector.translateToLocal("vmd.pump.desc.2"), StatCollector.translateToLocal("vmd.pump.desc.3"),
            StatCollector.translateToLocal("vmd.pump.desc.4"), StatCollector.translateToLocal("vmd.pump.desc.5"),
            StatCollector.translateToLocalFormatted("vmd.pump.desc.selection", describeCurrentSelection()) };
    }

    private String describeCurrentSelection() {
        final int config = readCircuitConfig();
        if (config < 1) return StatCollector.translateToLocal("vmd.pump.selection.no_circuit");
        final List<GTUOFluid> candidates = VoidFluidTableHelper
            .getFluidCandidates(VoidFluidTableHelper.getOverworldDimension());
        if (config <= candidates.size()) {
            final Fluid fluid = candidates.get(config - 1)
                .getFluid();
            if (fluid != null) return StatCollector.translateToLocal(fluid.getUnlocalizedName());
        }
        return StatCollector.translateToLocal("vmd.pump.selection.invalid");
    }
}
