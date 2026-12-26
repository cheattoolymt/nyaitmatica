package fi.dy.masa.litematica.printerplus;

import baritone.Baritone;
import baritone.api.BaritoneAPI;
import baritone.api.Settings;
import baritone.api.command.ICommand;
import baritone.cache.WorldData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.util.text.TextComponentString;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Client lifecycle and chat integration for the embedded Baritone provider. */
public final class BundledBaritone {
    private static final Set<String> WITHOUT_WORLD = new HashSet<>(Arrays.asList(
            "help", "set", "modified", "reset", "version", "cancel", "forcecancel", "paused"));

    private BundledBaritone() {}

    public static Baritone primary() {
        return (Baritone) BaritoneAPI.getProvider().getPrimaryBaritone();
    }

    static boolean worldReady() {
        Minecraft mc = Minecraft.getMinecraft();
        NetHandlerPlayClient connection = mc.getConnection();
        return mc.world != null && mc.player != null && mc.player.world == mc.world && mc.player.isEntityAlive()
                && connection != null && connection.getNetworkManager().isChannelOpen();
    }

    public static boolean mayExecute(Baritone baritone, ICommand command) {
        if (baritone != primary() || WITHOUT_WORLD.contains(command.getNames().get(0)) || worldReady()) return true;
        Minecraft.getMinecraft().ingameGUI.getChatGUI().printChatMessage(
                new TextComponentString("[Baritone] An active world is required."));
        return false;
    }

    public static String nativeCommand(String message) {
        Settings settings = BaritoneAPI.getSettings();
        String prefix = settings.prefix.value;
        return settings.prefixControl.value && !prefix.isEmpty() && message.startsWith(prefix)
                ? message.substring(prefix.length()) : null;
    }

    public static void beforeWorldChange() {
        Baritone baritone = primary();
        baritone.getPathingBehavior().forceCancel();
        baritone.getSelectionManager().removeAllSelections();
        baritone.getPathingBehavior().markStopped(false);
    }

    public static void shutdown() {
        Baritone baritone = primary();
        baritone.getPathingBehavior().forceCancel();
        WorldData data = baritone.getWorldProvider().getCurrentWorld();
        if (data != null) data.getCachedWorld().save();
    }

    static boolean isWorking() {
        Baritone baritone = primary();
        return baritone.getPlayerContext().player() != null
                && !baritone.getPathingBehavior().isCommandPaused()
                && (baritone.getPathingBehavior().isPathing()
                || baritone.getPathingBehavior().getInProgress().isPresent()
                || baritone.getPathingControlManager().mostRecentInControl()
                        .filter(process -> process.isActive() && !process.isTemporary()).isPresent());
    }
}
