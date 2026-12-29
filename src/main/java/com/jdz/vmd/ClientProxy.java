package com.jdz.vmd;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.WorldEvent;

import com.jdz.vmd.common.loaders.GtLangOverrideWriter;
import com.jdz.vmd.common.tileentities.VoidOreTableHelper;

import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;

public class ClientProxy extends CommonProxy {

    @Override
    public void init(FMLInitializationEvent event) {
        super.init(event);
        MinecraftForge.EVENT_BUS.register(this);
    }

    /**
     * 客户端连远程服时没有 serverStarting，进入世界时补上贫矿，使两端 GT 过滤面板的行数和顺序一致。
     * 此时矿表已在 loadComplete 生成，且早于任何矿机的首 tick。单人世界已由 serverStarting 追加，不会重复。
     */
    @SubscribeEvent
    public void onWorldLoad(WorldEvent.Load event) {
        if (event.world.isRemote) VoidOreTableHelper.appendPoorOresToVoidMinerDropMaps();
    }

    @Override
    public void postInit(FMLPostInitializationEvent event) {
        super.postInit(event);
        // GT 语言链（WAILA 等）独立于 vanilla 语言通道，非英文语言时从
        // 游戏根目录的 GregTech_zh_CN.lang 读取；postInit 写入该文件不会触发新的 GT
        // 类加载（LoadComplete 之后写入会在 RFB 环境崩溃，勿迁移时机）。
        // GT 在下一次语言重载/启动时读取该文件生效。
        GtLangOverrideWriter.writeChineseOverrides();
    }
}
