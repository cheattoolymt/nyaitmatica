package fi.dy.masa.litematica;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPostInitializationEvent;
import fi.dy.masa.litematica.event.RenderHandler;
import fi.dy.masa.litematica.printer.PrinterController;
import fi.dy.masa.litematica.printerplus.PrinterPlusController;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import fi.dy.masa.malilib.MaLiLib;
import fi.dy.masa.malilib.event.InitializationHandler;

@Mod(modid = Reference.MOD_ID, name = Reference.MOD_NAME, version = Reference.MOD_VERSION,
    guiFactory = "fi.dy.masa.litematica.config.gui.LitematicaGuiFactory",
    clientSideOnly=true, acceptedMinecraftVersions = "1.12.2")
public class Litematica
{
    @Mod.Instance(Reference.MOD_ID)
    public static Litematica instance;

    public static final Logger logger = LogManager.getLogger(Reference.MOD_ID);

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event)
    {
        MaLiLib.preInit();
        InitializationHandler.getInstance().registerInitializationHandler(new InitHandler());
        MinecraftForge.EVENT_BUS.register(RenderHandler.INSTANCE);
        MinecraftForge.EVENT_BUS.register(PrinterController.INSTANCE);
    }

    @Mod.EventHandler
    public void postInit(FMLPostInitializationEvent event)
    {
        MaLiLib.postInit();
        ClientRegistry.registerKeyBinding(PrinterPlusController.PAUSE_KEY);
        ClientRegistry.registerKeyBinding(PrinterPlusController.MENU_KEY);
        MinecraftForge.EVENT_BUS.register(PrinterPlusController.INSTANCE);
        PrinterPlusController.INSTANCE.registerBaritoneEvents();
    }
}
