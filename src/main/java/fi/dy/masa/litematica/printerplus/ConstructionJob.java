package fi.dy.masa.litematica.printerplus;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.util.math.BlockPos;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.UUID;

final class ConstructionJob {
    enum Mode { BALANCED, LAYER, REGION, MATERIAL, MAPART }

    int format = 1;
    String id = UUID.randomUUID().toString();
    String world;
    int dimension;
    String schematic;
    String sha256;
    String name;
    JsonObject placement;
    List<SupplyRegion> regions = new ArrayList<>();
    List<Integer> protectedSlots = new ArrayList<>();
    Mode mode = Mode.BALANCED;
    boolean spawnProof;
    int torchesPlaced;
    Long movementDestination;
    PrinterPlusState movementStage;
    Long returnStand;
    double movementDistance;
    JsonObject planCheckpoint;
    Map<String, long[]> analyzedChunks = new LinkedHashMap<>();
    PartialAnalysis partialAnalysis;
    Map<Long, Integer> deferredPlacements = new LinkedHashMap<>();
    int workStops;
    PrinterPlusState state = PrinterPlusState.IDLE;
    String reason = "";
    Map<String, long[]> confirmedChunks = new LinkedHashMap<>();
    List<String> unconfirmedChunks = new ArrayList<>();
    Map<String, Integer> requiredMaterials = new LinkedHashMap<>();
    Map<String, Integer> missingMaterials = new LinkedHashMap<>();
    int correct;
    int missing;
    int unknown;
    long region;
    int trips;
    int containerOpens;
    int failedAttempts;
    long elapsedMs;
    long movesMs;
    long suppliesMs;
    long buildMs;
    long verificationMs;

    static final class PartialAnalysis {
        String chunk;
        int nextBox;
        Long nextPosition;
        long[] visited;
        long[] blocks;
    }

    static final class SupplyRegion {
        String name;
        int dimension;
        boolean enabled;
        long start;
        long end;

        SupplyRegion(String name, int dimension, BlockPos start, BlockPos end, boolean enabled) {
            this.name = name;
            this.dimension = dimension;
            this.start = start.toLong();
            this.end = end.toLong();
            this.enabled = enabled;
        }

        BlockPos first() { return BlockPos.fromLong(start); }
        BlockPos last() { return BlockPos.fromLong(end); }
        boolean isEnabledIn(int dimension) { return enabled && this.dimension == dimension; }

        boolean contains(BlockPos pos) {
            BlockPos a = first();
            BlockPos b = last();
            return enabled && between(pos.getX(), a.getX(), b.getX()) && between(pos.getY(), a.getY(), b.getY())
                    && between(pos.getZ(), a.getZ(), b.getZ());
        }

        private static boolean between(int n, int a, int b) {
            return n >= Math.min(a, b) && n <= Math.max(a, b);
        }
    }

    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();

    boolean hasAnalysis() {
        return partialAnalysis != null || analyzedChunkCount() > 0;
    }

    int analyzedChunkCount() { return analyzedChunks == null ? 0 : analyzedChunks.size(); }

    static ConstructionJob load(Path path) throws IOException {
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            ConstructionJob job = JSON.fromJson(reader, ConstructionJob.class);
            if (job == null || job.format != 1 || job.id == null || job.world == null
                    || job.placement == null || job.regions == null || job.protectedSlots == null || job.mode == null
                    || job.schematic == null || job.sha256 == null) {
                throw new IOException("Invalid Printer+ job");
            }
            UUID.fromString(job.id);
            return job;
        } catch (RuntimeException ex) {
            throw new IOException("Invalid Printer+ job", ex);
        }
    }

    void save(Path path) throws IOException {
        save(path, JSON.toJson(this).getBytes(StandardCharsets.UTF_8));
    }

    void saveCopies(Path archive, Path latest) throws IOException {
        byte[] data = JSON.toJson(this).getBytes(StandardCharsets.UTF_8);
        save(archive, data);
        save(latest, data);
    }

    private static void save(Path path, byte[] data) throws IOException {
        Files.createDirectories(path.getParent());
        Path temp = Files.createTempFile(path.getParent(), "printerplus-", ".tmp");
        Path backup = path.resolveSibling(path.getFileName() + ".bak");
        try {
            Files.write(temp, data);
            if (Files.exists(path)) {
                Path backupTemp = Files.createTempFile(path.getParent(), "backup-", ".tmp");
                try {
                    Files.copy(path, backupTemp, StandardCopyOption.REPLACE_EXISTING);
                    replace(backupTemp, backup);
                } finally {
                    Files.deleteIfExists(backupTemp);
                }
            }
            replace(temp, path);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    static void replace(Path temp, Path path) throws IOException {
        try {
            Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
