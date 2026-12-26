package fi.dy.masa.litematica.printer;

import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import javax.annotation.Nullable;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.schematic.placement.SubRegionPlacement.RequiredEnabled;
import fi.dy.masa.litematica.selection.Box;
import fi.dy.masa.litematica.util.PositionUtils;
import fi.dy.masa.litematica.world.WorldSchematic;
import fi.dy.masa.malilib.util.IntBoundingBox;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.world.GameType;
import net.minecraft.world.World;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;

/** Projects the selected placement into a private schematic world, one nearby chunk at a time. */
public final class PrinterSchematic
{
    private static final WorldSettings SETTINGS = new WorldSettings(0L, GameType.CREATIVE, false, false, WorldType.FLAT);

    private final SchematicPlacement placement;
    private final WorldSchematic world;
    private final BlockPos origin;
    private final BlockPos end;
    private final Map<ChunkPos, Collection<IntBoundingBox>> loadedChunks = new HashMap<>();

    private PrinterSchematic(SchematicPlacement placement, BlockPos origin, BlockPos end, Minecraft mc)
    {
        this.placement = placement;
        this.origin = origin;
        this.end = end;
        this.world = new WorldSchematic(null, SETTINGS, 1, EnumDifficulty.PEACEFUL, mc.profiler);
    }

    @Nullable
    public static PrinterSchematic create(SchematicPlacement placement, Minecraft mc)
    {
        if (!placement.isEnabled())
        {
            return null;
        }

        BlockPos min = null;
        BlockPos max = null;
        for (Box box : placement.getSubRegionBoxes(RequiredEnabled.PLACEMENT_ENABLED).values())
        {
            BlockPos boxMin = PositionUtils.getMinCorner(box.getPos1(), box.getPos2());
            BlockPos boxMax = PositionUtils.getMaxCorner(box.getPos1(), box.getPos2());
            if (boxMin.getY() > 255 || boxMax.getY() < 0)
            {
                continue;
            }

            min = min == null ? boxMin : PositionUtils.getMinCorner(min, boxMin);
            max = max == null ? boxMax : PositionUtils.getMaxCorner(max, boxMax);
        }

        if (min == null)
        {
            return null;
        }

        min = new BlockPos(min.getX(), Math.max(0, min.getY()), min.getZ());
        max = new BlockPos(max.getX(), Math.min(255, max.getY()), max.getZ());
        return new PrinterSchematic(placement, min, max, mc);
    }

    public World getWorld()
    {
        return this.world;
    }

    public BlockPos getOrigin()
    {
        return this.origin;
    }

    public int getWidth()
    {
        return this.end.getX() - this.origin.getX() + 1;
    }

    public int getHeight()
    {
        return this.end.getY() - this.origin.getY() + 1;
    }

    public int getLength()
    {
        return this.end.getZ() - this.origin.getZ() + 1;
    }

    @Nullable
    public IntBoundingBox clampToLayers(int minX, int minY, int minZ, int maxX, int maxY, int maxZ)
    {
        int x = this.origin.getX();
        int y = this.origin.getY();
        int z = this.origin.getZ();
        IntBoundingBox bounds = DataManager.getRenderLayerRange().getClampedArea(
                minX + x, minY + y, minZ + z, maxX + x, maxY + y, maxZ + z);
        return bounds == null ? null : new IntBoundingBox(bounds.minX - x, bounds.minY - y, bounds.minZ - z,
                bounds.maxX - x, bounds.maxY - y, bounds.maxZ - z);
    }

    public void prepareChunks(WorldClient actualWorld, IntBoundingBox bounds)
    {
        // Also load adjacent schematic blocks for pick-block callbacks at chunk edges.
        int minX = (this.origin.getX() + bounds.minX - 1) >> 4;
        int minZ = (this.origin.getZ() + bounds.minZ - 1) >> 4;
        int maxX = (this.origin.getX() + bounds.maxX + 1) >> 4;
        int maxZ = (this.origin.getZ() + bounds.maxZ + 1) >> 4;

        Iterator<ChunkPos> it = this.loadedChunks.keySet().iterator();
        while (it.hasNext())
        {
            ChunkPos chunk = it.next();
            if (chunk.x < minX || chunk.x > maxX || chunk.z < minZ || chunk.z > maxZ ||
                    actualWorld.getChunkProvider().getLoadedChunk(chunk.x, chunk.z) == null)
            {
                this.world.getChunkProvider().unloadChunk(chunk.x, chunk.z);
                it.remove();
            }
        }

        for (int chunkX = minX; chunkX <= maxX; chunkX++)
        {
            for (int chunkZ = minZ; chunkZ <= maxZ; chunkZ++)
            {
                ChunkPos chunk = new ChunkPos(chunkX, chunkZ);
                if (actualWorld.getChunkProvider().getLoadedChunk(chunkX, chunkZ) == null ||
                        this.loadedChunks.containsKey(chunk))
                {
                    continue;
                }

                this.projectChunk(chunk);
            }
        }
    }

    /** Projects schematic data independently of the client world's chunk availability. */
    public void prepareAnalysisChunk(ChunkPos chunk)
    {
        Iterator<ChunkPos> chunks = this.loadedChunks.keySet().iterator();
        while (chunks.hasNext())
        {
            ChunkPos current = chunks.next();
            if (!current.equals(chunk))
            {
                this.world.getChunkProvider().unloadChunk(current.x, current.z);
                chunks.remove();
            }
        }
        if (!this.loadedChunks.containsKey(chunk))
        {
            this.projectChunk(chunk);
        }
    }

    private void projectChunk(ChunkPos chunk)
    {
        Collection<IntBoundingBox> boxes = this.placement.getBoxesWithinChunk(chunk.x, chunk.z).values();
        if (!boxes.isEmpty())
        {
            this.world.getChunkProvider().loadChunk(chunk.x, chunk.z);
            this.placement.getSchematic().placeToWorldWithinChunk(this.world, chunk, this.placement, false, false);
            this.loadedChunks.put(chunk, boxes);
        }
    }

    public boolean contains(BlockPos worldPos)
    {
        Collection<IntBoundingBox> boxes = this.loadedChunks.get(new ChunkPos(worldPos));
        if (boxes != null)
        {
            for (IntBoundingBox box : boxes)
            {
                if (box.containsPos(worldPos))
                {
                    return true;
                }
            }
        }
        return false;
    }
}
