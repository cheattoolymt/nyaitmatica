package fi.dy.masa.litematica.printerplus;

import com.google.common.collect.Iterables;
import fi.dy.masa.litematica.materials.MaterialCache;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.printer.PrinterConfig;
import fi.dy.masa.litematica.printer.PrinterSchematic;
import fi.dy.masa.litematica.printer.schematica.state.BlockStateHelper;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.malilib.util.IntBoundingBox;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.BitSet;

final class ConstructionPlan {
    static final class Target {
        final BlockPos pos;
        final IBlockState state;
        final ItemStack material;
        final String materialId;
        final boolean lighting;

        Target(BlockPos pos, IBlockState state, ItemStack material) {
            this(pos, state, material, false);
        }

        Target(BlockPos pos, IBlockState state, ItemStack material, boolean lighting) {
            this.pos = pos;
            this.state = state;
            this.material = material;
            this.lighting = lighting;
            this.materialId = materialKey(material);
        }

        boolean matches(Minecraft mc) {
            return loaded(mc, pos) && BlockStateHelper.areBlockStatesEqual(state, mc.world.getBlockState(pos));
        }

        boolean canPlace(Minecraft mc) {
            if (lighting) return TorchSurvey.needsTorch(mc, pos);
            if (!loaded(mc, pos) || !mc.world.getBlockState(pos).getBlock().isReplaceable(mc.world, pos)) return false;
            BlockPos support = ValleySections.support(this);
            if (support != null) {
                if (!loaded(mc, support)) return false;
                IBlockState backing = mc.world.getBlockState(support);
                if (state.getBlock() instanceof net.minecraft.block.BlockFalling) {
                    return !net.minecraft.block.BlockFalling.canFallThrough(backing);
                }
                return backing.isSideSolid(mc.world, support, EnumFacing.getFacingFromVector(
                        pos.getX() - support.getX(), pos.getY() - support.getY(), pos.getZ() - support.getZ()));
            }
            for (EnumFacing face : EnumFacing.values()) {
                BlockPos neighbor = pos.offset(face);
                if (loaded(mc, neighbor) && !mc.world.getBlockState(neighbor).getMaterial().isReplaceable()) {
                    return true;
                }
            }
            return false;
        }
    }

    final PrinterSchematic schematic;
    private final SchematicPlacement placement;
    private final Deque<ChunkPos> chunks;
    final Set<ChunkPos> unavailable = new LinkedHashSet<>();
    private final ValleySections valley = new ValleySections();
    final Map<BlockPos, Target> pending = valley;
    private final List<IntBoundingBox> boxes = new ArrayList<>();
    private final Map<String, long[]> analyzedChunks;
    private final BitSet visited = new BitSet();
    private BitSet shape;
    private BitSet replay;
    private ConstructionJob.PartialAnalysis partial;
    private int nextBox;
    private int replayIndex;
    private boolean cachedChunk;
    private ChunkPos chunk;
    private IntBoundingBox box;
    private int x, y, z;
    int correct;
    int unknown;
    final Map<String, Integer> requiredMaterials = new LinkedHashMap<>();
    private final Map<IBlockState, String> materialLabels = new HashMap<>();
    private final Set<String> materialIds = new LinkedHashSet<>();
    private final Map<ChunkPos, Map<String,Integer>> materialsByChunk = new HashMap<>();
    private final Map<ChunkPos, Integer> unknownByChunk = new HashMap<>();
    private final Map<ChunkPos, BitSet> confirmed = new HashMap<>();

    Map<String, long[]> confirmedSnapshot() {
        Map<String, long[]> result = new LinkedHashMap<>();
        for (Map.Entry<ChunkPos, BitSet> entry : confirmed.entrySet()) {
            result.put(entry.getKey().x + "," + entry.getKey().z, entry.getValue().toLongArray());
        }
        return result;
    }

    List<String> unknownSnapshot() {
        List<String> result = new ArrayList<>();
        for (ChunkPos unresolved : unavailable) result.add(unresolved.x + "," + unresolved.z);
        return result;
    }

    void confirm(BlockPos pos) {
        BitSet positions = confirmed.computeIfAbsent(new ChunkPos(pos), ignored -> new BitSet());
        int bit = index(pos);
        if (!positions.get(bit)) {
            positions.set(bit);
            correct++;
        }
    }

    void retry(ChunkPos pos) {
        unavailable.remove(pos);
        unknown -= unknownByChunk.getOrDefault(pos, 0);
        unknownByChunk.remove(pos);
        BitSet prior = confirmed.remove(pos);
        if (prior != null) correct -= prior.cardinality();
        Map<String, Integer> materialCounts = materialsByChunk.remove(pos);
        if (materialCounts != null) {
            materialCounts.forEach((key, count) -> requiredMaterials.computeIfPresent(key,
                    (ignored, total) -> total <= count ? null : total - count));
        }
        valley.forgetChunk(pos);
        chunks.addFirst(pos);
    }

    private void markUnknown(ChunkPos pos, int count) {
        unknown += count;
        unknownByChunk.merge(pos, count, Integer::sum);
    }

    ConstructionPlan(Minecraft mc, SchematicPlacement placement, ConstructionJob job) {
        if (job.analyzedChunks == null) job.analyzedChunks = new LinkedHashMap<>();
        analyzedChunks = job.analyzedChunks;
        partial = job.partialAnalysis;
        this.placement = placement;
        schematic = PrinterSchematic.create(placement, mc);
        List<ChunkPos> ordered = new ArrayList<>(placement.getTouchedChunks());
        BlockPos feet = mc.player.getPosition();
        ordered.sort(Comparator.comparingDouble(pos -> feet.distanceSq(pos.getXStart() + 8, feet.getY(), pos.getZStart() + 8)));
        chunks = new ArrayDeque<>(ordered);
        if (partial != null) {
            for (ChunkPos pos : ordered) {
                if (chunkKey(pos).equals(partial.chunk)) {
                    chunks.remove(pos);
                    chunks.addFirst(pos);
                    return;
                }
            }
            partial = null;
        }
    }

    private static String chunkKey(ChunkPos pos) {
        return pos.x + "," + pos.z;
    }

    private static int index(BlockPos pos) {
        return (pos.getY() << 8) | ((pos.getZ() & 15) << 4) | (pos.getX() & 15);
    }

    int analyzedChunks() {
        return analyzedChunks.size();
    }

    TorchSurvey torchSurvey() {
        return new TorchSurvey(confirmed, analyzedChunks, schematic);
    }

    void beginBatch(BlockPos pos) {
        valley.activate(pos);
    }

    List<Target> nearby(BlockPos center, int radius) {
        return valley.nearby(center, radius);
    }

    ConstructionJob.PartialAnalysis analysisCheckpoint() {
        if (chunk == null || cachedChunk) return partial;
        ConstructionJob.PartialAnalysis checkpoint = new ConstructionJob.PartialAnalysis();
        checkpoint.chunk = chunkKey(chunk);
        checkpoint.nextBox = nextBox;
        checkpoint.nextPosition = box == null ? null : new BlockPos(x, y, z).toLong();
        checkpoint.visited = visited.toLongArray();
        checkpoint.blocks = shape.toLongArray();
        return checkpoint;
    }

    private void beginChunk() {
        chunk = chunks.removeFirst();
        String key = chunkKey(chunk);
        long[] cached = analyzedChunks.get(key);
        cachedChunk = cached != null && cached.length <= 1024;
        nextBox = replayIndex = 0;
        box = null;
        visited.clear();
        boxes.clear();
        shape = cachedChunk ? BitSet.valueOf(cached) : new BitSet();
        replay = cachedChunk ? shape : new BitSet();
        if (!cachedChunk) {
            for (IntBoundingBox original : placement.getBoxesWithinChunk(chunk.x, chunk.z).values()) {
                IntBoundingBox clipped = DataManager.getRenderLayerRange().getClampedArea(original.minX, original.minY,
                        original.minZ, original.maxX, original.maxY, original.maxZ);
                if (clipped != null) boxes.add(clipped);
            }
            // Placement map iteration order is not guaranteed after a restart.
            boxes.sort(Comparator.comparingInt((IntBoundingBox b) -> b.minX).thenComparingInt(b -> b.minY)
                    .thenComparingInt(b -> b.minZ).thenComparingInt(b -> b.maxX)
                    .thenComparingInt(b -> b.maxY).thenComparingInt(b -> b.maxZ));
            if (partial != null && key.equals(partial.chunk)) {
                restorePartial();
                partial = null;
            }
        }
        if (!shape.isEmpty() || !boxes.isEmpty()) schematic.prepareAnalysisChunk(chunk);
    }

    private void restorePartial() {
        int index = partial.nextBox;
        if (index < 0 || index > boxes.size() || (partial.nextPosition != null && index == 0)
                || partial.blocks == null || partial.blocks.length > 1024
                || partial.visited == null || partial.visited.length > 1024) return;
        if (partial.nextPosition != null) {
            BlockPos next = BlockPos.fromLong(partial.nextPosition);
            IntBoundingBox active = boxes.get(index - 1);
            if (next.getX() < active.minX || next.getX() > active.maxX
                    || next.getY() < Math.max(0, active.minY) || next.getY() > Math.min(255, active.maxY)
                    || next.getZ() < active.minZ || next.getZ() > active.maxZ) return;
            box = active;
            x = next.getX();
            y = next.getY();
            z = next.getZ();
        }
        nextBox = index;
        visited.or(BitSet.valueOf(partial.visited));
        shape = BitSet.valueOf(partial.blocks);
        replay = (BitSet) shape.clone();
    }

    private BlockPos nextCoordinate() {
        while (box == null && nextBox < boxes.size()) {
            IntBoundingBox candidate = boxes.get(nextBox++);
            y = Math.max(0, candidate.minY);
            if (y > Math.min(255, candidate.maxY)) continue;
            box = candidate;
            x = box.minX;
            z = box.minZ;
        }
        if (box == null) return null;
        BlockPos pos = new BlockPos(x, y, z);
        if (++x > box.maxX) {
            x = box.minX;
            if (++z > box.maxZ) {
                z = box.minZ;
                if (++y > Math.min(255, box.maxY)) box = null;
            }
        }
        return pos;
    }

    boolean scan(Minecraft mc) {
        if (schematic == null) return true;
        int scanBudget = 384;
        int replayBudget = 1536;
        int chunkBudget = 2;
        long deadline = System.nanoTime() + 4_000_000L;
        ChunkPos checked = null;
        boolean loaded = false;
        for (int step = 0; ; step++) {
            if (step != 0 && (step & 31) == 0 && System.nanoTime() >= deadline) return false;
            if (chunk == null) {
                if (chunks.isEmpty()) return true;
                if (chunkBudget-- == 0) return false;
                beginChunk();
            }
            if (checked != chunk) {
                checked = chunk;
                loaded = mc.world.getChunkProvider().getLoadedChunk(chunk.x, chunk.z) != null;
            }
            int bit = replay.nextSetBit(replayIndex);
            if (bit >= 0) {
                if (replayBudget-- == 0) return false;
                replayIndex = bit + 1;
                BlockPos pos = new BlockPos(chunk.getXStart() + (bit & 15), bit >>> 8,
                        chunk.getZStart() + ((bit >>> 4) & 15));
                IBlockState required = schematic.getWorld().getBlockState(pos);
                if (!required.getBlock().isAir(required, schematic.getWorld(), pos)) inspect(mc, pos, required, loaded);
                continue;
            }
            if (scanBudget-- == 0) return false;
            BlockPos pos = nextCoordinate();
            if (pos == null) {
                if (!cachedChunk) analyzedChunks.put(chunkKey(chunk), shape.toLongArray());
                chunk = null;
                continue;
            }
            int index = index(pos);
            if (visited.get(index)) continue;
            visited.set(index);
            IBlockState required = schematic.getWorld().getBlockState(pos);
            if (required.getBlock().isAir(required, schematic.getWorld(), pos)) continue;
            shape.set(index);
            inspect(mc, pos, required, loaded);
        }
    }

    private void inspect(Minecraft mc, BlockPos pos, IBlockState required, boolean loaded) {
        valley.observe(pos);
        if (!loaded) {
            markUnknown(chunk, 1);
            unavailable.add(chunk);
            return;
        }
        ItemStack material = MaterialCache.getInstance().getRequiredBuildItemForState(required, schematic.getWorld(), pos);
        if (!material.isEmpty()) {
            String label = materialLabels.computeIfAbsent(required, ignored -> {
                String id = materialKey(material);
                materialIds.add(id);
                return material.getDisplayName() + " [" + id + "]";
            });
            int count = Math.max(1, material.getCount());
            requiredMaterials.merge(label, count, Integer::sum);
            materialsByChunk.computeIfAbsent(chunk, ignored -> new HashMap<>()).merge(label, count, Integer::sum);
        }
        if (BlockStateHelper.areBlockStatesEqual(required, mc.world.getBlockState(pos))) confirm(pos);
        else pending.put(pos, new Target(pos, required, material.copy()));
    }

    static boolean loaded(Minecraft mc, BlockPos pos) {
        return mc.world.getChunkProvider().getLoadedChunk(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }

    static String materialKey(ItemStack stack) {
        if (stack.isEmpty()) return "";
        return stack.getItem().getRegistryName() + "@" + stack.getMetadata()
                + (stack.hasTagCompound() ? stack.getTagCompound().toString() : "");
    }

    static boolean same(ItemStack a, ItemStack b) {
        return !a.isEmpty() && !b.isEmpty() && ItemStack.areItemsEqual(a, b) && ItemStack.areItemStackTagsEqual(a, b);
    }

    int stock(Minecraft mc, ConstructionJob job, ItemStack material) {
        int stock = 0;
        for (int i = 0; i < usableSlotCount(mc, job); i++) {
            ItemStack slot = mc.player.inventory.mainInventory.get(i);
            if (!job.protectedSlots.contains(i) && same(material, slot)) stock += slot.getCount();
        }
        return stock;
    }

    boolean includeSupplyCandidate(ConstructionJob job, List<Target> needs, Target candidate) {
        // One torch can invalidate many nearby candidates after their light levels update.
        if (candidate.lighting) return needs.size() < 8;
        if (job.mode == ConstructionJob.Mode.MAPART) {
            return needs.size() < 96 && (needs.isEmpty() || valley.sameSection(needs.get(0).pos, candidate.pos));
        }
        return needs.size() < 512;
    }

    boolean inBatch(ConstructionJob job, Target first, Target next) {
        if (first.lighting) return next.lighting;
        if (job.mode == ConstructionJob.Mode.MAPART) return valley.fitsBatch(first, next);
        if (job.mode == ConstructionJob.Mode.LAYER) return first.pos.getY() == next.pos.getY();
        if (job.mode == ConstructionJob.Mode.REGION) return new ChunkPos(first.pos).equals(new ChunkPos(next.pos));
        return job.mode != ConstructionJob.Mode.MATERIAL || same(first.material, next.material);
    }

    com.google.gson.JsonObject checkpoint(ConstructionJob job) {
        return job.mode == ConstructionJob.Mode.MAPART ? valley.checkpoint(job.region, confirmed) : null;
    }

    int stockById(Minecraft mc, ConstructionJob job, String wanted) {
        int count = 0;
        for (int i = 0; i < usableSlotCount(mc, job); i++) {
            ItemStack stack = mc.player.inventory.mainInventory.get(i);
            if (!job.protectedSlots.contains(i) && wanted.equals(materialKey(stack))) count += stack.getCount();
        }
        return count;
    }

    boolean isConstructionMaterial(ConstructionJob job, ItemStack stack) {
        return materialIds.contains(materialKey(stack)) || (job.spawnProof && stack.getItem() == Item.getItemFromBlock(Blocks.TORCH));
    }

    int usableSlotCount(Minecraft mc, ConstructionJob job) {
        List<ItemStack> inventory = mc.player.inventory.mainInventory;
        return PlacementStock.hasSwapSlot(inventory, job.protectedSlots, PrinterConfig.SWAP_SLOTS_QUEUE,
                stack -> isConstructionMaterial(job, stack)) ? inventory.size() : 9;
    }

    Map<String, Integer> supplyGoal(Minecraft mc, ConstructionJob job, List<Target> targets) {
        if (job.mode == ConstructionJob.Mode.MAPART && !targets.isEmpty() && !targets.get(0).lighting) {
            return valley.supply(this, mc, job, targets);
        }
        Map<String, Integer> goal = new LinkedHashMap<>();
        Map<String, ItemStack> materials = new HashMap<>();
        for (Target target : targets) {
            goal.merge(target.materialId, Math.max(1, target.material.getCount()), Integer::sum);
            materials.putIfAbsent(target.materialId, target.material);
        }
        return fitStock(mc, job, goal, materials);
    }

    Map<String, Integer> fitStock(Minecraft mc, ConstructionJob job, Map<String, Integer> goal,
                                         Map<String, ItemStack> materials) {
        Map<String, Integer> stock = new HashMap<>();
        Map<String, Integer> largest = new HashMap<>();
        Map<String, Integer> spare = new HashMap<>();
        int free = 0;
        for (int slot = 0; slot < usableSlotCount(mc, job); slot++) {
            if (job.protectedSlots.contains(slot)) continue;
            ItemStack stack = mc.player.inventory.mainInventory.get(slot);
            if (stack.isEmpty()) free++;
            else {
                String id = ConstructionPlan.materialKey(stack);
                stock.merge(id, stack.getCount(), Integer::sum);
                largest.merge(id, stack.getCount(), Math::max);
                spare.merge(id, stack.getMaxStackSize() - stack.getCount(), Integer::sum);
            }
        }
        Map<String, Integer> admitted = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> material : goal.entrySet()) {
            String id = material.getKey();
            int carried = stock.getOrDefault(id, 0);
            ItemStack required = materials.get(id);
            int gap = Math.max(Math.max(0, material.getValue() - carried), required.getCount() - largest.getOrDefault(id, 0));
            int stacked = Math.min(gap, spare.getOrDefault(id, 0));
            int size = required.getMaxStackSize();
            int use = Math.min(free, (gap - stacked + size - 1) / size);
            free -= use;
            int collect = stacked + Math.min(gap - stacked, use * size);
            if (collect > 0) admitted.put(id, carried + collect);
        }
        return admitted;
    }

    Iterable<Target> order(Minecraft mc, ConstructionJob job) {
        if (job.mode == ConstructionJob.Mode.MAPART) return valley.order(mc);
        return order(valley, mc.player.getPosition(), job.mode);
    }

    static Iterable<Target> order(ValleySections pending, BlockPos feet, ConstructionJob.Mode mode) {
        Comparator<Target> byDistance = Comparator.comparingDouble(t -> feet.distanceSq(t.pos));
        if (mode == ConstructionJob.Mode.BALANCED && pending.size() > 512) {
            // Dense builds usually have enough candidates here. Keep the original ranking for
            // both parts, and only sort distant entries if the planner actually needs them.
            int radius = 8;
            Comparator<Target> balanced = byDistance.thenComparingInt(t -> t.pos.getY());
            List<Target> near = pending.nearby(feet, radius);
            near.removeIf(t -> feet.distanceSq(t.pos) > radius * radius);
            near.sort(balanced);
            Iterable<Target> distant = () -> {
                List<Target> rest = new ArrayList<>();
                for (Target target : pending.values()) {
                    if (feet.distanceSq(target.pos) > radius * radius) rest.add(target);
                }
                rest.sort(balanced);
                return rest.iterator();
            };
            return Iterables.concat(near, distant);
        }
        List<Target> list = new ArrayList<>(pending.values());
        switch (mode) {
            case LAYER:
                list.sort(Comparator.comparingInt((Target t) -> t.pos.getY()).thenComparing(byDistance));
                break;
            case MATERIAL:
                Map<String, Integer> byCount = new HashMap<>();
                for (Target target : list) byCount.merge(target.materialId, 1, Integer::sum);
                list.sort(Comparator.comparingInt((Target t) -> -byCount.get(t.materialId)).thenComparing(byDistance));
                break;
            case REGION:
                ChunkPos current = new ChunkPos(feet);
                list.sort(Comparator.comparingLong((Target t) -> {
                    long dx = (t.pos.getX() >> 4) - current.x;
                    long dz = (t.pos.getZ() >> 4) - current.z;
                    return dx * dx + dz * dz;
                }).thenComparing(byDistance));
                break;
            default:
                list.sort(byDistance.thenComparingInt(t -> t.pos.getY()));
        }
        return list;
    }
}
