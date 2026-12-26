package fi.dy.masa.litematica.printerplus;

import com.google.gson.JsonObject;
import net.minecraft.util.math.BlockPos;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.*;

public class PrinterPlusSettingsTest {
    @Rule public final TemporaryFolder directory = new TemporaryFolder();

    @Test
    public void restoresSettingsWithoutAnyJobAndKeepsWorldsSeparate() throws IOException {
        Path jobFile = directory.getRoot().toPath().resolve("Kirisame/printerplus-job.json");
        BlockPos first = new BlockPos(-404, 92, 58);
        BlockPos last = new BlockPos(-413, 85, 53);
        ConstructionJob.SupplyRegion nether = new ConstructionJob.SupplyRegion("資材・ネザー", -1, first, last, true);
        ConstructionJob.SupplyRegion disabled = new ConstructionJob.SupplyRegion("待機", 0, last, last, false);
        PrinterPlusSettings preferences = new PrinterPlusSettings(Arrays.asList(nether, disabled), Arrays.asList(0, 35),
                ConstructionJob.Mode.MAPART, true);
        preferences.save(jobFile, "server:example.test:25565");

        PrinterPlusSettings.DEFAULTS.save(jobFile, "local:Test World");
        PrinterPlusSettings restored = PrinterPlusSettings.load(jobFile, "server:example.test:25565");
        assertFalse(Files.exists(jobFile));
        assertEquals(ConstructionJob.Mode.MAPART, restored.mode);
        assertTrue(restored.spawnProof);
        assertEquals(Arrays.asList(0, 35), restored.protectedSlots);
        assertEquals(2, restored.regions.size());
        assertEquals("資材・ネザー", restored.regions.get(0).name);
        assertEquals(first, restored.regions.get(0).first());
        assertEquals(last, restored.regions.get(0).last());
        assertTrue(restored.regions.get(0).isEnabledIn(-1));
        assertFalse(restored.regions.get(1).isEnabledIn(0));
        assertTrue(PrinterPlusSettings.load(jobFile, "local:Test World").regions.isEmpty());
        assertTrue(PrinterPlusSettings.load(jobFile, "server:example.test:25566").regions.isEmpty());
    }

    @Test
    public void usesLegacyJobOnlyWhenWorldHasNoSettings() throws IOException {
        Path jobFile = directory.getRoot().toPath().resolve("printerplus-job.json");
        ConstructionJob legacy = new ConstructionJob();
        legacy.world = "local:Test World";
        legacy.schematic = "test.litematic";
        legacy.sha256 = "fixture";
        legacy.placement = new JsonObject();
        legacy.mode = ConstructionJob.Mode.REGION;
        legacy.protectedSlots = Collections.singletonList(5);
        legacy.spawnProof = true;
        legacy.regions.add(new ConstructionJob.SupplyRegion("Old warehouse", 0, BlockPos.ORIGIN, BlockPos.ORIGIN, true));
        legacy.save(jobFile);

        PrinterPlusSettings restored = PrinterPlusSettings.load(jobFile, legacy.world);
        assertEquals("Old warehouse", restored.regions.get(0).name);
        assertEquals(ConstructionJob.Mode.REGION, restored.mode);
        assertEquals(Collections.singletonList(5), restored.protectedSlots);
        assertTrue(restored.spawnProof);
        assertTrue(PrinterPlusSettings.load(jobFile, "local:Other World").regions.isEmpty());

        PrinterPlusSettings.DEFAULTS.save(jobFile, legacy.world);
        PrinterPlusSettings afterDeletion = PrinterPlusSettings.load(jobFile, legacy.world);
        assertEquals(ConstructionJob.Mode.BALANCED, afterDeletion.mode);
        assertTrue(afterDeletion.regions.isEmpty());
        assertEquals("Old warehouse", ConstructionJob.load(jobFile).regions.get(0).name);
    }
}
