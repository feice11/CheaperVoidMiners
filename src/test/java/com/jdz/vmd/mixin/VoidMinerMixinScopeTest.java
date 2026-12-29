package com.jdz.vmd.mixin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.Handle;
import org.spongepowered.asm.lib.Opcodes;
import org.spongepowered.asm.lib.Type;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.AnnotationNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.InvokeDynamicInsnNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 维度覆写、过滤和贫矿只属于本模组的 EX。GT 虚空矿机及其共用界面只允许访问器接口，共用矿表只允许读取，
 * 防止再次影响原版和其他模组。
 */
public class VoidMinerMixinScopeTest {

    private static final List<String> SHARED_CLASSES = Arrays.asList(
        "bwcrossmod.galacticgreg.MTEVoidMinerBase",
        "gregtech.common.gui.modularui.multiblock.MTEVoidMinerBaseGui",
        "gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui");

    private static final String DROP_TABLES = "bwcrossmod/galacticgreg/VoidMinerUtility";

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

    /** GT 往共用矿表加矿的入口都是 VoidMinerUtility 的静态方法；DropMap 的写入只允许出现在 EX 合并副本时。 */
    @Test
    public void sharedDropMapsAreNeverWritten() throws Exception {
        Path classes = Paths.get(
            ExOverrideRefreshPolicy.class.getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
        List<Path> files;
        try (Stream<Path> found = Files.walk(classes)) {
            files = found.filter(
                path -> path.toString()
                    .endsWith(".class"))
                .collect(Collectors.toList());
        }
        Set<String> dropMapWriters = new TreeSet<>();
        for (Path file : files) {
            ClassNode node = new ClassNode();
            new ClassReader(Files.readAllBytes(file)).accept(node, ClassReader.SKIP_DEBUG);
            for (MethodNode method : node.methods) {
                for (AbstractInsnNode code = method.instructions.getFirst(); code != null; code = code.getNext()) {
                    String called = null;
                    if (code instanceof MethodInsnNode) {
                        called = ((MethodInsnNode) code).owner + "." + ((MethodInsnNode) code).name;
                    } else if (code instanceof InvokeDynamicInsnNode) {
                        for (Object arg : ((InvokeDynamicInsnNode) code).bsmArgs) {
                            if (arg instanceof Handle)
                                called = ((Handle) arg).getOwner() + "." + ((Handle) arg).getName();
                        }
                    }
                    if (called == null) continue;
                    assertFalse(node.name + " -> " + called, called.startsWith(DROP_TABLES + ".add"));
                    if (called.equals(DROP_TABLES + "$DropMap.addDrop")) dropMapWriters.add(node.name);
                }
            }
        }
        assertEquals(Collections.singleton("com/jdz/vmd/common/tileentities/ExMinerTables"), dropMapWriters);
    }
}
