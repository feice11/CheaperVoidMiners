package com.jdz.vmd.common.tileentities;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import gregtech.api.enums.VoltageIndex;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatchEnergy;
import gregtech.api.util.GTUtility;

/**
 * 普通仓与异构仓按实际电压合计工作安培。流体钻机以 1A 折档，EX 矿机以可持续的 2A 折档，
 * 地表气体钻机按最高输入电压定档，并合计全部电压组的功率。
 */
public final class EnergyHatchTiers {

    private EnergyHatchTiers() {}

    /** @return 有效电压档，超 {@link VoltageIndex#MAX} 钳制为 MAX；无有效能源仓时为 -1。 */
    public static int effectiveTier(List<MTEHatchEnergy> energyHatches, List<MTEHatch> exoticEnergyHatches) {
        final Map<Long, Long> ampsByVoltage = workingAmpsByVoltage(energyHatches, exoticEnergyHatches);
        int maxTier = -1;
        for (Map.Entry<Long, Long> group : ampsByVoltage.entrySet()) {
            long amps = group.getValue();
            int boost = 0;
            while ((amps >>= 2) > 0 && boost < 2) boost++;
            maxTier = Math.max(maxTier, GTUtility.getTier(group.getKey()) + boost);
        }
        return Math.min(maxTier, VoltageIndex.MAX);
    }

    /** EX 对每个电压组单独核算可供 2A 的档位，普通仓和异构仓在同电压时合并。 */
    static int exMinerTier(List<MTEHatchEnergy> energyHatches, List<MTEHatch> exoticEnergyHatches) {
        final Map<Long, Long> ampsByVoltage = workingAmpsByVoltage(energyHatches, exoticEnergyHatches);
        int maxTier = -1;
        for (Map.Entry<Long, Long> group : ampsByVoltage.entrySet()) {
            maxTier = Math.max(maxTier, ExMinerPower.sustainableTier(group.getKey(), group.getValue()));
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
