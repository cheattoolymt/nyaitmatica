package fi.dy.masa.litematica.printerplus;

import com.google.gson.JsonObject;
import net.minecraft.util.math.BlockPos;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.Assert.*;

public class ConstructionJobTest {
    @Rule public final TemporaryFolder directory = new TemporaryFolder();

    @Test
    public void normalizesReversedNegativeWarehouseCorners() {
        ConstructionJob.SupplyRegion region = new ConstructionJob.SupplyRegion("Warehouse", -1,
                new BlockPos(-3, 70, -1), new BlockPos(-11, 62, -9), true);
        assertTrue(region.contains(new BlockPos(-11, 70, -9)));
        assertTrue(region.contains(new BlockPos(-6, 65, -3)));
        assertFalse(region.contains(new BlockPos(-12, 65, -3)));
        assertFalse(region.contains(new BlockPos(-6, 61, -3)));
        region.enabled = false;
        assertFalse(region.contains(new BlockPos(-6, 65, -3)));
    }

    @Test
    public void checkpointsJobWithPreviousSnapshotAsBackup() throws IOException {
        Path file = directory.getRoot().toPath().resolve("job.json");
        ConstructionJob job = new ConstructionJob();
        job.world = "local:test";
        job.name = "試験";
        job.dimension = -1;
        job.schematic = "fixtures/test.litematic";
        job.sha256 = "test-fixture";
        job.placement = new JsonObject();
        job.protectedSlots.addAll(Arrays.asList(3, 12));
        job.confirmedChunks.put("-2,0", new long[] {7L, 8L});
        job.unconfirmedChunks.add("-3,0");
        job.state = PrinterPlusState.PLACE;
        job.save(file);

        job.state = PrinterPlusState.PAUSED;
        job.correct = 4;
        job.save(file);

        ConstructionJob current = ConstructionJob.load(file);
        assertEquals(job.id, current.id);
        assertEquals("試験", current.name);
        assertEquals(-1, current.dimension);
        assertEquals(PrinterPlusState.PAUSED, current.state);
        assertEquals(4, current.correct);
        assertEquals(Arrays.asList(3, 12), current.protectedSlots);
        assertArrayEquals(new long[] {7L, 8L}, current.confirmedChunks.get("-2,0"));
        assertEquals(PrinterPlusState.PLACE, ConstructionJob.load(file.resolveSibling("job.json.bak")).state);
    }

    @Test
    public void loadsLegacyFlightJobAndSavesTheGroundCheckpoint() throws IOException {
        Path file = directory.getRoot().toPath().resolve("job.json");
        String legacy = "{\"id\":\"20768814-96fa-4000-9f70-3c7842831eb5\",\"world\":\"local:test\","
                + "\"schematic\":\"test.litematic\",\"sha256\":\"fixture\",\"placement\":{},"
                + "\"state\":\"MOVING_TO_BUILD\",\"movementMode\":\"FLIGHT\",\"flight\":true,\"correct\":9}";
        Files.write(file, legacy.getBytes(StandardCharsets.UTF_8));
        ConstructionJob job = ConstructionJob.load(file);
        assertEquals(9, job.correct);
        assertNull(job.state);
        job.state = PrinterPlusState.RETURN;
        job.returnStand = new BlockPos(7, 65, -3).toLong();
        job.deferredPlacements.put(new BlockPos(9, 65, -3).toLong(), 2);
        job.save(file);

        String snapshot = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        assertFalse(snapshot.contains("movementMode"));
        assertFalse(snapshot.contains("\"flight\""));
        assertEquals(job.returnStand, ConstructionJob.load(file).returnStand);
        assertEquals(job.deferredPlacements, ConstructionJob.load(file).deferredPlacements);
    }

    @Test(expected = IOException.class)
    public void rejectsMalformedSnapshot() throws IOException {
        Path file = directory.getRoot().toPath().resolve("job.json");
        Files.write(file, "{\"format\":".getBytes(StandardCharsets.UTF_8));
        ConstructionJob.load(file);
    }

    @Test
    public void activeStatesExcludeTerminalAndUserActionStates() {
        assertTrue(PrinterPlusState.PAUSING.running());
        assertTrue(PrinterPlusState.RESTOCK.running());
        assertTrue(PrinterPlusState.CHECK.running());
        assertTrue(PrinterPlusState.RETURN.running());
        assertFalse(PrinterPlusState.WAITING_FOR_MATERIALS.running());
        assertFalse(PrinterPlusState.PAUSED.running());
        assertFalse(PrinterPlusState.STOPPED.running());
        assertFalse(PrinterPlusState.COMPLETE.running());
        assertFalse(PrinterPlusState.ERROR.running());
    }
}
