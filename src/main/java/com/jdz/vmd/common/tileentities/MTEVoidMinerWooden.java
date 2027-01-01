package com.jdz.vmd.common.tileentities;

import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_ORE_DRILL;
import static gregtech.api.objects.XSTR.XSTR_INSTANCE;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import com.github.bsideup.jabel.Desugar;
import com.jdz.vmd.api.recipe.VmdRecipeMaps;

import galacticgreg.api.enums.DimensionDef;
import gregtech.api.enums.StoneType;
import gregtech.api.interfaces.IOreMaterial;
import gregtech.api.interfaces.IStoneType;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.render.TextureFactory;
import gregtech.api.util.GTUtility;
import gregtech.common.WorldgenGTOreLayer;
import gregtech.common.WorldgenGTOreSmallPieces;
import gtneioreplugin.util.DimensionHelper;

/**
 * 木质虚空矿机，按主世界的矿脉表随机产出矿石，规则与 {@code VoidMinerUtility#generateDropMaps} 相同。
 * 编程电路 1 至 N 选择矿脉（含它的贫矿），N + 1 只出贫矿，0 或没有电路时全部混合，更大的编号不工作。
 */
// 显示名走语言文件。这个注解不会继承，每个类都要写。
@IMetaTileEntity.SkipGenerateName
public class MTEVoidMinerWooden extends MTEVoidWoodenBase {

    public static final int MINER_PRODUCTION_CYCLE_TICKS = 100;

    /** 每次产出的数量，正好占满一个输出槽。NEI 也用它显示。 */
    public static final int OUTPUT_PER_CYCLE = 64;

    private static final String OVERWORLD_DIM_NAME = DimensionDef.DimNames.OW;

    /** 矿脉的间生和散生矿石权重为 1/8，与虚空采矿场相同。 */
    private static final float SPORADIC_WEIGHT_DIVISOR = 8.0f;

    @Desugar
    public record WeightedOre(ItemStack stack, float weight) {}

    /** 一条矿脉和它能产出的矿石。 */
    public static final class OreVein {

        public final String name;
        /** 矿脉的四种材料，用来给贫矿找到所属的矿脉。 */
        public final List<IOreMaterial> materials = new ArrayList<>();
        public final List<WeightedOre> drops = new ArrayList<>();

        public OreVein(String name) {
            this.name = name;
        }
    }

    /** 主世界的三组矿石，机器和 NEI 共用。 */
    public static final class OverworldPools {

        public final List<OreVein> veins;
        public final List<WeightedOre> smallOres;
        public final List<WeightedOre> mixed;
        /** 归入矿脉的贫矿种数，仅用于日志。 */
        public final int mergedSmallOrePieces;
        /** 没有对应矿脉的贫矿种数，仅用于日志。 */
        public final int unmatchedSmallOrePieces;

        OverworldPools(List<OreVein> veins, List<WeightedOre> smallOres, List<WeightedOre> mixed,
            int mergedSmallOrePieces, int unmatchedSmallOrePieces) {
            this.veins = veins;
            this.smallOres = smallOres;
            this.mixed = mixed;
            this.mergedSmallOrePieces = mergedSmallOrePieces;
            this.unmatchedSmallOrePieces = unmatchedSmallOrePieces;
        }
    }

    private static boolean warnedEmptyOverworldPools = false;

    // 首次使用时建立，客户端的提示也要用到。
    private boolean poolsBuilt = false;
    private List<OreVein> veinPool = new ArrayList<>();
    private List<WeightedOre> smallOrePool = new ArrayList<>();
    private List<WeightedOre> mixedPool = new ArrayList<>();

    public MTEVoidMinerWooden(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional, "", 1, OUTPUT_SLOT_COUNT);
    }

    public MTEVoidMinerWooden(String aName, ITexture[][][] aTextures) {
        super(aName, new String[] { "" }, aTextures, 1, OUTPUT_SLOT_COUNT);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity iGregTechTileEntity) {
        return new MTEVoidMinerWooden(this.mName, this.mTextures);
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return VmdRecipeMaps.woodenMinerRecipes;
    }

    @Override
    protected int getProductionCycleTicks() {
        return MINER_PRODUCTION_CYCLE_TICKS;
    }

    // ==== 生产 ====

    @Override
    public int checkRecipe() {
        if (!poolsBuilt) buildOrePools();
        if (mixedPool.isEmpty()) {
            if (!warnedEmptyOverworldPools) {
                warnedEmptyOverworldPools = true;
                log().warn("Overworld ore vein and small ore tables are empty, Wooden Void Miner idles");
            }
            return DID_NOT_FIND_RECIPE;
        }

        final int config = readCircuitConfig();
        final List<WeightedOre> pool;
        if (config == 0) {
            pool = mixedPool;
        } else if (config <= veinPool.size()) {
            pool = veinPool.get(config - 1).drops;
        } else if (config == veinPool.size() + 1) {
            pool = smallOrePool;
        } else {
            return DID_NOT_FIND_RECIPE;
        }
        if (pool.isEmpty()) return DID_NOT_FIND_RECIPE;

        final ItemStack output = GTUtility.copyAmount(OUTPUT_PER_CYCLE, weightedPick(pool).stack());
        // 一次产出 64 个，需要一个空的输出槽，没有就等待。
        if (!hasRoomFor(output)) return DID_NOT_FIND_RECIPE;
        if (!tryStoreOutput(output)) return DID_NOT_FIND_RECIPE;

        mMaxProgresstime = getProductionCycleTicks();
        return FOUND_AND_SUCCESSFULLY_USED_RECIPE;
    }

    /** 按权重随机选一种。 */
    private WeightedOre weightedPick(List<WeightedOre> pool) {
        float total = 0;
        for (WeightedOre entry : pool) {
            total += Math.max(0, entry.weight());
        }
        if (total <= 0) return pool.get(XSTR_INSTANCE.nextInt(pool.size()));

        float roll = XSTR_INSTANCE.nextFloat() * total;
        for (WeightedOre entry : pool) {
            roll -= Math.max(0, entry.weight());
            if (roll < 0) return entry;
        }
        return pool.get(pool.size() - 1);
    }

    // ==== 建立矿石表 ====

    private void buildOrePools() {
        poolsBuilt = true;
        final OverworldPools pools = buildOverworldPools();
        this.veinPool = pools.veins;
        this.smallOrePool = pools.smallOres;
        this.mixedPool = pools.mixed;
    }

    /**
     * 从 GT 的世界生成表建立主世界的矿石表，NEI 也用它。
     * 每种贫矿只归入第一条材料相同的矿脉，所以混合时不会重复计算。
     */
    public static OverworldPools buildOverworldPools() {
        final List<StoneType> stones = DimensionHelper.getStoneTypes(OVERWORLD_DIM_NAME);

        // sList 的顺序固定，编号也就固定。
        final List<OreVein> veins = new ArrayList<>();
        for (WorldgenGTOreLayer layer : WorldgenGTOreLayer.sList) {
            if (!layer.mEnabled) continue;
            if (!layer.getAllowedDimensions()
                .contains(OVERWORLD_DIM_NAME)) continue;

            final OreVein vein = new OreVein(layer.mWorldGenName);
            addMaterialDrops(vein, layer.mPrimary, stones, layer.mWeight);
            addMaterialDrops(vein, layer.mSecondary, stones, layer.mWeight);
            addMaterialDrops(vein, layer.mSporadic, stones, layer.mWeight / SPORADIC_WEIGHT_DIVISOR);
            addMaterialDrops(vein, layer.mBetween, stones, layer.mWeight / SPORADIC_WEIGHT_DIVISOR);
            if (vein.drops.isEmpty()) continue;
            veins.add(vein);
        }

        final List<WeightedOre> smallOres = new ArrayList<>();
        final List<WeightedOre> unmatchedSmallOres = new ArrayList<>();
        final int[] mergedPieces = { 0 };
        final int[] unmatchedPieces = { 0 };

        for (WorldgenGTOreSmallPieces piece : WorldgenGTOreSmallPieces.sList) {
            if (!piece.mEnabled) continue;
            if (!piece.getAllowedDimensions()
                .contains(OVERWORLD_DIM_NAME)) continue;

            final IOreMaterial material = piece.getMaterial();
            if (material == null) continue;

            final OreVein vein = firstVeinWithMaterial(veins, material);
            if (vein != null) mergedPieces[0]++;
            else unmatchedPieces[0]++;

            VoidOreTableHelper.forEachSmallOreDrop(piece, stones, (stack, weight) -> {
                final WeightedOre drop = new WeightedOre(stack, weight);
                smallOres.add(drop);
                if (vein != null) {
                    vein.drops.add(drop);
                } else {
                    unmatchedSmallOres.add(drop);
                }
            });
        }

        // 矿脉的矿石已经包含归入的贫矿，再加上没有归入的。
        final List<WeightedOre> mixed = new ArrayList<>();
        for (OreVein vein : veins) {
            mixed.addAll(vein.drops);
        }
        mixed.addAll(unmatchedSmallOres);

        return new OverworldPools(veins, smallOres, mixed, mergedPieces[0], unmatchedPieces[0]);
    }

    /** 第一条含有该材料的矿脉，没有时为 null。 */
    private static OreVein firstVeinWithMaterial(List<OreVein> veins, IOreMaterial material) {
        for (OreVein vein : veins) {
            for (IOreMaterial veinMaterial : vein.materials) {
                if (isSameOreMaterial(veinMaterial, material)) return vein;
            }
        }
        return null;
    }

    /** 同一种材料在 GT 和 BartWorks 里可能是两个对象，所以再比较内部名称。 */
    private static boolean isSameOreMaterial(IOreMaterial left, IOreMaterial right) {
        if (left == null || right == null) return false;
        if (left == right) return true;
        final String leftName = left.getInternalName();
        return leftName != null && leftName.equals(right.getInternalName());
    }

    private static void addMaterialDrops(OreVein vein, IOreMaterial material, List<StoneType> stones, float weight) {
        if (material == null) return;
        if (!vein.materials.contains(material)) vein.materials.add(material);
        for (IStoneType stone : stones) {
            final ItemStack stack = VoidOreTableHelper.resolveOreStack(material, stone, false);
            if (stack == null) {
                // 与 VoidMinerUtility 相同，遇到没有对应矿石的石头就停止。
                break;
            }
            if (VoidOreTableHelper.isVoidMinerBlacklisted(stack)) continue;
            vein.drops.add(new WeightedOre(stack, weight));
        }
    }

    // ==== 贴图 ====

    @Override
    protected ITexture getFrontOverlay() {
        return TextureFactory.builder()
            .addIcon(OVERLAY_FRONT_ORE_DRILL)
            .extFacing()
            .build();
    }

    // ==== 提示 ====

    @Override
    public String[] getDescription() {
        return new String[] { StatCollector.translateToLocal("vmd.miner.desc.1"),
            StatCollector.translateToLocal("vmd.miner.desc.2"), StatCollector.translateToLocal("vmd.miner.desc.3"),
            StatCollector.translateToLocal("vmd.miner.desc.4"), StatCollector.translateToLocal("vmd.miner.desc.5"),
            StatCollector.translateToLocalFormatted("vmd.miner.desc.selection", describeCurrentSelection()) };
    }

    protected String describeCurrentSelection() {
        if (!poolsBuilt) buildOrePools();

        final int config = readCircuitConfig();
        if (config >= 1 && config <= veinPool.size()) {
            return veinPool.get(config - 1).name;
        }
        if (config == veinPool.size() + 1) {
            return StatCollector.translateToLocal("vmd.miner.selection.poor");
        }
        if (config == 0) {
            return StatCollector.translateToLocal("vmd.miner.selection.mixed");
        }
        return StatCollector.translateToLocal("vmd.miner.selection.invalid");
    }
}
