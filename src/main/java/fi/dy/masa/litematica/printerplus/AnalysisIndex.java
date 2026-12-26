package fi.dy.masa.litematica.printerplus;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** Maps a checked schematic and placement to an existing, atomically saved job snapshot. */
final class AnalysisIndex {
    private final Path latestJob;

    AnalysisIndex(Path latestJob) {
        this.latestJob = latestJob;
    }

    Path snapshot(String jobId) {
        return latestJob.getParent().resolve("printerplus-jobs").resolve(jobId + ".json");
    }

    private Path entry(ConstructionJob job, String schematicHash) {
        JsonObject key = new JsonObject();
        key.addProperty("world", job.world);
        key.addProperty("dimension", job.dimension);
        key.addProperty("schematicHash", schematicHash);
        key.add("placement", sorted(job.placement));
        String name = PrinterPlusController.sha256(key.toString().getBytes(StandardCharsets.UTF_8));
        return latestJob.getParent().resolve("printerplus-analysis").resolve(name + ".txt");
    }

    private static JsonObject sorted(JsonObject object) {
        JsonObject result = new JsonObject();
        Map<String, JsonElement> fields = new TreeMap<>();
        for (Map.Entry<String, JsonElement> field : object.entrySet()) fields.put(field.getKey(), field.getValue());
        fields.forEach((name, value) -> result.add(name, value.isJsonObject() ? sorted(value.getAsJsonObject()) : value));
        return result;
    }

    ConstructionJob find(ConstructionJob job, String schematicHash) {
        if (job.hasAnalysis()) return null;
        try {
            Path entry = entry(job, schematicHash);
            if (Files.isRegularFile(entry)) {
                String id = UUID.fromString(new String(Files.readAllBytes(entry), StandardCharsets.UTF_8).trim()).toString();
                ConstructionJob indexed = matching(snapshot(id), job, schematicHash);
                if (indexed != null) return indexed;
                indexed = matching(snapshot(id).resolveSibling(id + ".json.bak"), job, schematicHash);
                if (indexed != null) return indexed;
            }
        } catch (IOException | IllegalArgumentException ignored) {
            // An unreadable index can be rebuilt from the job files.
        }
        ConstructionJob recent = matching(latestJob, job, schematicHash);
        if (recent != null) return recent;
        recent = matching(latestJob.resolveSibling(latestJob.getFileName() + ".bak"), job, schematicHash);
        return recent == null ? findArchived(job, schematicHash) : recent;
    }

    private ConstructionJob findArchived(ConstructionJob job, String hash) {
        Path directory = snapshot(job.id).getParent();
        ConstructionJob best = null;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, "*.json")) {
            for (Path file : files) {
                if (!matchesHeader(file, job, hash)) continue;
                ConstructionJob saved = matching(file, job, hash);
                if (saved != null && (best == null || saved.analyzedChunkCount() > best.analyzedChunkCount())) best = saved;
            }
        } catch (IOException ignored) {
            // A client without legacy snapshots can start with an empty analysis index.
        }
        return best;
    }

    private boolean matchesHeader(Path file, ConstructionJob job, String hash) {
        // Jobs write identity first. Avoid parsing large block tables for other jobs.
        try (JsonReader reader = new JsonReader(Files.newBufferedReader(file, StandardCharsets.UTF_8))) {
            reader.beginObject();
            int matched = 0;
            while (reader.hasNext() && matched < 4) {
                switch (reader.nextName()) {
                    case "world": if (!job.world.equals(reader.nextString())) return false; matched++; break;
                    case "dimension": if (job.dimension != reader.nextInt()) return false; matched++; break;
                    case "sha256": if (!hash.equals(reader.nextString())) return false; matched++; break;
                    case "placement": if (!job.placement.equals(new JsonParser().parse(reader))) return false; matched++; break;
                    default: reader.skipValue();
                }
            }
            return matched == 4;
        } catch (IOException | RuntimeException ignored) {
            return false;
        }
    }

    private ConstructionJob matching(Path path, ConstructionJob job, String hash) {
        try {
            ConstructionJob saved = ConstructionJob.load(path);
            if (saved.hasAnalysis() && job.world.equals(saved.world) && job.dimension == saved.dimension
                    && job.placement.equals(saved.placement) && hash.equals(saved.sha256)) return saved;
        } catch (IOException ignored) {
            // Missing or invalid snapshots are not usable.
        }
        return null;
    }

    void record(ConstructionJob job) throws IOException {
        Path path = entry(job, job.sha256);
        Files.createDirectories(path.getParent());
        Path temp = Files.createTempFile(path.getParent(), "analysis-", ".tmp");
        try {
            Files.write(temp, job.id.getBytes(StandardCharsets.UTF_8));
            ConstructionJob.replace(temp, path);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
