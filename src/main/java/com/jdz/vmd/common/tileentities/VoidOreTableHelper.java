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

/**
 * GT5u 贫矿（小型矿）生成表（{@link WorldgenGTOreSmallPieces}）的共享访问层：解析、石类型展开与
 * 黑名单规则，供木制采矿机奖池与 EX 专用矿表（{@link ExMinerTables}）共用（流体侧为 {@link VoidFluidTableHelper}）。
 * 掉落经 {@link OreManager#getStack} 以 {@code OreInfo(material, stoneType, isSmall = true)} 解析为 orePoor，权重取
 * {@code mAmount}。
 */
public final class VoidOreTableHelper {

    private static final Logger LOG = LogManager.getLogger("CheaperVoidMiners");

    private VoidOreTableHelper() {}

    @FunctionalInterface
    public interface SmallOreDropConsumer {

        void acceptSmallOreDrop(ItemStack stack, float weight);
    }

    /** 经 GT 矿石适配器解析 (材料, 石类型) 的矿石物品；small=true 为 orePoor，无适配器时为 null。 */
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

    /** 判断方式与虚空采矿机掉落表黑名单（{@code VoidMinerUtility.DropMap}）一致（标识 {@code modid:block:meta}）。 */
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
     * 将 small pieces 条目按石类型展开为贫矿掉落交给消费者，权重取生成量；
     * 展开规则复刻 {@code VoidMinerUtility.DropMap#addDrop}（解析失败中止展开、黑名单跳过）。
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

    /**
     * 按维度展开已启用的贫矿，供 EX 合并到自己的矿表。GT 的共用矿表只含普通矿，不能写入贫矿，
     * 否则原版和其他模组的虚空矿机也会抽到。
     */
    public static void forEachPoorOre(String dimension, SmallOreDropConsumer consumer) {
        // 维度过滤同 GT 的 generateDropMaps：未收录的维度照常展开，不可虚空开采的维度跳过。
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
