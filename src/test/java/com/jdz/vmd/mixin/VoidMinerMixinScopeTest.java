package com.jdz.vmd.mixin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.Opcodes;
import org.spongepowered.asm.lib.Type;
import org.spongepowered.asm.lib.tree.AnnotationNode;
import org.spongepowered.asm.lib.tree.ClassNode;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** 维度覆写与过滤只属于本模组的 EX。GT 虚空矿机及其共用界面只允许访问器接口，防止再次影响原版和其他模组。 */
public class VoidMinerMixinScopeTest {

    private static final List<String> SHARED_CLASSES = Arrays.asList(
        "bwcrossmod.galacticgreg.MTEVoidMinerBase",
        "gregtech.common.gui.modularui.multiblock.MTEVoidMinerBaseGui",
        "gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui");

    private static InputStream open(String path) {
        return VoidMinerMixinScopeTest.class.getClassLoader()
            .getResourceAsStream(path);
    }

    /** Mixin 注解只保留在 class 文件中，直接读字节码，不加载 GT 目标类。 */
    private static ClassNode read(String className) throws IOException {
        try (InputStream in = open(className.replace('.', '/') + ".class")) {
            ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, ClassReader.SKIP_CODE);
            return node;
        }
    }

    private static List<String> targets(ClassNode mixin) {
        List<String> names = new ArrayList<>();
        for (AnnotationNode annotation : mixin.invisibleAnnotations) {
            if (!annotation.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;")) continue;
            for (int i = 0; i < annotation.values.size(); i += 2) {
                Object key = annotation.values.get(i);
                if (!"value".equals(key) && !"targets".equals(key)) continue;
                for (Object target : (List<?>) annotation.values.get(i + 1)) {
                    names.add(
                        target instanceof Type ? ((Type) target).getClassName()
                            : target.toString()
                                .replace('/', '.'));
                }
            }
        }
        return names;
    }

    @Test
    public void gregTechVoidMinersOnlyReceiveAccessors() throws IOException {
        JsonObject config;
        try (InputStream in = open("mixins.cheapervoidminers.json")) {
            config = new JsonParser().parse(new InputStreamReader(in, StandardCharsets.UTF_8))
                .getAsJsonObject();
        }
        List<String> minerMixins = new ArrayList<>();
        for (JsonElement entry : config.getAsJsonArray("mixins")) {
            ClassNode mixin = read(
                config.get("package")
                    .getAsString() + "."
                    + entry.getAsString());
            List<String> targets = targets(mixin);
            assertFalse(mixin.name, targets.isEmpty());
            for (String target : targets) {
                if (!SHARED_CLASSES.contains(target)) continue;
                assertTrue(mixin.name + " -> " + target, (mixin.access & Opcodes.ACC_INTERFACE) != 0);
                minerMixins.add(entry.getAsString());
            }
        }
        assertEquals(Collections.singletonList("VoidMinerOutputAccessor"), minerMixins);
    }
}
