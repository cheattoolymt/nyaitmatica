package fi.dy.masa.litematica.printerplus;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

final class PrinterPlusSettings {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    static final PrinterPlusSettings DEFAULTS = new PrinterPlusSettings(Collections.emptyList(), Collections.emptyList(),
            ConstructionJob.Mode.BALANCED, false);

    final List<ConstructionJob.SupplyRegion> regions;
    final List<Integer> protectedSlots;
    final ConstructionJob.Mode mode;
    final boolean spawnProof;

    PrinterPlusSettings(List<ConstructionJob.SupplyRegion> regions, List<Integer> protectedSlots,
                        ConstructionJob.Mode mode, boolean spawnProof) {
        this.regions = Collections.unmodifiableList(new ArrayList<>(regions));
        this.protectedSlots = Collections.unmodifiableList(new ArrayList<>(protectedSlots));
        this.mode = mode;
        this.spawnProof = spawnProof;
    }

    static PrinterPlusSettings load(Path jobFile, String world) throws IOException {
        try (Reader reader = Files.newBufferedReader(file(jobFile, world), StandardCharsets.UTF_8)) {
            PrinterPlusSettings value = JSON.fromJson(reader, PrinterPlusSettings.class);
            if (value == null || value.regions == null || value.protectedSlots == null || value.mode == null
                    || value.regions.stream().anyMatch(region -> region == null || region.name == null)
                    || value.protectedSlots.stream().anyMatch(slot -> slot == null || slot < 0 || slot > 35)) {
                throw new IOException("Invalid Printer+ settings");
            }
            return new PrinterPlusSettings(value.regions, value.protectedSlots, value.mode, value.spawnProof);
        } catch (NoSuchFileException ex) {
            return fromLegacyJob(jobFile, world);
        } catch (RuntimeException ex) {
            throw new IOException("Invalid Printer+ settings", ex);
        }
    }

    private static PrinterPlusSettings fromLegacyJob(Path path, String world) {
        ConstructionJob job;
        try {
            job = ConstructionJob.load(path);
        } catch (IOException ex) {
            try {
                job = ConstructionJob.load(path.resolveSibling(path.getFileName() + ".bak"));
            } catch (IOException ignored) {
                return DEFAULTS;
            }
        }
        return world.equals(job.world)
                ? new PrinterPlusSettings(job.regions, job.protectedSlots, job.mode, job.spawnProof) : DEFAULTS;
    }

    void save(Path jobFile, String world) throws IOException {
        Path file = file(jobFile, world);
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "settings-", ".tmp");
        try {
            Files.write(temp, JSON.toJson(this).getBytes(StandardCharsets.UTF_8));
            ConstructionJob.replace(temp, file);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static Path file(Path jobFile, String world) {
        UUID id = UUID.nameUUIDFromBytes(world.getBytes(StandardCharsets.UTF_8));
        return jobFile.resolveSibling("printerplus-settings").resolve(id + ".json");
    }
}
