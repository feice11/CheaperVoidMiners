package com.jdz.vmd.mixin;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.launchwrapper.Launch;

import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Mixin 配置插件：独立版 vmtweak（Void-Miner-Tweak-Mod）在场时，仅对与其注入目标重合的 mixin 让位。
 *
 * <p>
 * 动机：两个 mod 若同时对 GT 原版虚空矿机本体与其 GUI（{@code MTEVoidMinerBase} /
 * {@code MTEVoidMinerBaseGui}）注入，会重复 cancel 方法、重复注册同步值与 tick 处理器，mixin 框架
 * 对此并不感知；用户在删除 vmtweak jar 前的过渡期内同时安装两者时，这两个 mixin 让位，行为与仅装
 * vmtweak 一致。其余 mixin 与 vmtweak 注入目标无冲突，不受影响。
 * </p>
 *
 * <p>
 * 在场判定：mixin 准备（PREPARE）阶段早于 FML Loader 初始化，
 * {@code Loader.instance().isModLoaded} 会 NPE（冒烟堆栈已验证），故改用类路径资源探测：
 * 不加载类、不触发转换器、不依赖 FML API，探测对象为 vmtweak 发布 jar 的实际主类
 * reobf.vmtweak.main.VMTweak。
 * </p>
 */
public class VmdMixinPlugin implements IMixinConfigPlugin {

    /** vmtweak 发布 jar 的主类资源路径（类路径资源探测目标）。 */
    private static final String VMTWEAK_MAIN_CLASS = "reobf/vmtweak/main/VMTweak.class";

    /**
     * 与 vmtweak 注入目标重合、其在场时需要让位的 mixin：GT 原版虚空矿机本体及其 GUI。存全限定名——
     * shouldApplyMixin 收到的 mixinClassName 是点分全限定名（MixinInfo.className = 配置 package + 简名，
     * unimixins MixinInfo/MixinConfig 字节码已核实）；此处为字符串匹配而非类型引用，且 PREPARE 阶段
     * 不得 import/加载 mixin 类，故不使用 import。
     */
    private static final Set<String> VMTWEAK_OVERLAPPING_MIXINS = Collections.unmodifiableSet(
        new HashSet<>(
            Arrays.asList(
                "com.jdz.vmd.mixin.mixins.VMDVoidMinerBaseMixin",
                "com.jdz.vmd.mixin.mixins.OrdinaryVoidMinerMixin",
                "com.jdz.vmd.mixin.mixins.VMDVoidMinerBaseGuiMixin")));

    @Override
    public void onLoad(String mixinPackage) {}

    @Override
    public String getRefMapperConfig() {
        return "mixins.cheapervoidminers.refmap.json";
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        // 独立 VMTweak 接管维度覆写和 GUI；只读的 EX 交付访问器仍需应用。
        if (VMTWEAK_OVERLAPPING_MIXINS.contains(mixinClassName)) {
            return !isVmtweakPresent();
        }
        return true;
    }

    private static boolean isVmtweakPresent() {
        return Launch.classLoader.getResource(VMTWEAK_MAIN_CLASS) != null;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    /**
     * Mixin 清单唯一来源是 mixins.cheapervoidminers.json 的 mixins 数组；companion 追加通道恒空，
     * 消除"plugin 追加 + JSON 声明"双源注册对框架去重的依赖。让位判定仍在 shouldApplyMixin。
     */
    @Override
    public List<String> getMixins() {
        return Collections.emptyList();
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
