package com.jdz.vmd;

import com.jdz.vmd.common.loaders.GtLangOverrideWriter;

import cpw.mods.fml.common.event.FMLPostInitializationEvent;

public class ClientProxy extends CommonProxy {

    @Override
    public void postInit(FMLPostInitializationEvent event) {
        super.postInit(event);
        // 必须在 postInit 写入，到 LoadComplete 再写会触发类加载而崩溃。
        GtLangOverrideWriter.writeChineseOverrides();
    }
}
