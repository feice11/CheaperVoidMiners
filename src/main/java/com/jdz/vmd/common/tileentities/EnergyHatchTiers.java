package com.jdz.vmd.common.tileentities;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatchEnergy;
import gregtech.api.util.GTUtility;

/** 汇总能源仓的供电，相同电压的电流相加。普通和多安、无线、激光能源仓都算。 */
public final class EnergyHatchTiers {

    private EnergyHatchTiers() {}

    /** 能持续供应 2A 的最高电压档，没有时为 -1。 */
    public static int effectiveTier(List<MTEHatchEnergy> energyHatches, List<MTEHatch> exoticEnergyHatches) {
        return effectiveTier(workingAmpsByVoltage(energyHatches, exoticEnergyHatches));
    }

    /** 与流体钻机的规则相同。 */
    static int exMinerTier(List<MTEHatchEnergy> energyHatches, List<MTEHatch> exoticEnergyHatches) {
        return effectiveTier(energyHatches, exoticEnergyHatches);
    }

    /** 每组电压单独计算，不同电压不能互相凑。 */
    static int effectiveTier(Map<Long, Long> ampsByVoltage) {
        int maxTier = -1;
        for (Map.Entry<Long, Long> group : ampsByVoltage.entrySet()) {
            maxTier = Math.max(maxTier, ExMinerPower.sustainableTier(group.getKey(), group.getValue()));
        }
        return maxTier;
    }

    /** 气体钻机看最高电压和总功率。 */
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

    private static void accumulate(Map<Long, Long> ampsByVoltage, MTEHatch hatch) {
        final long voltage = hatch.getBaseMetaTileEntity()
            .getInputVoltage();
        ampsByVoltage.merge(voltage, hatch.maxWorkingAmperesIn(), GTUtility::addSafe);
    }
}
