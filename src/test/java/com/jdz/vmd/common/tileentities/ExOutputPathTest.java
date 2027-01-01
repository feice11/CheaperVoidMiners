package com.jdz.vmd.common.tileentities;

import static org.junit.Assert.assertEquals;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;

/** GT 自己的输出方法会丢掉装不下的矿石，EX 只能经过 {@link ExOreBacklog} 输出。 */
public class ExOutputPathTest {

    private static final List<String> VOIDING_METHODS = Arrays
        .asList("addOutput", "addOutputPartial", "addItemOutputs", "addOutputAtomic");

    /** 直接读 class 文件，不加载 GT 的类。 */
    private static ClassNode exMiner() throws IOException {
        try (InputStream in = ExOutputPathTest.class.getResourceAsStream("MTEVoidMinerEXBase.class")) {
            ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, ClassReader.SKIP_DEBUG);
            return node;
        }
    }

    @Test
    public void oresNeverGoThroughMethodsThatVoidTheRest() throws IOException {
        Set<String> used = new TreeSet<>();
        for (MethodNode method : exMiner().methods) {
            for (AbstractInsnNode code = method.instructions.getFirst(); code != null; code = code.getNext()) {
                if (code instanceof MethodInsnNode && VOIDING_METHODS.contains(((MethodInsnNode) code).name)) {
                    used.add(((MethodInsnNode) code).name);
                }
            }
        }
        assertEquals(new TreeSet<>(), used);
    }

    /** 存档、读档和拆下控制器，缺一处就会丢矿石或重复。 */
    @Test
    public void backlogFollowsTheMachineEverywhere() throws IOException {
        Set<String> calls = new TreeSet<>();
        for (MethodNode method : exMiner().methods) {
            for (AbstractInsnNode code = method.instructions.getFirst(); code != null; code = code.getNext()) {
                if (!(code instanceof MethodInsnNode)) continue;
                MethodInsnNode call = (MethodInsnNode) code;
                if (!call.owner.endsWith("/ExOreBacklog")) continue;
                if (call.name.equals("save") || call.name.equals("load")) calls.add(method.name + ":" + call.name);
            }
        }
        assertEquals(new TreeSet<>(Arrays.asList("loadNBTData:load", "saveNBTData:save", "setItemNBT:save")), calls);
    }
}
