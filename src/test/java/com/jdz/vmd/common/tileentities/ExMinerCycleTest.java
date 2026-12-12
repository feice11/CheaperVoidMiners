package com.jdz.vmd.common.tileentities;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import gregtech.api.enums.VoltageIndex;

/** 直接验证开工快照、NBT 往返和未保存气体信息的旧档。 */
public class ExMinerCycleTest {

    @Test
    public void explicitNoneShadowsStaleGtnlAndExternalOverrides() {
        NBTTagCompound tag = new NBTTagCompound();
        assertEquals("", ExMinerCycle.legacyMarker(tag));
        tag.setString("mLastDimensionOverride", "Ma");
        assertEquals("Ma", ExMinerCycle.legacyMarker(tag));
        tag.setString("vmTweak$activeDropMapDimension", "Moon");
        tag.setString("vmtweak$lastDimOverride", "None");
        assertEquals("None", ExMinerCycle.legacyMarker(tag));
        assertNull(ExMinerCycle.load(tag, 128, VoltageIndex.HV, 4).dimension);
        tag.setString("vmtweak$lastDimOverride", "Mo");
        assertEquals("Mo", ExMinerCycle.legacyMarker(tag));
        assertNull(ExMinerCycle.load(tag, 128, VoltageIndex.HV, 4).dimension);
        tag.setString("vmd$lastDimOverride", "None");
        assertEquals("None", ExMinerCycle.legacyMarker(tag));
        assertNull(ExMinerCycle.load(tag, 128, VoltageIndex.HV, 4).dimension);
    }

    @Test
    public void gtnlFallbackUsesActualTableAndCarriesUncountedBatchAcrossSave() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("mLastDimensionOverride", "Ma");
        tag.setString("vmTweak$activeDropMapDimension", "Overworld");
        ExMinerCycle migrated = ExMinerCycle.load(tag, 128, VoltageIndex.HV, 4)
            .resolveTier(VoltageIndex.EV);
        assertEquals("Overworld", migrated.dimension);
        assertEquals(16, migrated.rolls);
        assertEquals(15, migrated.additionalRecipes());

        NBTTagCompound saved = new NBTTagCompound();
        migrated.save(saved);
        saved.setString("vmTweak$activeDropMapDimension", "Mars");
        ExMinerCycle resumed = ExMinerCycle.load(saved, 128, VoltageIndex.HV, 4);
        assertEquals("Overworld", resumed.dimension);
        assertEquals(16, 1 + resumed.additionalRecipes());
    }

    @Test
    public void intermediateCycleIgnoresStaleGtnlStateButKeepsExplicitOverride() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("vmd$exCycleRolls", 16);
        tag.setString("vmTweak$activeDropMapDimension", "Mars");
        tag.setString("mLastDimensionOverride", "Ma");
        assertNull(ExMinerCycle.load(tag, 128, VoltageIndex.HV, 4).dimension);
        assertEquals("", ExMinerCycle.legacyMarker(tag));
        tag.setString("vmd$lastDimOverride", "Mo");
        assertEquals("Mo", ExMinerCycle.legacyMarker(tag));
        assertNull(ExMinerCycle.load(tag, 128, VoltageIndex.HV, 4).dimension);
    }

    @Test
    public void paidGasAndBatchSurviveReloadAndHatchChange() {
        NBTTagCompound tag = new NBTTagCompound();
        ExMinerCycle.start(VoltageIndex.IV, true, 4 * 64, "Moon")
            .save(tag);
        ExMinerCycle loaded = ExMinerCycle.load(tag, 128, VoltageIndex.LV, 4)
            .resolveTier(VoltageIndex.HV);
        assertEquals(VoltageIndex.IV, loaded.tier);
        assertEquals(16, loaded.rolls);
        assertEquals(256, loaded.multiplier);
        assertEquals("Moon", loaded.dimension);
        assertEquals(15, loaded.additionalRecipes());
        ExMinerCycle.start(VoltageIndex.LV, false, 4, "Mars")
            .save(tag);
        assertEquals(1, ExMinerCycle.load(tag, 128, VoltageIndex.LV, 4).rolls);
        assertEquals(
            0,
            ExMinerCycle.load(tag, 128, VoltageIndex.LV, 4)
                .additionalRecipes());
        ExMinerCycle.IDLE.save(tag);
        assertSame(ExMinerCycle.IDLE, ExMinerCycle.load(tag, 0, VoltageIndex.LV, 4));
        assertEquals(-1, ExMinerCycle.load(tag, 10, VoltageIndex.LV, 4).tier);
        assertNull(ExMinerCycle.load(tag, 160, VoltageIndex.LV, 4).dimension);
        assertEquals(
            0,
            ExMinerCycle.load(tag, 160, VoltageIndex.LV, 4)
                .additionalRecipes());
    }

    @Test
    public void changedPreviewCannotRetargetPaidCycleBeforeOrAfterReload() {
        ExMinerCycle paid = ExMinerCycle.start(VoltageIndex.IV, true, 256, "Moon");
        assertSame(paid, paid.resolveDimension("Mars"));
        assertSame(paid, paid.resolveDimension(null));
        NBTTagCompound tag = new NBTTagCompound();
        paid.save(tag);
        tag.setString("vmd$lastDimOverride", "Ma");
        ExMinerCycle restored = ExMinerCycle.load(tag, 160, VoltageIndex.HV, 4)
            .resolveDimension("Mars");
        assertEquals("Moon", restored.dimension);
        assertEquals(16, 1 + restored.additionalRecipes());
    }

    @Test
    public void missingPaidTableWaitsForItsOwnRegistrationAcrossAnotherSave() {
        NBTTagCompound tag = new NBTTagCompound();
        ExMinerCycle.start(VoltageIndex.IV, true, 256, "Moon")
            .save(tag);
        Map<String, Object> registry = new HashMap<>();
        registry.put("Mars", new Object());
        ExMinerCycle held = ExMinerCycle.load(tag, 128, VoltageIndex.HV, 4);
        assertNull(held.restoreTable(registry::get));
        held.save(tag);
        registry.put("Moon", new Object());
        ExMinerCycle resumed = ExMinerCycle.load(tag, 128, VoltageIndex.HV, 4);
        assertSame(registry.get("Moon"), resumed.restoreTable(registry::get));
        assertEquals(15, resumed.additionalRecipes());
        assertEquals(256, resumed.multiplier);
    }

    @Test
    public void oldInFlightBatchDoesNotAccrueAnotherFifteenAfterMigration() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("vmd$exCycleRolls", 16);
        ExMinerCycle legacy = ExMinerCycle.load(tag, 128, VoltageIndex.HV, 4)
            .resolveDimension("Moon")
            .resolveTier(VoltageIndex.EV);
        legacy.save(tag);
        ExMinerCycle loaded = ExMinerCycle.load(tag, 128, VoltageIndex.HV, 4);
        assertEquals("Moon", loaded.dimension);
        assertEquals(16, loaded.rolls);
        assertEquals(0, loaded.additionalRecipes());
    }

    @Test
    public void externalRegistrationUsesActualTableIdentityIncludingExtraOnlyDimensions() {
        Object base = new String("same content");
        Object extra = new Object();
        assertEquals(
            "Actual",
            ExMinerTables.registeredName(
                Collections.singletonMap("Actual", base),
                Collections.singletonMap("Extra", extra),
                base,
                extra));
        assertEquals(
            "Extra",
            ExMinerTables.registeredName(
                Collections.singletonMap("Actual", base),
                Collections.singletonMap("Extra", extra),
                new Object(),
                extra));
        assertNull(
            ExMinerTables.registeredName(
                Collections.singletonMap("Actual", base),
                Collections.emptyMap(),
                new String("same content"),
                null));
    }

    @Test
    public void legacyBatchUsesDurationAndMachineBaseWithoutChargingGasAgain() {
        NBTTagCompound tag = new NBTTagCompound();
        for (int duration : new int[] { 128, 160 }) {
            ExMinerCycle loaded = ExMinerCycle.load(tag, duration, VoltageIndex.HV, 8)
                .resolveTier(VoltageIndex.EV);
            assertEquals(VoltageIndex.EV, loaded.tier);
            assertEquals(16, loaded.rolls);
            assertEquals(8, loaded.multiplier);
            int expected = duration == 128 ? 15 : 0;
            assertEquals(expected, loaded.additionalRecipes());
            NBTTagCompound saved = new NBTTagCompound();
            loaded.save(saved);
            ExMinerCycle resumed = ExMinerCycle.load(saved, duration, VoltageIndex.HV, 8);
            assertEquals(expected, resumed.additionalRecipes());
        }
        tag.setInteger("vmd$exCycleEnergyTier", VoltageIndex.IV);
        ExMinerCycle legacy = ExMinerCycle.load(tag, 10, VoltageIndex.HV, 8);
        assertEquals(VoltageIndex.IV, legacy.tier);
        assertEquals(1, legacy.rolls);
        assertEquals(8, legacy.multiplier);
    }
}
