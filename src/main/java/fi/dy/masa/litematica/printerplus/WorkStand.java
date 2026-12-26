package fi.dy.masa.litematica.printerplus;

import baritone.api.pathing.goals.GoalBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Samples legal standing positions around the next eligible construction targets. */
final class WorkStand {
    private static final int[] OFFSETS = {0, -1, 1, -2, 2, -3, 3};
    private static final int[] HEIGHTS = {0, -1, -2, 1};

    final BlockPos position;
    final ConstructionPlan.Target first;
    final int reachable;
    private final double costPerBlock;

    private WorkStand(BlockPos position, ConstructionPlan.Target first, int reachable, double costPerBlock) {
        this.position = position;
        this.first = first;
        this.reachable = reachable;
        this.costPerBlock = costPerBlock;
    }

    static WorkStand choose(Minecraft mc, ConstructionPlan plan, ConstructionJob job,
                            List<ConstructionPlan.Target> targets, Set<BlockPos> rejected, double reach) {
        BlockPos here = mc.player.getPosition();
        BlockPos returning = job.returnStand == null ? null : BlockPos.fromLong(job.returnStand);
        boolean lighting = targets.get(0).lighting;
        Set<BlockPos> candidates = new LinkedHashSet<>();
        candidates.add(here);
        if (returning != null) candidates.add(returning);
        for (int i = 0; i < Math.min(targets.size(), 8); i++) {
            BlockPos target = targets.get(i).pos;
            for (int dx : OFFSETS) {
                for (int dz : OFFSETS) {
                    if (dx * dx + dz * dz > 13) continue;
                    for (int dy : HEIGHTS) candidates.add(target.add(dx, dy, dz));
                    candidates.add(new BlockPos(target.getX() + dx, here.getY(), target.getZ() + dz));
                }
            }
        }

        WorkStand best = null;
        for (BlockPos feet : candidates) {
            boolean standingHere = feet.equals(here);
            if (rejected.contains(feet) || (!standingHere && !standable(mc, feet, plan, lighting))) continue;
            double travelCost = standingHere ? 2.0 : 12.0 + GoalBlock.calculate(
                    feet.getX() - here.getX(), here.getY() - feet.getY(), feet.getZ() - here.getZ())
                    + (here.getY() == feet.getY() ? 0 : 4);
            double returnFactor = feet.equals(returning) ? .9 : 1.0;
            if (best != null && travelCost / targets.size() * returnFactor >= best.costPerBlock) continue;
            Vec3d origin = standingHere ? mc.player.getPositionVector() : new Vec3d(feet).add(.5, 0, .5);
            ConstructionPlan.Target first = null;
            int firstRank = 0;
            int count = 0;
            for (int i = 0; i < targets.size(); i++) {
                ConstructionPlan.Target target = targets.get(i);
                if (!canReach(mc, origin, target, reach)) continue;
                if (first == null) {
                    first = target;
                    firstRank = i;
                }
                if (plan.inBatch(job, first, target)) count++;
            }
            if (first == null) continue;
            double cost = (travelCost / count + firstRank * 0.2) * returnFactor;
            if (best == null || cost < best.costPerBlock) best = new WorkStand(feet, first, count, cost);
        }
        return best;
    }

    private static boolean standable(Minecraft mc, BlockPos feet, ConstructionPlan plan, boolean lighting) {
        return ConstructionPlan.loaded(mc, feet)
                && (lighting || (!plan.pending.containsKey(feet) && !plan.pending.containsKey(feet.up())))
                && mc.world.getBlockState(feet.down()).isTopSolid()
                && mc.world.getBlockState(feet).getMaterial().isReplaceable()
                && mc.world.getBlockState(feet.up()).getMaterial().isReplaceable();
    }

    static boolean canReach(Minecraft mc, Vec3d feet, ConstructionPlan.Target target, double radius) {
        if (target.lighting) {
            Vec3d eyes = feet.add(0, mc.player.getEyeHeight(), 0);
            return TorchPlacement.hit(mc.world, eyes, target.pos, radius) != null;
        }
        return canReach(feet, target.pos, radius, mc.player.width, mc.player.height, mc.player.getEyeHeight());
    }

    static boolean canReach(Vec3d feet, BlockPos block, double radius, double width, double height, double eyeHeight) {
        double dx = block.getX() + .5 - feet.x;
        double dy = block.getY() + .5 - feet.y;
        double dz = block.getZ() + .5 - feet.z;
        double horizontal = dx * dx + dz * dz;
        double eyes = dy - eyeHeight;
        double limit = radius * radius;
        if (horizontal + dy * dy >= limit || horizontal + eyes * eyes >= limit) return false;
        double span = (width + 1) / 2;
        return Math.abs(dx) >= span || Math.abs(dz) >= span || dy <= -.5 || dy >= height + .5;
    }
}
