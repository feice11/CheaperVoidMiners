package com.jdz.vmd;

import java.util.Map;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.network.NetworkCheckHandler;
import cpw.mods.fml.relauncher.Side;

@Mod(
    modid = CheaperVoidMiners.MODID,
    version = Tags.VERSION,
    name = "CheaperVoidMiners",
    acceptedMinecraftVersions = "[1.7.10]",
    dependencies = """
        required-after:gregtech;
        after:bartworks;
        after:gtnhintergalactic;
        """)
public class CheaperVoidMiners {

    public static final String MODID = "cheapervoidminers";

    @SidedProxy(clientSide = "com.jdz.vmd.ClientProxy", serverSide = "com.jdz.vmd.CommonProxy")
    public static CommonProxy proxy;

    /**
     * FML 默认握手不拒绝只在客户端安装的模组。本模组的 MTE 复用 GT 方块 ID，
     * 也不会触发 ID 映射拒连，因此显式要求两端安装同版本。
     */
    @NetworkCheckHandler
    public boolean checkModList(Map<String, String> remoteModList, Side side) {
        // remoteModList 为对端 modid→version 映射（side=对端侧），版本取自 Tags.VERSION——与构建产物
        // mcmod.info 的 ${modVersion} 同源；版本不符直接拒绝（fail fast，无兜底）。单机内嵌连接的握手
        // 仍会调用本方法，但两端同 JVM 同版本，恒通过。
        return Tags.VERSION.equals(remoteModList.get(MODID));
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        proxy.init(event);
    }

    @Mod.EventHandler
    public void postInit(FMLPostInitializationEvent event) {
        proxy.postInit(event);
    }
}
