package fi.dy.masa.malilib;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import net.minecraftforge.common.MinecraftForge;
import fi.dy.masa.malilib.event.InitializationHandler;
import fi.dy.masa.malilib.event.forge.ForgeInputEventHandler;
import fi.dy.masa.malilib.event.forge.ForgeRenderEventHandler;
import fi.dy.masa.malilib.event.forge.ForgeTickEventHandler;

public final class MaLiLib
{
    private MaLiLib() {}

    public static final Logger logger = LogManager.getLogger(MaLiLibReference.MOD_ID);

    public static void preInit()
    {
        InitializationHandler.getInstance().registerInitializationHandler(new MaLiLibInitHandler());

        MinecraftForge.EVENT_BUS.register(new ForgeInputEventHandler());
        MinecraftForge.EVENT_BUS.register(new ForgeRenderEventHandler());
        MinecraftForge.EVENT_BUS.register(new ForgeTickEventHandler());
    }

    public static void postInit()
    {
        ((InitializationHandler) InitializationHandler.getInstance()).onGameInitDone();
    }

}
