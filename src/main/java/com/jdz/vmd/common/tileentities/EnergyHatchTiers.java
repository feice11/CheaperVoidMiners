package com.jdz.vmd.common.tileentities;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatchEnergy;
import gregtech.api.util.GTUtility;

/**
 * 普通仓与异构仓按实际电压合计工作安培。流体钻机和 EX 矿机按可持续的 2A 折档，
 * 地表气体钻机按最高输入电压定档，并合计全部电压组的功率。
 */
public final class EnergyHatchTiers {

    private EnergyHatchTiers() {}

    /** 流体钻机取计入维护效率后最高可持续供给 2A 的档位，最低开工档由控制器校验。 */
    public static int effectiveTier(List<MTEHatchEnergy> energyHatches, List<MTEHatch> exoticEnergyHatches,
        int efficiency) {
        return effectiveTier(workingAmpsByVoltage(energyHatches, exoticEnergyHatches), efficiency);
    }

    /** EX 与流体钻机共用折档规则，各自校验最低开工档。 */
    static int exMinerTier(List<MTEHatchEnergy> energyHatches, List<MTEHatch> exoticEnergyHatches, int efficiency) {
        return effectiveTier(energyHatches, exoticEnergyHatches, efficiency);
    }

    /** 各电压组独立折档，跨电压不能凑安培。无可供电档时返回 -1。 */
    static int effectiveTier(Map<Long, Long> ampsByVoltage, int efficiency) {
        int maxTier = -1;
        for (Map.Entry<Long, Long> group : ampsByVoltage.entrySet()) {
            final int tier = ExMinerPower.sustainableTier(group.getKey(), group.getValue(), efficiency);
            maxTier = Math.max(maxTier, tier);
        }
        return maxTier;
    }

    /** 地表气体钻机共用两类能源仓的工作安培分组，独立计算电压档及总功率。 */
    static GasSiphonPower gasSiphonPower(List<MTEHatchEnergy> energyHatches, List<MTEHatch> exoticEnergyHatches) {
        return GasSiphonPower.fromVoltageGroups(workingAmpsByVoltage(energyHatches, exoticEnergyHatches));
    }

    private static Map<Long, Long> workingAmpsByVoltage(List<MTEHatchEnergy> energyHatches,
        List<MTEHatch> exoticEnergyHatches) {
        final Map<Long, Long> ampsByVoltage = new HashMap<>();
        for (MTEHatchEnergy hatch : GTUtility.validMTEList(energyHatches)) {
            accumulate(ampsByVoltage, hatch);
        }
        for (MTEHatch hatch : GTUtility.validMTEList(exoticEnergyHatches)) {
            accumulate(ampsByVoltage, hatch);
        }
        return ampsByVoltage;
    }

    /** 按输入电压归组累加工作安培。 */
    private static void accumulate(Map<Long, Long> ampsByVoltage, MTEHatch hatch) {
        final long voltage = hatch.getBaseMetaTileEntity()
            .getInputVoltage();
        ampsByVoltage.merge(voltage, hatch.maxWorkingAmperesIn(), GTUtility::addSafe);
    }
}
