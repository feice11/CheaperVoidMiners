package com.jdz.vmd.common.tileentities;

import java.util.Arrays;
import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import bartworks.common.configs.Configuration;
import cpw.mods.fml.common.registry.GameRegistry;
import galacticgreg.api.ModDimensionDef;
import galacticgreg.api.enums.DimensionDef;
import gregtech.api.enums.StoneType;
import gregtech.api.interfaces.IOreMaterial;
import gregtech.api.interfaces.IStoneType;
import gregtech.common.WorldgenGTOreSmallPieces;
import gregtech.common.ores.OreInfo;
import gregtech.common.ores.OreManager;
import gtneioreplugin.util.DimensionHelper;

/** 读取 GT 的贫矿生成表，木质虚空矿机和 {@link ExMinerTables} 共用。 */
public final class VoidOreTableHelper {

    private static final Logger LOG = LogManager.getLogger("CheaperVoidMiners");

    private VoidOreTableHelper() {}

    @FunctionalInterface
    public interface SmallOreDropConsumer {

        void acceptSmallOreDrop(ItemStack stack, float weight);
    }

    /** 某种材料在某种石头里的矿石，small 为 true 时取贫矿。没有时为 null。 */
    @Nullable
    public static ItemStack resolveOreStack(IOreMaterial material, IStoneType stone, boolean small) {
        try (OreInfo<IOreMaterial> info = OreInfo.getNewInfo()) {
            info.material = material;
            info.stoneType = stone;
            info.isSmall = small;
            final ItemStack stack = OreManager.getStack(info, 1);
            if (stack == null) {
                LOG.warn("Could not resolve ore stack for {} on stone {}", material, stone);
            }
            return stack;
        }
    }

    /** 是否在 GT 的虚空采矿场黑名单中。 */
    public static boolean isVoidMinerBlacklisted(ItemStack stack) {
        final String identifier = String.format(
            "%s:%d",
            GameRegistry.findUniqueIdentifierFor(Block.getBlockFromItem(stack.getItem()))
                .toString(),
            stack.getItemDamage());
        return Arrays.asList(Configuration.multiblocks.voidMinerBlacklist)
            .contains(identifier);
    }

    /**
     * 列出一种贫矿在各种石头里的物品，权重为生成数量。
     * 与 {@code VoidMinerUtility.DropMap#addDrop} 相同，遇到没有对应矿石的石头就停止。
     */
    public static void forEachSmallOreDrop(WorldgenGTOreSmallPieces piece, List<StoneType> stones,
        SmallOreDropConsumer consumer) {
        final IOreMaterial material = piece.getMaterial();
        if (material == null) return;
        for (IStoneType stone : stones) {
            final ItemStack stack = resolveOreStack(material, stone, true);
            if (stack == null) {
                break;
            }
            if (isVoidMinerBlacklisted(stack)) continue;
            consumer.acceptSmallOreDrop(stack, piece.mAmount);
        }
    }

    /** 列出该维度的全部贫矿，由 EX 加进自己的矿表。不能写入 GT 的共用矿表，否则其他虚空采矿场也会产出贫矿。 */
    public static void forEachPoorOre(String dimension, SmallOreDropConsumer consumer) {
        // 与 GT 的 generateDropMaps 相同：GT 不认识的维度照常列出，不允许虚空采矿的维度跳过。
        final ModDimensionDef dimensionDef = DimensionDef.getDefByName(dimension);
        if (dimensionDef != null && !dimensionDef.canBeVoidMined()) return;
        final List<StoneType> stones = DimensionHelper.getStoneTypes(dimension);
        for (WorldgenGTOreSmallPieces piece : WorldgenGTOreSmallPieces.sList) {
            if (!piece.mEnabled || !piece.getAllowedDimensions()
                .contains(dimension)) continue;
            forEachSmallOreDrop(piece, stones, consumer);
        }
    }
}
