package fi.dy.masa.litematica.printerplus;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.block.BlockFalling;
import net.minecraft.block.BlockLadder;
import net.minecraft.block.BlockTorch;
import net.minecraft.block.BlockWallSign;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

import java.util.AbstractList;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

final class ValleySections extends AbstractMap<BlockPos, ConstructionPlan.Target> {
    private static final int SECTION_HEIGHT = 8;
    private final Map<BlockPos, ConstructionPlan.Target> positions = new LinkedHashMap<>();
    private final Map<BlockPos, Section> sections = new LinkedHashMap<>();
    private final Map<Long, Integer> heights = new HashMap<>();
    private final ValleyOrdering ordering = new ValleyOrdering();
    private BlockPos active;
    private Map<String, Integer> nextSupply = Collections.emptyMap();
    private BlockPos observedSupportTarget;
    private boolean observedSupportReady;

    private static final class Section {
        final Map<BlockPos, ConstructionPlan.Target> targets = new LinkedHashMap<>();
        final BitSet remaining = new BitSet();
        ValleyOrdering.Route route;
    }

    private static long column(int x, int z) {
        return ChunkPos.asLong(x, z);
    }

    void observe(BlockPos pos) {
        heights.merge(column(pos.getX(), pos.getZ()), pos.getY(), Math::max);
    }

    private static BlockPos section(BlockPos pos) {
        return new BlockPos(pos.getX() >> 4, pos.getY() / SECTION_HEIGHT, pos.getZ() >> 4);
    }

    private static int bit(BlockPos pos) {
        return ((pos.getY() & (SECTION_HEIGHT - 1)) << 8) | ((pos.getZ() & 15) << 4) | (pos.getX() & 15);
    }

    @Override
    public ConstructionPlan.Target put(BlockPos key, ConstructionPlan.Target value) {
        Section section = sections.computeIfAbsent(section(key), ignored -> new Section());
        section.targets.put(key, value);
        section.remaining.set(bit(key));
        section.route = null;
        return positions.put(key, value);
    }

    @Override
    public ConstructionPlan.Target remove(Object key) {
        ConstructionPlan.Target removed = positions.remove(key);
        if (removed != null) {
            BlockPos index = section(removed.pos);
            Section bucket = sections.get(index);
            bucket.targets.remove(key);
            bucket.remaining.clear(bit(removed.pos));
            if (bucket.targets.isEmpty()) sections.remove(index);
        }
        return removed;
    }

    void forgetChunk(ChunkPos chunk) {
        for (int band = 0; band < 256 / SECTION_HEIGHT; band++) {
            Section bucket = sections.remove(new BlockPos(chunk.x, band, chunk.z));
            if (bucket != null) for (BlockPos pos : bucket.targets.keySet()) positions.remove(pos);
        }
        for (int x = chunk.getXStart(); x <= chunk.getXEnd(); x++) {
            for (int z = chunk.getZStart(); z <= chunk.getZEnd(); z++) heights.remove(column(x, z));
        }
    }

    @Override public int size() { return positions.size(); }
    @Override public ConstructionPlan.Target get(Object key) { return positions.get(key); }
    @Override public boolean containsKey(Object key) { return positions.containsKey(key); }

    List<ConstructionPlan.Target> nearby(BlockPos center, int radius) {
        BlockPos min = section(center.add(-radius, -radius, -radius));
        BlockPos max = section(center.add(radius, radius, radius));
        List<ConstructionPlan.Target> result = new ArrayList<>();
        for (BlockPos key : BlockPos.getAllInBoxMutable(min, max)) {
            Section bucket = sections.get(key);
            if (bucket == null) continue;
            for (ConstructionPlan.Target target : bucket.targets.values()) {
                BlockPos pos = target.pos;
                if (Math.abs(pos.getX() - center.getX()) <= radius && Math.abs(pos.getY() - center.getY()) <= radius
                        && Math.abs(pos.getZ() - center.getZ()) <= radius) result.add(target);
            }
        }
        return result;
    }

    @Override
    public Set<Entry<BlockPos, ConstructionPlan.Target>> entrySet() {
        return Collections.unmodifiableMap(positions).entrySet();
    }

    static BlockPos support(ConstructionPlan.Target target) {
        IBlockState state = target.state;
        if (state.getBlock() instanceof BlockFalling) return target.pos.down();
        if (state.getBlock() instanceof BlockTorch || state.getBlock() instanceof BlockLadder
                || state.getBlock() instanceof BlockWallSign) {
            for (Map.Entry<IProperty<?>, Comparable<?>> property : state.getProperties().entrySet()) {
                if (property.getKey().getName().equals("facing") && property.getValue() instanceof EnumFacing) {
                    return target.pos.offset(((EnumFacing) property.getValue()).getOpposite());
                }
            }
        }
        return null;
    }

    private ValleyOrdering.Route route(Section bucket, BlockPos feet) {
        if (bucket.route == null) {
            List<ValleyOrdering.Cell> cells = new ArrayList<>(bucket.targets.size());
            for (ConstructionPlan.Target target : bucket.targets.values()) {
                BlockPos pos = target.pos;
                int height = heights.getOrDefault(column(pos.getX(), pos.getZ()), pos.getY());
                int grade = 0;
                for (EnumFacing direction : EnumFacing.HORIZONTALS) {
                    BlockPos neighbor = pos.offset(direction);
                    Integer other = heights.get(column(neighbor.getX(), neighbor.getZ()));
                    if (other != null) grade = Math.max(grade, Math.abs(height - other));
                }
                BlockPos support = support(target);
                if (support == null && bucket.targets.containsKey(pos.down())) support = pos.down();
                cells.add(new ValleyOrdering.Cell(pos, support, target.materialId, height, grade));
            }
            bucket.route = ordering.choose(cells, feet);
        }
        return bucket.route;
    }

    List<ConstructionPlan.Target> order(Minecraft mc) {
        BlockPos feet = mc.player.getPosition();
        List<BlockPos> keys = new ArrayList<>(sections.keySet());
        keys.sort(Comparator.comparingDouble(key -> sectionScore(key, feet)));
        return new AbstractList<ConstructionPlan.Target>() {
            @Override public int size() {
                int result = 0;
                for (ConstructionPlan.Target candidate : positions.values()) if (ready(mc, candidate)) result++;
                return result;
            }

            @Override
            public ConstructionPlan.Target get(int index) {
                Iterator<ConstructionPlan.Target> it = iterator();
                while (it.hasNext()) {
                    ConstructionPlan.Target value = it.next();
                    if (index-- == 0) return value;
                }
                throw new IndexOutOfBoundsException();
            }

            @Override
            public Iterator<ConstructionPlan.Target> iterator() {
                return new Iterator<ConstructionPlan.Target>() {
                    private final Iterator<BlockPos> buckets = keys.iterator();
                    private Iterator<ValleyOrdering.Cell> path = Collections.emptyIterator();
                    private BlockPos key;
                    private ConstructionPlan.Target next;

                    @Override
                    public boolean hasNext() {
                        while (next == null) {
                            if (path.hasNext()) {
                                ConstructionPlan.Target candidate = positions.get(path.next().position);
                                if (candidate != null && ready(mc, candidate)) next = candidate;
                            } else if (buckets.hasNext()) {
                                key = buckets.next();
                                Section bucket = sections.get(key);
                                if (bucket != null) path = route(bucket, feet).cells.iterator();
                            } else return false;
                        }
                        return true;
                    }

                    @Override
                    public ConstructionPlan.Target next() {
                        if (!hasNext()) throw new NoSuchElementException();
                        ConstructionPlan.Target result = next;
                        next = null;
                        return result;
                    }
                };
            }
        };
    }

    void activate(BlockPos pos) {
        active = section(pos);
    }

    private double sectionScore(BlockPos key, BlockPos feet) {
        int x = key.getX() << 4;
        int z = key.getZ() << 4;
        int y = key.getY() * SECTION_HEIGHT;
        int dx = distanceToRange(feet.getX(), x, x + 15);
        int dy = distanceToRange(feet.getY(), y, y + SECTION_HEIGHT - 1);
        int dz = distanceToRange(feet.getZ(), z, z + 15);
        return Math.hypot(dx, dz) + 2.5 * dy - (key.equals(active) ? 2 : 0);
    }

    private static int distanceToRange(int position, int min, int max) {
        return Math.max(0, Math.max(min - position, position - max));
    }

    private boolean ready(Minecraft mc, ConstructionPlan.Target target) {
        BlockPos support = support(target);
        if (support == null || !ConstructionPlan.loaded(mc, target.pos) || target.matches(mc)) return true;
        observedSupportTarget = target.pos;
        if (!ConstructionPlan.loaded(mc, support)) return observedSupportReady = false;
        IBlockState block = mc.world.getBlockState(support);
        observedSupportReady = target.state.getBlock() instanceof BlockFalling
                ? !BlockFalling.canFallThrough(block)
                : block.isSideSolid(mc.world, support, EnumFacing.getFacingFromVector(target.pos.getX() - support.getX(),
                target.pos.getY() - support.getY(), target.pos.getZ() - support.getZ()));
        return observedSupportReady;
    }

    boolean sameSection(BlockPos first, BlockPos other) {
        return section(first).equals(section(other));
    }

    boolean fitsBatch(ConstructionPlan.Target start, ConstructionPlan.Target candidate) {
        if (!sameSection(start.pos, candidate.pos)) return false;
        BlockPos support = support(candidate);
        return support == null || !positions.containsKey(support);
    }

    Map<String, Integer> supply(ConstructionPlan plan, Minecraft mc, ConstructionJob job, List<ConstructionPlan.Target> demands) {
        if (demands.isEmpty()) return Collections.emptyMap();
        BlockPos key = section(demands.get(0).pos);
        Section bucket = sections.get(key);
        if (bucket == null) return Collections.emptyMap();
        Map<String, Integer> goal = new LinkedHashMap<>();
        Map<String, ItemStack> materials = new HashMap<>();
        Set<BlockPos> examined = new LinkedHashSet<>();
        for (ConstructionPlan.Target target : demands) {
            countDemand(target, goal, materials, examined);
        }
        BlockPos anchor = demands.get(0).pos;
        List<BlockPos> itinerary = new ArrayList<>(sections.keySet());
        itinerary.sort(Comparator.comparingDouble(section -> section.equals(key) ? -2 : sectionScore(section, anchor)));
        for (BlockPos next : itinerary) {
            if (examined.size() >= 96) break;
            Section nearby = sections.get(next);
            for (ValleyOrdering.Cell cell : route(nearby, anchor).cells) {
                if (examined.size() >= 96) break;
                ConstructionPlan.Target target = nearby.targets.get(cell.position);
                if (target != null) countDemand(target, goal, materials, examined);
            }
        }
        Map<String, Integer> admitted = plan.fitStock(mc, job, goal, materials);
        nextSupply = admitted;
        return admitted;
    }

    private void countDemand(ConstructionPlan.Target target, Map<String, Integer> goal,
                             Map<String, ItemStack> materials, Set<BlockPos> examined) {
        if (target.material.isEmpty() || !examined.add(target.pos)) return;
        goal.merge(target.materialId, Math.max(1, target.material.getCount()), Integer::sum);
        materials.putIfAbsent(target.materialId, target.material);
    }

    JsonObject checkpoint(long region, Map<ChunkPos, BitSet> confirmed) {
        JsonObject result = new JsonObject();
        BlockPos current = BlockPos.fromLong(region);
        BlockPos key = active == null ? section(current) : active;
        result.addProperty("section", key.toLong());
        result.addProperty("column", column(current.getX(), current.getZ()));
        JsonArray remaining = new JsonArray();
        Section bucket = sections.get(key);
        if (bucket != null) {
            for (BlockPos target : bucket.targets.keySet()) remaining.add(target.toLong());
            if (bucket.route != null) result.addProperty("strategy", bucket.route.strategy.name());
        }
        result.add("remainingSection", remaining);
        JsonObject bySection = new JsonObject();
        sections.forEach((index, pending) -> {
            JsonArray bits = new JsonArray();
            for (long word : pending.remaining.toLongArray()) bits.add(word);
            bySection.add(Long.toString(index.toLong()), bits);
        });
        result.add("remainingBySection", bySection);
        JsonObject supply = new JsonObject();
        nextSupply.forEach((id, count) -> supply.addProperty(id, count));
        result.add("nextSupply", supply);
        ConstructionPlan.Target target = positions.get(current);
        BlockPos support = target == null ? null : support(target);
        if (support != null) {
            result.addProperty("support", support.toLong());
            BitSet bits = confirmed.get(new ChunkPos(support));
            int bit = (support.getY() << 8) | ((support.getZ() & 15) << 4) | (support.getX() & 15);
            if (current.equals(observedSupportTarget)) result.addProperty("supportConfirmed", observedSupportReady);
            else if (bits != null && bits.get(bit)) result.addProperty("supportConfirmed", true);
        }
        return result;
    }
}
