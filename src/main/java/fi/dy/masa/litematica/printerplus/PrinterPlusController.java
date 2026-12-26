package fi.dy.masa.litematica.printerplus;

import baritone.api.event.events.PacketEvent;
import baritone.api.event.events.WorldEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.event.listener.AbstractGameEventListener;
import baritone.api.pathing.goals.Goal;
import fi.dy.masa.litematica.Litematica;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalNear;
import baritone.api.pathing.goals.GoalXZ;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.printer.PrinterConfig;
import fi.dy.masa.litematica.printer.PrinterController;
import fi.dy.masa.litematica.printer.schematica.SchematicPrinter;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiIngameMenu;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.network.play.client.CPacketClickWindow;
import net.minecraft.network.play.server.SPacketConfirmTransaction;
import net.minecraft.network.play.server.SPacketWindowItems;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.client.event.GuiScreenEvent;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.Display;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

public final class PrinterPlusController {
    public static final PrinterPlusController INSTANCE = new PrinterPlusController();
    public static final KeyBinding PAUSE_KEY = new KeyBinding("key.nyaitmatica.printerplus.pause", 0, "key.categories.nyaitmatica.printerplus");
    public static final KeyBinding MENU_KEY = new KeyBinding("key.nyaitmatica.printerplus.menu", 0, "key.categories.nyaitmatica.printerplus");
    private static final int MAX_WORK_FAILURES_WITHOUT_PROGRESS = 12;
    private static final String BLOCKED_WORK = "Remaining blocks have no reachable support, usable material, or suitable position.";

    private final Minecraft mc = Minecraft.getMinecraft();
    private final PrinterPlusMovement movement = new PrinterPlusMovement();
    private final SupplyManager supply = new SupplyManager();
    private final Map<BlockPos, ConstructionPlan.Target> batch = new LinkedHashMap<>();
    private final Set<BlockPos> failedAtStand = new HashSet<>();
    private final Map<BlockPos, Integer> sentAtStand = new HashMap<>();
    private final Set<ChunkPos> attemptedChunks = new HashSet<>();
    private final Set<ChunkPos> unreachableChunks = new HashSet<>();
    private final Path jobFile = mc.gameDir.toPath().resolve("config").resolve("nyaitmatica").resolve("printerplus-job.json");
    private final AnalysisIndex analysisIndex = new AnalysisIndex(jobFile);
    private WorldClient world;
    private NetHandlerPlayClient connection;
    private SchematicPlacement placement;
    private ConstructionPlan plan;
    private TorchSurvey torchSurvey;
    private boolean lighting;
    private CompletableFuture<AnalysisInput> hash;
    private String indexedJob;
    private Map<BlockPos, Integer> attempts = new HashMap<>();
    private List<ConstructionPlan.Target> demands = Collections.emptyList();
    private ConstructionPlan.Target target;
    private BlockPos destination;
    private boolean loadingDestination;
    private Vec3d lastTravelPosition;
    private BlockPos container;
    private final Set<BlockPos> rejectedStands = new HashSet<>();
    private final EnumSet<SupplyManager.Transfer> supplyProblems = EnumSet.noneOf(SupplyManager.Transfer.class);
    private final Set<BlockPos> retriedContainers = new HashSet<>();
    private ChunkPos scanChunk;
    private Goal goal;
    private PrinterPlusState scanState;
    private volatile ConstructionJob job;
    private String settingsWorld;
    private PrinterPlusSettings settings = PrinterPlusSettings.DEFAULTS;
    private PrinterPlusState state = PrinterPlusState.IDLE;
    private String detail = "";
    private int tick;
    private int stageAge;
    private int lastProgress;
    private int consecutiveWorkFailures;
    private int lastPrinter;
    private long rateStartMs;
    private long rateStartBuildMs;
    private int placed;
    private int initialPlaced;
    private final BuildEstimate estimate = new BuildEstimate();
    private long lastSave;
    private final TorchPlacement torches = new TorchPlacement();
    private boolean waitingForScreen;
    private boolean waitingForSession;
    private boolean waitingForTask;
    private boolean verifyOnly;
    private boolean stocked;
    private boolean returning;
    private boolean verificationAttempted;
    private int chunkArrivalTicks;
    private int plannedCoverage;
    private List<ConstructionPlan.Target> plannedTargets = Collections.emptyList();
    private final Set<BlockPos> rejectedWorkStands = new HashSet<>();
    private Map<String, Integer> restockGoal = Collections.emptyMap();
    private String batchMaterial;
    private long stamp;
    private long fileModified;
    private long fileSize;

    private PrinterPlusController() {}

    private static final class AnalysisInput {
        final String digest;
        final ConstructionJob saved;

        AnalysisInput(String digest, ConstructionJob saved) {
            this.digest = digest;
            this.saved = saved;
        }
    }

    ConstructionJob current() { return job; }
    String settingsWorld() {
        if (mc.world == null) return "";
        String key = worldKey();
        if (!key.isEmpty()) return key;
        NetHandlerPlayClient handler = mc.getConnection();
        if (handler != null) {
            SocketAddress remote = handler.getNetworkManager().getRemoteAddress();
            if (remote instanceof InetSocketAddress) {
                InetSocketAddress server = (InetSocketAddress) remote;
                return "endpoint:" + server.getHostString().toLowerCase(Locale.ROOT) + ":" + server.getPort();
            }
        }
        return "";
    }

    PrinterPlusSettings settings(String world) {
        if (world.isEmpty()) return PrinterPlusSettings.DEFAULTS;
        if (!world.equals(settingsWorld)) {
            settingsWorld = world;
            try {
                settings = PrinterPlusSettings.load(jobFile, world);
            } catch (IOException ex) {
                settings = PrinterPlusSettings.DEFAULTS;
                detail = "Could not load Printer+ settings.";
                Litematica.logger.warn("Printer+ settings load failed: " + ex);
            }
        }
        return settings;
    }

    boolean saveSettings(String world, PrinterPlusSettings updated) {
        if (world.isEmpty() || !world.equals(settingsWorld())) return false;
        try {
            updated.save(jobFile, world);
            settingsWorld = world;
            settings = updated;
            return true;
        } catch (IOException ex) {
            Litematica.logger.warn("Printer+ settings save failed: " + ex);
            return false;
        }
    }

    public PrinterPlusState state() { return state; }
    public String reason() { return detail; }
    static SchematicPlacement selected() { return DataManager.getSchematicPlacementManager().getSelectedSchematicPlacement(); }

    @SubscribeEvent
    public void keys(InputEvent.KeyInputEvent event) {
        boolean menu = MENU_KEY.isPressed();
        boolean pause = PAUSE_KEY.isPressed();
        if (mc.currentScreen != null || mc.player == null) return;
        if (menu) mc.displayGuiScreen(new PrinterPlusGui(null));
        if (pause) togglePause();
    }

    @SubscribeEvent
    public void supplyKeys(GuiScreenEvent.KeyboardInputEvent.Pre event) {
        if (supply.ownsScreen(mc) && Keyboard.getEventKeyState() && !Keyboard.isRepeatEvent()
                && PAUSE_KEY.getKeyCode() > 0 && Keyboard.getEventKey() == PAUSE_KEY.getKeyCode()) {
            event.setCanceled(true);
            pause("Paused by user.");
        }
    }

    @SubscribeEvent
    public void keepRunningInBackground(GuiOpenEvent event) {
        if (state.running() && event.getGui() instanceof GuiIngameMenu && !Display.isActive()) {
            event.setCanceled(true);
        }
    }

    private void togglePause() {
        if (state.running()) pause("Paused by user.");
        else if (state == PrinterPlusState.PAUSED || state == PrinterPlusState.WAITING_FOR_MATERIALS) resume();
    }

    public void registerBaritoneEvents() {
        BundledBaritone.primary().getGameEventHandler().registerEventListener(new AbstractGameEventListener() {
            @Override
            public void onSendPacket(PacketEvent event) {
                if (event.getState() == EventState.PRE && event.getPacket() instanceof CPacketClickWindow
                        && mc.isCallingFromMinecraftThread()) {
                    supply.sent((CPacketClickWindow) event.getPacket());
                }
            }

            @Override
            public void onWorldEvent(WorldEvent event) {
                if (event.getState() == EventState.POST && state.running() && mc.world != world) {
                    halt(PrinterPlusState.PAUSED, "World changed or disconnected.");
                }
            }
        });
    }

    public void inventoryContentsReceived(SPacketWindowItems packet) {
        if (state.running()) supply.contentsReceived(packet.getWindowId());
    }

    public void inventoryTransactionReceived(SPacketConfirmTransaction packet) {
        if (state.running()) supply.confirmed(packet);
    }

    public void blockUpdateReceived(net.minecraft.network.Packet<?> packet) {
        if (state.running()) torches.receive(mc, packet);
    }

    void start(List<ConstructionJob.SupplyRegion> regions, List<Integer> slots, ConstructionJob.Mode mode,
               boolean verify, boolean spawnProof) {
        if (state.running()) return;
        SchematicPlacement p = selected();
        if (p == null || !p.isEnabled()) {
            detail = "Select an enabled schematic placement.";
            return;
        }
        JsonObject source = p.toSourceJson();
        if (source == null) {
            detail = "Save the schematic to a file and select its placement.";
            return;
        }
        if (!BundledBaritone.worldReady()) {
            detail = "Automation is unavailable in this world.";
            return;
        }
        int dimension = mc.world.provider.getDimension();
        if (!verify && !hasSupplyRegion(regions, dimension)) return;
        ConstructionJob fresh = new ConstructionJob();
        fresh.world = worldKey();
        fresh.dimension = dimension;
        fresh.name = p.getName();
        fresh.schematic = source.get("schematic").getAsString();
        fresh.placement = placementKey(source);
        fresh.regions.addAll(regions);
        fresh.protectedSlots.addAll(slots);
        fresh.mode = mode;
        fresh.spawnProof = spawnProof && !verify;
        job = fresh;
        if (activate(p, verify)) mc.displayGuiScreen(null);
    }

    void resume() {
        if (state.running() || job == null || job.sha256 == null) return;
        SchematicPlacement p = selected();
        if (!validContext(p)) {
            detail = "World, dimension, or placement does not match the saved job.";
            return;
        }
        List<ConstructionJob.SupplyRegion> regions = settings(settingsWorld()).regions;
        if (!hasSupplyRegion(regions, job.dimension)) return;
        if (activate(p, false)) {
            job.regions.clear();
            job.regions.addAll(regions);
            save();
            if (state.running()) mc.displayGuiScreen(null);
        }
    }

    private boolean hasSupplyRegion(List<ConstructionJob.SupplyRegion> regions, int dimension) {
        if (regions.stream().anyMatch(r -> r.isEnabledIn(dimension))) return true;
        detail = regions.isEmpty() ? "Register a supply region with Apply."
                : PrinterPlusText.format("Enable and apply a supply region for dimension %d.", dimension);
        return false;
    }

    private boolean activate(SchematicPlacement p, boolean verify) {
        if (!BundledBaritone.worldReady()) {
            detail = "Automation is unavailable in this world.";
            return false;
        }
        File file = new File(job.schematic);
        if (!file.isFile()) {
            detail = "Schematic file is missing.";
            return false;
        }
        if (!verify && !PrinterConfig.ENABLED.getBooleanValue()) {
            detail = "Enable the existing Printer before starting.";
            return false;
        }
        world = mc.world;
        connection = mc.getConnection();
        placement = p;
        plan = null;
        lighting = false;
        torchSurvey = null;
        attempts.clear();
        attemptedChunks.clear();
        unreachableChunks.clear();
        consecutiveWorkFailures = 0;
        verifyOnly = verify;
        stocked = returning = verificationAttempted = false;
        rejectedWorkStands.clear();
        restockGoal = Collections.emptyMap();
        supply.reset(mc);
        stamp = System.nanoTime();
        initialPlaced = placed;
        estimate.reset(job.elapsedMs);
        rateStartMs = job.elapsedMs;
        rateStartBuildMs = job.buildMs;
        fileModified = file.lastModified();
        fileSize = file.length();
        ConstructionJob openingJob = job;
        hash = CompletableFuture.supplyAsync(() -> {
            String digest = checksum(file.toPath());
            return new AnalysisInput(digest, analysisIndex.find(openingJob, digest));
        });
        transition(job.sha256 == null ? PrinterPlusState.ANALYZING : PrinterPlusState.RECOVERING, "", false);
        return true;
    }

    private boolean validContext(SchematicPlacement p) {
        return mc.world != null && mc.player != null && job.dimension == mc.world.provider.getDimension()
                && job.world.equals(worldKey()) && p != null && p.isEnabled()
                && job.placement.equals(placementKey(p.toSourceJson()));
    }

    private String worldKey() {
        if (mc.isIntegratedServerRunning()) return "local:" + mc.getIntegratedServer().getFolderName();
        return mc.getCurrentServerData() == null ? "" : "server:" + mc.getCurrentServerData().serverIP.trim().toLowerCase(Locale.ROOT);
    }

    private static JsonObject placementKey(JsonObject raw) {
        if (raw == null) return null;
        JsonObject key = new JsonObject();
        for (String field : Arrays.asList("schematic", "origin", "rotation", "mirror", "enabled")) key.add(field, raw.get(field));
        JsonObject subregions = new JsonObject();
        JsonArray list = raw.getAsJsonArray("placements");
        if (list != null) {
            for (JsonElement element : list) {
                JsonObject row = element.getAsJsonObject();
                JsonObject item = row.getAsJsonObject("placement");
                JsonObject result = new JsonObject();
                for (String field : Arrays.asList("pos", "rotation", "mirror", "enabled")) result.add(field, item.get(field));
                subregions.add(row.get("name").getAsString(), result);
            }
        }
        key.add("subregions", subregions);
        key.add("layers", DataManager.getRenderLayerRange().toJson());
        return key;
    }

    private static String checksum(Path path) {
        try (InputStream in = Files.newInputStream(path)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = new byte[32768];
            int count;
            while ((count = in.read(bytes)) >= 0) digest.update(bytes, 0, count);
            return hex(digest.digest());
        } catch (Exception ex) {
            throw new CompletionException(ex);
        }
    }

    static String sha256(byte[] bytes) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            result.append(Character.forDigit((value >>> 4) & 15, 16));
            result.append(Character.forDigit(value & 15, 16));
        }
        return result.toString();
    }

    public void shutdown() {
        if (state.running()) halt(PrinterPlusState.PAUSED, "Printer+ paused because Minecraft is closing.");
    }

    public void stop() {
        if (job == null) return;
        if (plan != null) recordPlan();
        release();
        transition(PrinterPlusState.STOPPED, "Stopped by user.", true);
    }

    public void pause(String reason) {
        if (!state.running()) return;
        if (state == PrinterPlusState.PAUSING) return;
        transition(PrinterPlusState.PAUSING, reason, false);
        movement.release();
        PrinterController.INSTANCE.release(this);
        if (!supply.pending()) halt(PrinterPlusState.PAUSED, reason);
    }

    private void halt(PrinterPlusState next, String reason) {
        if (plan != null) recordPlan();
        release();
        transition(next, reason, true);
    }

    private void release() {
        movement.release();
        if (mc.world == world && mc.getConnection() == connection && connection != null
                && connection.getNetworkManager().isChannelOpen()) supply.close(mc);
        else supply.clearTransfer();
        waitingForScreen = waitingForSession = waitingForTask = false;
        PrinterController.INSTANCE.release(this);
        batch.clear();
        failedAtStand.clear();
        sentAtStand.clear();
        torches.clear();
        plan = null;
        lighting = false;
        torchSurvey = null;
        hash = null;
        placement = null;
        world = null;
        connection = null;
        scanChunk = null;
        scanState = null;
        target = null;
        plannedCoverage = 0;
        plannedTargets = Collections.emptyList();
        destination = null;
        container = null;
        goal = null;
        lastTravelPosition = null;
        demands = Collections.emptyList();
    }

    public synchronized void save() {
        if (job == null || job.sha256 == null) return;
        try {
            if (plan != null) recordPlan();
            job.saveCopies(analysisIndex.snapshot(job.id), jobFile);
            lastSave = System.nanoTime();
            if (!job.id.equals(indexedJob) && job.hasAnalysis()) {
                try {
                    analysisIndex.record(job);
                } catch (IOException ex) {
                    Litematica.logger.warn("Printer+ analysis index could not be saved: " + ex);
                }
                indexedJob = job.id;
            }
        } catch (IOException ex) {
            detail = "Could not save the job.";
            Litematica.logger.warn("Printer+ job save failed: " + ex);
            if (state.running()) {
                release();
                job.state = state = PrinterPlusState.ERROR;
                job.reason = detail;
            }
        }
    }

    boolean load() {
        if (state.running()) return false;
        try {
            try {
                job = ConstructionJob.load(jobFile);
                transition(PrinterPlusState.PAUSED, "Job loaded. Select its placement and press RESUME.", false);
            } catch (IOException ex) {
                job = ConstructionJob.load(jobFile.resolveSibling(jobFile.getFileName() + ".bak"));
                transition(PrinterPlusState.PAUSED, "Job recovered from backup. Press RESUME to recheck it.", false);
            }
        } catch (IOException ex) {
            detail = "Could not load the saved job.";
            return false;
        }
        return true;
    }

    private void transition(PrinterPlusState next, String reason, boolean persist) {
        stageAge = 0;
        lastPrinter = 0;
        lastProgress = 0;
        detail = reason;
        state = next;
        if (job != null) {
            job.state = next;
            job.reason = reason;
        }
        if (persist && (!next.running() || System.nanoTime() - lastSave >= 5_000_000_000L)) save();
    }

    private boolean anotherTaskIsUsingControls() {
        if (state == PrinterPlusState.ANALYZING || state == PrinterPlusState.RECOVERING || state == PrinterPlusState.VERIFY) return false;
        return (SchematicPrinter.INSTANCE.isPrinting() && !PrinterController.INSTANCE.owns(this))
                || (BundledBaritone.isWorking() && !movement.active());
    }

    private boolean manualMovement() {
        return mc.currentScreen == null && mc.inGameHasFocus && Display.isActive()
                && (GameSettings.isKeyDown(mc.gameSettings.keyBindForward) || GameSettings.isKeyDown(mc.gameSettings.keyBindBack)
                || GameSettings.isKeyDown(mc.gameSettings.keyBindLeft) || GameSettings.isKeyDown(mc.gameSettings.keyBindRight)
                || GameSettings.isKeyDown(mc.gameSettings.keyBindJump) || GameSettings.isKeyDown(mc.gameSettings.keyBindSneak));
    }

    private boolean waitForScreen() {
        if (state == PrinterPlusState.ANALYZING || state == PrinterPlusState.RECOVERING
                || state == PrinterPlusState.VERIFY || supply.ownsScreen(mc)) return false;
        if (state == PrinterPlusState.RESTOCK) {
            if (mc.currentScreen == null && mc.player.inventory.getItemStack().isEmpty()) return false;
            // The user replaced or still owns the current screen. Retry the same container afterward.
            if (supply.settleOnPause()) supply.close(mc);
            return true;
        }
        return mc.currentScreen instanceof GuiContainer || !mc.player.inventory.getItemStack().isEmpty();
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !state.running()) return;
        try {
            if (state == PrinterPlusState.PAUSING) {
                if (mc.world != world || mc.player == null || supply.settleOnPause()) halt(PrinterPlusState.PAUSED, detail);
                return;
            }
            String sessionFailure = sessionFailure();
            if (sessionFailure != null) {
                halt(PrinterPlusState.PAUSED, sessionFailure);
                return;
            }
            waitingForSession = !BundledBaritone.worldReady();
            if (waitingForSession) {
                // A provisional world-load event can arrive before Minecraft commits a new world.
                movement.hold();
                stamp = System.nanoTime();
                return;
            }
            if (manualMovement()) {
                pause("Manual movement paused the job.");
                return;
            }
            if (tick++ % 20 == 0) {
                File file = new File(job.schematic);
                if (placement != selected() || !validContext(placement) || file.length() != fileSize
                        || file.lastModified() != fileModified) {
                    pause("The schematic or placement changed.");
                    return;
                }
                if (!verifyOnly && !PrinterConfig.ENABLED.getBooleanValue()) {
                    pause("Enable the existing Printer before starting.");
                    return;
                }
            }
            long now = System.nanoTime();
            waitingForScreen = waitForScreen();
            if (waitingForScreen || mc.isGamePaused()) {
                if (movement.active()) movement.release();
                stamp = now;
                return;
            }
            waitingForTask = anotherTaskIsUsingControls();
            if (waitingForTask) {
                movement.release();
                lastTravelPosition = null;
                if (supply.pending() && supply.settleOnPause()) supply.close(mc);
                stamp = now;
                return;
            }
            long interval = Math.min(1000, (now - stamp) / 1000000);
            stamp = now;
            job.elapsedMs += interval;
            estimate.sample(job.elapsedMs, placed - initialPlaced);
            switch (state) {
                case MOVE: case RETURN: case SUPPLY_MOVE: job.movesMs += interval; break;
                case RESTOCK: job.suppliesMs += interval; break;
                case PLACE: case CHECK: job.buildMs += interval; break;
                case VERIFY: job.verificationMs += interval; break;
                default: break;
            }
            stageAge++;
            if (tick % (state == PrinterPlusState.ANALYZING || state == PrinterPlusState.RECOVERING ? 100 : 300) == 0) save();
            if (!state.running()) return;
            switch (state) {
                case RECOVERING: case ANALYZING: case VERIFY: scan(); break;
                case LIGHTING: surveyTorches(); break;
                case PLAN: chooseWork(); break;
                case SUPPLY_MOVE: case MOVE: case RETURN: travel(); break;
                case RESTOCK: restock(); break;
                case PLACE: case CHECK: build(); break;
                default: break;
            }
        } catch (RuntimeException ex) {
            Litematica.logger.warn("Printer+ job failed: " + ex);
            halt(PrinterPlusState.ERROR, "Job failed. See the game log.");
        }
    }

    private String sessionFailure() {
        if (mc.world == null || connection == null || !connection.getNetworkManager().isChannelOpen()) {
            return "Printer+ paused because the world connection closed.";
        }
        if (mc.world.provider.getDimension() != job.dimension) {
            return "Printer+ paused because the dimension changed.";
        }
        NetHandlerPlayClient currentConnection = mc.getConnection();
        if ((currentConnection != null && currentConnection != connection) || !job.world.equals(worldKey())) {
            return "Printer+ paused because the server or save changed.";
        }
        if (mc.world != world) {
            return "The client reloaded its world data. Check the placement before resuming.";
        }
        if (mc.player != null && (mc.player.isDead || mc.player.getHealth() <= 0)) {
            return "Printer+ paused because the player died.";
        }
        return null;
    }

    private void scan() {
        if (hash != null) {
            if (!hash.isDone()) return;
            AnalysisInput input = hash.join();
            hash = null;
            if (job.sha256 != null && !job.sha256.equals(input.digest)) {
                halt(PrinterPlusState.ERROR, "The schematic or placement changed.");
                return;
            }
            job.sha256 = input.digest;
            if (input.saved != null) {
                job.analyzedChunks = input.saved.analyzedChunks == null
                        ? new LinkedHashMap<>() : new LinkedHashMap<>(input.saved.analyzedChunks);
                job.partialAnalysis = input.saved.partialAnalysis;
                transition(PrinterPlusState.RECOVERING, "", false);
            }
            plan = new ConstructionPlan(mc, placement, job);
            save();
            if (!state.running()) return;
        }
        if (!plan.scan(mc)) return;
        for (ChunkPos missing : plan.unavailable) {
            if (!attemptedChunks.add(missing)) continue;
            scanState = state;
            scanChunk = missing;
            BlockPos visit = new BlockPos(missing.getXStart() + 8, mc.player.getPosition().getY(), missing.getZStart() + 8);
            move(visit, new GoalXZ(visit.getX(), visit.getZ()), PrinterPlusState.MOVE);
            return;
        }
        recordPlan();

        if (verifyOnly || plan.pending.isEmpty()) {
            if (job.missing == 0 && job.unknown == 0 && job.spawnProof && !verifyOnly) {
                lighting = true;
                torchSurvey = plan.torchSurvey();
                attempts.clear();
                rejectedWorkStands.clear();
                consecutiveWorkFailures = 0;
                transition(PrinterPlusState.LIGHTING, "", true);
            }
            else if (job.missing == 0 && job.unknown == 0) halt(PrinterPlusState.COMPLETE, "Build verified.");
            else if (verifyOnly) halt(PrinterPlusState.PAUSED, "Verification found missing or unknown blocks.");
            else halt(PrinterPlusState.PAUSED, "Some schematic chunks could not be verified.");
            return;
        }
        transition(PrinterPlusState.PLAN, "", true);
    }

    private void surveyTorches() {
        if (!torchSurvey.scan(mc, plan)) return;
        torchSurvey = null;
        transition(PrinterPlusState.PLAN, "", true);
    }

    private void chooseWork() {
        if (plan.pending.isEmpty()) {
            if (lighting) halt(PrinterPlusState.COMPLETE, "Build and torch lighting finished.");
            else beginVerification();
            return;
        }
        List<ConstructionPlan.Target> ready = new ArrayList<>();
        List<ConstructionPlan.Target> needs = new ArrayList<>();
        PlacementStock stock = placementStock();
        boolean hotbarBlocked = false;
        ConstructionPlan.Target unloaded = null;
        for (ConstructionPlan.Target candidate : plan.order(mc, job)) {
            boolean exhausted = attempts.getOrDefault(candidate.pos, 0) >= 3;
            if (!ConstructionPlan.loaded(mc, candidate.pos)) {
                if (!exhausted && unloaded == null && !unreachableChunks.contains(new ChunkPos(candidate.pos))) unloaded = candidate;
                continue;
            }
            if (candidate.matches(mc)) {
                plan.pending.remove(candidate.pos);
                if (!lighting) plan.confirm(candidate.pos);
                attempts.remove(candidate.pos);
                job.deferredPlacements.remove(candidate.pos.toLong());
                consecutiveWorkFailures = 0;
                updateProgress();
                continue;
            }
            if (lighting && !candidate.canPlace(mc)) {
                plan.pending.remove(candidate.pos);
                continue;
            }
            if (exhausted || candidate.material.isEmpty() || !candidate.canPlace(mc)) continue;
            if (stock.canPlace(candidate)) {
                ready.add(candidate);
                if (ready.size() >= 32) break;
            } else if (!stock.canRestock(candidate)) {
                hotbarBlocked = true;
            } else if (plan.includeSupplyCandidate(job, needs, candidate)) {
                needs.add(candidate);
            }
        }
        if (!ready.isEmpty()) {
            // Prefer finishing reachable work within the current batch before shopping for a better stand.
            ConstructionPlan.Target first = ready.get(0);
            BlockPos feet = mc.player.getPosition();
            if (mc.player.onGround && !rejectedWorkStands.contains(feet)) {
                for (ConstructionPlan.Target candidate : plan.nearby(feet, (int) Math.ceil(buildReach()))) {
                    if (plan.inBatch(job, first, candidate) && attempts.getOrDefault(candidate.pos, 0) < 3
                            && stock.canPlace(candidate) && withinBuildReach(candidate) && candidate.canPlace(mc)) {
                        target = candidate;
                        prepareBatch();
                        return;
                    }
                }
            }
            beginBuild(ready);
        } else if (!needs.isEmpty()) {
            demands = needs;
            restockGoal = plan.supplyGoal(mc, job, demands);
            recordShortages();
            if (restockGoal.isEmpty()) {
                halt(PrinterPlusState.WAITING_FOR_MATERIALS, "No usable inventory space for required materials.");
                return;
            }
            supplyProblems.clear();
            retriedContainers.clear();
            stocked = false;
            supply.reset(mc);
            chooseSupply();
        } else if (hotbarBlocked) {
            halt(PrinterPlusState.WAITING_FOR_MATERIALS, "No usable inventory space for required materials.");
        } else if (unloaded != null) {
            target = unloaded;
            BlockPos pos = unloaded.pos;
            move(pos, new GoalXZ(pos.getX(), pos.getZ()), PrinterPlusState.MOVE);
        } else if (lighting) {
            if (plan.pending.isEmpty()) halt(PrinterPlusState.COMPLETE, "Build and torch lighting finished.");
            else halt(PrinterPlusState.PAUSED, "Some torch positions could not be reached or placed.");
        } else if (!verificationAttempted) {
            beginVerification();
        } else if (!plan.pending.isEmpty()) {
            halt(PrinterPlusState.PAUSED, BLOCKED_WORK);
        }
    }

    private void beginVerification() {
        verificationAttempted = true;
        plan = new ConstructionPlan(mc, placement, job);
        attemptedChunks.clear();
        unreachableChunks.clear();
        transition(PrinterPlusState.VERIFY, "", true);
    }

    private void chooseSupply() {
        boolean ready = hasMaterialForDemand();
        boolean fulfilled = restockGoal.entrySet().stream().allMatch(entry ->
                plan.stockById(mc, job, entry.getKey()) >= entry.getValue());
        if (stocked && ready && fulfilled) {
            returnToConstruction();
            return;
        }
        container = supply.choose(mc, job);
        rejectedStands.clear();
        if (container == null) {
            if (stocked && ready) {
                returnToConstruction();
                return;
            }
            BlockPos discovery = supply.discover(mc, job);
            if (discovery == null) {
                recordShortages();
                halt(PrinterPlusState.WAITING_FOR_MATERIALS, supplyFailure());
            } else {
                move(discovery, new GoalXZ(discovery.getX(), discovery.getZ()), PrinterPlusState.SUPPLY_MOVE);
            }
        } else if (reachableChest(container, mc.player.getPosition(), true)) {
            transition(PrinterPlusState.RESTOCK, "", true);
        } else {
            approachContainer();
        }
    }

    private String supplyFailure() {
        if (supplyProblems.contains(SupplyManager.Transfer.INTERRUPTED)) {
            return "A supply transfer could not be confirmed.";
        }
        if (supplyProblems.contains(SupplyManager.Transfer.FULL)) {
            return "No usable inventory space for required materials.";
        }
        if (supplyProblems.contains(SupplyManager.Transfer.UNOPENABLE)) {
            return "A registered supply container could not be reached or opened.";
        }
        if (supplyProblems.contains(SupplyManager.Transfer.UNSYNCED)) {
            return "The server did not send the supply container inventory.";
        }
        if (supplyProblems.contains(SupplyManager.Transfer.EXHAUSTED)) {
            return "Opened supply containers lacked the required item or variant.";
        }
        if (supply.hasUnregisteredChestHalf()) {
            return "Register both blocks of the double chest.";
        }
        if (supply.hasUnloadedChestNeighbor()) {
            return "A supply chest borders an unloaded chunk. Move closer and resume.";
        }
        return "No usable chest or shulker box was found in the registered supply regions.";
    }

    private void returnToConstruction() {
        job.trips++;
        returning = true;
        job.missingMaterials.clear();
        supply.close(mc);
        transition(PrinterPlusState.PLAN, "", true);
    }

    private void approachContainer() {
        BlockPos stand = rejectedStands.size() < 3 ? findChestStand(container) : null;
        if (stand == null) {
            supplyProblems.add(SupplyManager.Transfer.UNOPENABLE);
            supply.reject(container);
            container = null;
            transition(PrinterPlusState.RESTOCK, "", false);
        } else {
            move(stand, new GoalBlock(stand), PrinterPlusState.SUPPLY_MOVE);
        }
    }

    private boolean hasMaterialForDemand() {
        PlacementStock stock = placementStock();
        return demands.stream().anyMatch(stock::canPlace);
    }

    private PlacementStock placementStock() {
        return new PlacementStock(mc.player.inventory.mainInventory, job.protectedSlots, PrinterConfig.SWAP_SLOTS_QUEUE,
                stack -> plan.isConstructionMaterial(job, stack));
    }

    private boolean usablePrinterSlot(int slot) {
        if (job.protectedSlots.contains(slot)) return false;
        ItemStack stack = mc.player.inventory.getStackInSlot(slot);
        return slot >= 9 || stack.isEmpty() || plan.isConstructionMaterial(job, stack);
    }

    private void restock() {
        if (container == null) {
            chooseSupply();
            return;
        }
        SupplyManager.Transfer status = supply.transfer(mc, job, container, restockGoal, plan);
        if (status == SupplyManager.Transfer.BUSY || status == SupplyManager.Transfer.OPENING) return;
        stocked |= supply.moved();
        supplyProblems.add(status);
        if (status == SupplyManager.Transfer.INTERRUPTED) job.failedAttempts++;
        supply.close(mc);
        if (status == SupplyManager.Transfer.UNOPENABLE) {
            rejectedStands.add(mc.player.getPosition());
            approachContainer();
            return;
        }
        if ((status == SupplyManager.Transfer.UNSYNCED || status == SupplyManager.Transfer.INTERRUPTED)
                && retriedContainers.add(container)) return;
        supply.reject(container);
        chooseSupply();
    }

    private void beginBuild(List<ConstructionPlan.Target> ready) {
        WorkStand stand = WorkStand.choose(mc, plan, job, ready, rejectedWorkStands, buildReach());
        if (stand == null) {
            target = ready.get(0);
            failedTarget();
            return;
        }
        target = stand.first;
        BlockPos feet = stand.position;
        if (feet.equals(mc.player.getPosition())) {
            prepareBatch();
            return;
        }
        move(feet, new GoalBlock(feet), returning ? PrinterPlusState.RETURN : PrinterPlusState.MOVE);
        plannedCoverage = stand.reachable;
        plannedTargets = ready;
    }

    private double buildReach() {
        return Math.min(mc.playerController.getBlockReachDistance() - .25, PrinterConfig.PLACE_DISTANCE.getIntegerValue());
    }

    private boolean withinBuildReach(ConstructionPlan.Target candidate) {
        return WorkStand.canReach(mc, mc.player.getPositionVector(), candidate, buildReach());
    }

    private boolean reachableChest(BlockPos chest, BlockPos feet, boolean atPlayer) {
        Vec3d eyes = atPlayer ? mc.player.getPositionEyes(1)
                : new Vec3d(feet).add(0.5, mc.player.getEyeHeight(), 0.5);
        Vec3d center = new Vec3d(chest).add(0.5, 0.5, 0.5);
        double reach = mc.playerController.getBlockReachDistance() - 0.1;
        if (center.squareDistanceTo(eyes) > reach * reach) return false;
        RayTraceResult hit = mc.world.rayTraceBlocks(eyes, center, false, true, false);
        return hit != null && chest.equals(hit.getBlockPos());
    }

    private BlockPos findChestStand(BlockPos block) {
        List<BlockPos> candidates = new ArrayList<>();
        double range = mc.playerController.getBlockReachDistance() - 0.1;
        for (BlockPos cursor : BlockPos.getAllInBox(block.add(-3, -2, -3), block.add(3, 1, 3))) {
            if (rejectedStands.contains(cursor) || cursor.equals(block) || cursor.up().equals(block)
                    || !ConstructionPlan.loaded(mc, cursor)
                    || !mc.world.getBlockState(cursor.down()).isTopSolid()
                    || !mc.world.getBlockState(cursor).getMaterial().isReplaceable()
                    || !mc.world.getBlockState(cursor.up()).getMaterial().isReplaceable()) continue;
            if (cursor.distanceSq(block) <= range * range && reachableChest(block, cursor, false)) {
                candidates.add(cursor.toImmutable());
            }
        }
        return candidates.stream().min(Comparator.comparing((BlockPos feet) -> feet.getY() != block.getY())
                .thenComparingDouble(mc.player.getPosition()::distanceSq)).orElse(null);
    }

    private void move(BlockPos to, Goal next, PrinterPlusState moving) {
        destination = to;
        loadingDestination = next instanceof GoalXZ;
        chunkArrivalTicks = 0;
        plannedCoverage = 0;
        plannedTargets = Collections.emptyList();
        lastTravelPosition = mc.player.getPositionVector();
        job.movementDestination = to.toLong();
        job.movementStage = moving;
        // Chunk discovery used to target a vertical column, so a route on the ground could win
        // even if the construction platform and the relevant chunk were at the same altitude.
        goal = loadingDestination ? new GoalNear(to, 4) : next;
        transition(moving, "", true);
    }

    private void travel() {
        Vec3d now = mc.player.getPositionVector();
        if (lastTravelPosition != null) job.movementDistance += now.distanceTo(lastTravelPosition);
        lastTravelPosition = now;
        boolean supplyTrip = state == PrinterPlusState.SUPPLY_MOVE;
        boolean loading = loadingDestination;
        PrinterPlusMovement.Result result;
        boolean canInteract = !loading && supplyTrip && container != null
                && !rejectedStands.contains(mc.player.getPosition())
                && reachableChest(container, mc.player.getPosition(), true);
        if (canInteract || (loading && ConstructionPlan.loaded(mc, destination))
                || (!loading && !supplyTrip && canStartBuildHere())) {
            movement.release();
            result = PrinterPlusMovement.Result.ARRIVED;
        } else {
            result = movement.move(mc, goal);
            if (loading && result == PrinterPlusMovement.Result.ARRIVED && !ConstructionPlan.loaded(mc, destination)) {
                if (++chunkArrivalTicks < 40) return;
                result = PrinterPlusMovement.Result.BLOCKED;
            }
        }
        if (result == PrinterPlusMovement.Result.MOVING) return;
        if (result == PrinterPlusMovement.Result.UNAVAILABLE) {
            pause("Baritone has not initialized.");
            return;
        }
        if (result == PrinterPlusMovement.Result.INTERRUPTED) {
            waitingForTask = true;
            lastTravelPosition = null;
            return;
        }
        if (supplyTrip) {
            if (loading) {
                container = null;
                chooseSupply();
            } else if (result == PrinterPlusMovement.Result.ARRIVED && reachableChest(container, mc.player.getPosition(), true)) {
                transition(PrinterPlusState.RESTOCK, "", true);
            } else {
                rejectedStands.add(destination);
                approachContainer();
            }
        } else if (scanChunk != null) {
            if (result == PrinterPlusMovement.Result.ARRIVED) plan.retry(scanChunk);
            else unreachableChunks.add(scanChunk);
            scanChunk = null;
            transition(scanState, "", true);
            scanState = null;
        } else if (result != PrinterPlusMovement.Result.ARRIVED) {
            if (!loading && canStartBuildHere()) prepareBatch();
            else {
                if (loading) unreachableChunks.add(new ChunkPos(destination));
                else rejectedWorkStands.add(destination);
                failedTarget();
            }
        } else if (loading) {
            transition(PrinterPlusState.PLAN, "", false);
        } else {
            prepareBatch();
        }
    }

    private boolean canStartBuildHere() {
        BlockPos feet = mc.player.getPosition();
        if (plannedCoverage == 0 || !mc.player.onGround || rejectedWorkStands.contains(feet)
                || !withinBuildReach(target) || !target.canPlace(mc)) return false;
        // Keep the planned yield. Merely reaching one block is not a reason to interrupt the walk.
        int covered = 0;
        PlacementStock stock = placementStock();
        for (ConstructionPlan.Target candidate : plannedTargets) {
            if (plan.pending.get(candidate.pos) != candidate || !stock.canPlace(candidate)
                    || !plan.inBatch(job, target, candidate) || !withinBuildReach(candidate) || !candidate.canPlace(mc)) continue;
            if (++covered >= plannedCoverage) return true;
        }
        return false;
    }

    private void prepareBatch() {
        BlockPos feet = mc.player.getPosition();
        PlacementStock stock = placementStock();
        batch.clear();
        if (withinBuildReach(target) && stock.canPlace(target)) batch.put(target.pos, target);
        for (ConstructionPlan.Target candidate : plan.nearby(feet, (int) Math.ceil(buildReach()))) {
            if (batch.size() >= 96) break;
            if (candidate.material.isEmpty() || attempts.getOrDefault(candidate.pos, 0) >= 3
                    || !plan.inBatch(job, target, candidate) || !withinBuildReach(candidate) || !stock.canPlace(candidate)) continue;
            batch.put(candidate.pos, candidate);
        }
        if (batch.values().stream().noneMatch(candidate -> candidate.canPlace(mc))) {
            batch.clear();
            if (!ConstructionPlan.loaded(mc, target.pos)) unreachableChunks.add(new ChunkPos(target.pos));
            else if (stock.canPlace(target) && target.canPlace(mc)) {
                rejectedWorkStands.add(feet);
                failedTarget();
                return;
            }
            transition(PrinterPlusState.PLAN, "", false);
            return;
        }
        if (!PrinterController.INSTANCE.reserve(this, plan.schematic)) {
            waitingForTask = true;
            transition(PrinterPlusState.PLAN, "", false);
            return;
        }
        failedAtStand.clear();
        sentAtStand.clear();
        batchMaterial = target.materialId;
        returning = false;
        job.returnStand = feet.toLong();
        job.workStops++;
        job.region = target.pos.toLong();
        plan.beginBatch(target.pos);
        transition(PrinterPlusState.PLACE, "", true);
    }

    private void build() {
        if (!PrinterController.INSTANCE.owns(this)) {
            torches.clear();
            batch.clear();
            transition(PrinterPlusState.PLAN, "", false);
            return;
        }
        SchematicPrinter printer = SchematicPrinter.INSTANCE;
        int changed = 0;
        Iterator<ConstructionPlan.Target> it = batch.values().iterator();
        while (it.hasNext()) {
            ConstructionPlan.Target t = it.next();
            if (!awaiting(printer, t.pos) && t.matches(mc)) {
                plan.pending.remove(t.pos);
                if (lighting) job.torchesPlaced++;
                else plan.confirm(t.pos);
                job.deferredPlacements.remove(t.pos.toLong());
                attempts.remove(t.pos);
                sentAtStand.remove(t.pos);
                it.remove();
                changed++;
            }
        }
        if (changed != 0) {
            lastProgress = stageAge;
            consecutiveWorkFailures = 0;
            if (!lighting) placed += changed;
            failedAtStand.clear();
            verificationAttempted = false;
            rejectedWorkStands.clear();
            updateProgress();
        }
        if (batch.isEmpty()) {
            finishBatch(false);
            return;
        }
        if (stageAge - lastProgress >= Math.max(45, PrinterConfig.TIMEOUT.getIntegerValue())) {
            finishBatch(true);
            return;
        }
        if (stageAge < lastPrinter) return;
        if (lighting && batch.keySet().stream().anyMatch(t -> awaiting(printer, t) && awaitingPlacementResult(t))) return;
        Map<String, List<BlockPos>> ready = new LinkedHashMap<>();
        PlacementStock stock = placementStock();
        for (ConstructionPlan.Target candidate : batch.values()) {
            if (candidate.material.isEmpty() || failedAtStand.contains(candidate.pos)
                    || sentAtStand.containsKey(candidate.pos) || !stock.canPlace(candidate)
                    || !candidate.canPlace(mc)) continue;
            if (!withinBuildReach(candidate)) {
                failedAtStand.add(candidate.pos);
                continue;
            }
            ready.computeIfAbsent(candidate.materialId, key -> new ArrayList<>()).add(candidate.pos);
        }
        if (ready.isEmpty()) {
            if (batch.keySet().stream().noneMatch(t -> awaiting(printer, t) || awaitingPlacementResult(t))) {
                finishBatch(!failedAtStand.isEmpty() || !sentAtStand.isEmpty());
            }
            return;
        }
        if (!ready.containsKey(batchMaterial)) batchMaterial = ready.keySet().iterator().next();
        List<BlockPos> targets = ready.get(batchMaterial);
        state = PrinterPlusState.PLACE;
        lastPrinter = stageAge + PrinterConfig.PLACE_DELAY.getIntegerValue() + 1;
        List<BlockPos> sent = new ArrayList<>();
        if (lighting) {
            for (BlockPos pos : targets) {
                if (torches.place(mc, pos, this::usablePrinterSlot)) {
                    sent.add(pos);
                    break;
                }
            }
            if (sent.isEmpty()) failedAtStand.addAll(targets);
        } else {
            // Try another material at this stand if the current material has no valid clicks.
            printer.printTargets(mc.world, mc.player, mc.player.getPositionVector(), targets,
                    this::usablePrinterSlot, sent::add);
            if (sent.isEmpty()) {
                failedAtStand.addAll(targets);
                for (Map.Entry<String, List<BlockPos>> group : ready.entrySet()) {
                    if (group.getKey().equals(batchMaterial)) continue;
                    printer.printTargets(mc.world, mc.player, mc.player.getPositionVector(), group.getValue(),
                            this::usablePrinterSlot, sent::add);
                    if (!sent.isEmpty()) {
                        batchMaterial = group.getKey();
                        break;
                    }
                    failedAtStand.addAll(group.getValue());
                }
            }
        }
        for (BlockPos pos : sent) sentAtStand.put(pos, stageAge);
        state = PrinterPlusState.CHECK;
        job.state = state;
    }

    private boolean awaiting(SchematicPrinter printer, BlockPos pos) {
        return lighting ? torches.awaiting(pos) : printer.isAwaitingServer(pos);
    }

    private boolean awaitingPlacementResult(BlockPos pos) {
        Integer sent = sentAtStand.get(pos);
        return sent != null && stageAge - sent < Math.max(6, PrinterConfig.TIMEOUT.getIntegerValue());
    }

    private void finishBatch(boolean stalled) {
        if (stalled) {
            rejectedWorkStands.add(mc.player.getPosition());
            if (lastProgress == 0 && job.returnStand != null) rejectedWorkStands.add(BlockPos.fromLong(job.returnStand));
            SchematicPrinter printer = SchematicPrinter.INSTANCE;
            for (ConstructionPlan.Target pending : batch.values()) {
                if (failedAtStand.contains(pending.pos) || sentAtStand.containsKey(pending.pos) || awaiting(printer, pending.pos)) {
                    defer(pending.pos);
                }
            }
            if (lastProgress == 0 && pauseAfterWorkFailures()) return;
        }
        torches.clear();
        PrinterController.INSTANCE.release(this);
        sentAtStand.clear();
        transition(PrinterPlusState.PLAN, "", true);
        batch.clear();
    }

    private void defer(BlockPos pos) {
        attempts.merge(pos, 1, Integer::sum);
        job.deferredPlacements.merge(pos.toLong(), 1, Integer::sum);
        job.failedAttempts++;
    }

    private void failedTarget() {
        if (target != null) defer(target.pos);
        if (!pauseAfterWorkFailures()) transition(PrinterPlusState.PLAN, "", true);
    }

    private boolean pauseAfterWorkFailures() {
        if (++consecutiveWorkFailures < MAX_WORK_FAILURES_WITHOUT_PROGRESS) return false;
        halt(PrinterPlusState.PAUSED, BLOCKED_WORK);
        return true;
    }

    private void updateProgress() {
        job.correct = plan.correct;
        if (!lighting) job.missing = plan.pending.size();
    }

    private void recordPlan() {
        updateProgress();
        job.unknown = plan.unknown;
        job.confirmedChunks = plan.confirmedSnapshot();
        job.partialAnalysis = plan.analysisCheckpoint();
        job.unconfirmedChunks = plan.unknownSnapshot();
        job.requiredMaterials = new LinkedHashMap<>(plan.requiredMaterials);
        job.planCheckpoint = plan.checkpoint(job);
    }

    private void recordShortages() {
        Map<String, Integer> needed = new LinkedHashMap<>();
        Map<String, ItemStack> material = new LinkedHashMap<>();
        for (ConstructionPlan.Target t : demands) {
            String key = ConstructionPlan.materialKey(t.material);
            material.put(key, t.material);
            needed.merge(key, Math.max(1, t.material.getCount()), Integer::sum);
        }
        job.missingMaterials.clear();
        for (Map.Entry<String, Integer> entry : needed.entrySet()) {
            ItemStack stack = material.get(entry.getKey());
            int shortage = entry.getValue() - plan.stock(mc, job, stack);
            if (shortage > 0) job.missingMaterials.merge(stack.getDisplayName(), shortage, Integer::sum);
        }
    }

    List<String> movementLines() {
        List<String> lines = new ArrayList<>();
        lines.add(PrinterPlusText.t("Current Movement") + " " + (movement.active() ? "Baritone" : "—"));
        BlockPos target = destination;
        if (target == null && job != null && job.movementDestination != null) target = BlockPos.fromLong(job.movementDestination);
        if (target != null) {
            lines.add(PrinterPlusText.t("Destination") + " " + target.getX() + ", " + target.getY() + ", " + target.getZ());
            if (mc.player != null && world == mc.world) {
                lines.add(PrinterPlusText.format("Remaining Distance %.1f m", mc.player.getDistance(target.getX() + .5, target.getY(), target.getZ() + .5)));
            }
        }
        lines.add(PrinterPlusText.t("Movement Status") + " " + PrinterPlusText.t(state.name()));
        return lines;
    }

    public List<String> statusLines() {
        List<String> lines = new ArrayList<>();
        lines.add("Printer+ | " + PrinterPlusText.t(state.name()));
        if (lighting && state != PrinterPlusState.LIGHTING) lines.add(PrinterPlusText.t("Torch spawn-proofing"));
        if (job != null) {
            int total = job.correct + job.missing + job.unknown;
            String progress = total == 0 ? "—" : String.format(Locale.ROOT, "%.1f%%", job.correct * 100.0 / total);
            lines.add(job.name + " | " + progress);
            if (movement.active()) lines.addAll(movementLines());
            lines.add(PrinterPlusText.format("Correct %d | Missing %d | Unknown %d", job.correct, job.missing, job.unknown));
            if (job.spawnProof) lines.add(PrinterPlusText.format("Torches placed: %d", job.torchesPlaced));
            lines.add(PrinterPlusText.format("Supply trips %d | Elapsed %ds", job.trips, job.elapsedMs / 1000));
            int confirmed = placed - initialPlaced;
            long runtime = job.elapsedMs - rateStartMs;
            long building = job.buildMs - rateStartBuildMs;
            double jobRate = runtime > 0 ? confirmed * 1000.0 / runtime : 0;
            if (confirmed > 0 && building > 0) {
                lines.add(PrinterPlusText.format("Placing %.2f | Overall %.2f blocks/s", confirmed * 1000.0 / building, jobRate));
            }
            long remaining = state == PrinterPlusState.COMPLETE ? 0
                    : state.running() && !lighting && job.unknown == 0
                    ? estimate.seconds(job.elapsedMs, placed - initialPlaced, job.missing) : -1;
            lines.add(remaining < 0 ? PrinterPlusText.t("ETA unavailable")
                    : PrinterPlusText.format("Estimated remaining %ds", remaining));
            if (target != null) lines.add(PrinterPlusText.format("Section %s | Material %s",
                    target.pos.toString(), target.material.getDisplayName()));
            if (!job.missingMaterials.isEmpty()) {
                StringBuilder materials = new StringBuilder();
                for (Map.Entry<String, Integer> item : job.missingMaterials.entrySet()) {
                    if (materials.length() > 0) materials.append(", ");
                    if (materials.length() > 90) { materials.append("…"); break; }
                    materials.append(item.getKey()).append(" ×").append(item.getValue());
                }
                lines.add(PrinterPlusText.format("Materials needed: %s", materials));
            }
        }
        if (waitingForScreen) lines.add(PrinterPlusText.t("Waiting for the screen to close. The job resumes automatically."));
        if (waitingForSession) lines.add(PrinterPlusText.t("Waiting for the current world to become ready."));
        if (waitingForTask) lines.add(PrinterPlusText.t("Waiting for the active Baritone or Printer task to finish."));
        if (state == PrinterPlusState.ANALYZING || state == PrinterPlusState.RECOVERING) {
            if (plan == null) lines.add(PrinterPlusText.t("Checking the schematic file."));
            else lines.add(PrinterPlusText.format("Schematic chunks analyzed: %d", plan.analyzedChunks()));
        }
        if (!detail.isEmpty()) lines.add(PrinterPlusText.t(detail));
        return lines;
    }
}
