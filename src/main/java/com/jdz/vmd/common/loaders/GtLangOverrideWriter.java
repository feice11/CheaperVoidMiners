package com.jdz.vmd.common.loaders;

import java.io.File;

import net.minecraft.client.Minecraft;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;

import org.apache.logging.log4j.Level;

import com.jdz.vmd.CheaperVoidMiners;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.FMLLog;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.relauncher.Side;

/**
 * 把机器的中文名写进 GT 的语言文件。
 * WAILA 等处显示的是 GT 自己的机器名，来自游戏根目录的 {@code GregTech_zh_CN.lang}，不读取本模组的语言文件。
 * 仅在客户端语言为简体中文时写入，下次启动或重载语言后生效。
 */
public final class GtLangOverrideWriter {

    /** 文件名由 GT 规定。 */
    private static final String L10N_FILE_NAME = "GregTech_zh_CN.lang";

    /** GT 语言文件中的分类名。 */
    private static final String LANGUAGE_CATEGORY = "LanguageFile";

    private static final String TARGET_LANGUAGE = "zh_CN";

    /** 每行为语言键、英文名和中文名。英文名须与注册时相同，键须全小写。 */
    private static final String[][] MACHINE_NAMES = {
        { "gt.blockmachines.voidminerex1.name", "Void Miner EX I", "虚空矿机 EX I" },
        { "gt.blockmachines.voidminerex2.name", "Void Miner EX II", "虚空矿机 EX II" },
        { "gt.blockmachines.voidminerex3.name", "Void Miner EX III", "虚空矿机 EX III" },
        { "gt.blockmachines.voidfluiddrilleriron.name", "Void Fluid Driller I", "虚空流体钻机 I" },
        { "gt.blockmachines.voidfluiddrillersteel.name", "Void Fluid Driller II", "虚空流体钻机 II" },
        { "gt.blockmachines.voidfluiddrillertitanium.name", "Void Fluid Driller III", "虚空流体钻机 III" },
        { "gt.blockmachines.voidfluiddrillernaquadah.name", "Void Fluid Driller IV", "虚空流体钻机 IV" },
        { "gt.blockmachines.voidfluiddrillerinfinity.name", "Void Fluid Driller V", "虚空流体钻机 V" },
        { "gt.blockmachines.voidfluidpumpwooden.name", "Wooden Void Fluid Pump", "木质虚空流体泵" },
        { "gt.blockmachines.voidminerwooden.name", "Wooden Void Miner", "木质虚空矿机" },
        { "gt.blockmachines.surfaceplanetarygassiphon.name", "Surface Planetary Gas Siphon", "地表行星气体钻机" } };

    private GtLangOverrideWriter() {}

    /** 写入失败只记录日志，不影响启动。 */
    public static void writeChineseOverrides() {
        // 服务端不会调用，保险起见再检查一次。
        if (FMLCommonHandler.instance()
            .getSide() != Side.CLIENT) {
            return;
        }
        final String languageCode = Minecraft.getMinecraft()
            .getLanguageManager()
            .getCurrentLanguage()
            .getLanguageCode();
        if (!TARGET_LANGUAGE.equalsIgnoreCase(languageCode)) {
            return;
        }
        // 与 GT 相同，在 config 的上一级目录。
        final File langFile = new File(
            Loader.instance()
                .getConfigDir()
                .getParentFile(),
            L10N_FILE_NAME);
        try {
            final Configuration config = new Configuration(langFile);
            int writtenCount = 0;
            boolean fileChanged = false;
            for (final String[] entry : MACHINE_NAMES) {
                final String key = entry[0];
                final String englishPlaceholder = entry[1];
                final String chineseName = entry[2];
                final Property property = config.get(LANGUAGE_CATEGORY, key, chineseName);
                if (!property.wasRead()) {
                    writtenCount++;
                    fileChanged = true;
                } else if (englishPlaceholder.equals(property.getString())) {
                    // GT 可能先写入了英文名，改成中文。
                    property.set(chineseName);
                    writtenCount++;
                    fileChanged = true;
                }
                // 其他内容可能是玩家自己改的，不动。
            }
            if (fileChanged) {
                config.save();
                FMLLog.log(
                    CheaperVoidMiners.MODID,
                    Level.INFO,
                    "Wrote %d Chinese name overrides to %s (GT applies them on next language reload/startup)",
                    writtenCount,
                    langFile.getAbsolutePath());
            }
        } catch (final Exception e) {
            FMLLog.log(
                CheaperVoidMiners.MODID,
                Level.ERROR,
                e,
                "Failed to write GT language overrides to %s",
                langFile.getAbsolutePath());
        }
    }
}
