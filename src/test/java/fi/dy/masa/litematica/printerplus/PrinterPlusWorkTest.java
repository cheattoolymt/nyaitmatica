package fi.dy.masa.litematica.printerplus;

import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

public class PrinterPlusWorkTest {
    @BeforeClass
    public static void initMinecraft() {
        Bootstrap.register();
    }

    @Test
    public void storageOnlyCountsWhenPrinterCanUseIt() {
        List<ItemStack> inventory = new ArrayList<>(Collections.nCopies(36, ItemStack.EMPTY));
        inventory.set(9, new ItemStack(Blocks.STONE, 64));
        ConstructionPlan.Target stone = target(BlockPos.ORIGIN);
        List<Integer> swap = Collections.singletonList(8);
        assertTrue(new PlacementStock(inventory, Collections.emptyList(), swap, stack -> false).canPlace(stone));
        assertFalse(new PlacementStock(inventory, swap, swap, stack -> false).canPlace(stone));
        assertTrue(new PlacementStock(inventory, swap, swap, stack -> false).canRestock(stone));

        inventory.set(8, new ItemStack(Blocks.DIRT));
        assertTrue(new PlacementStock(inventory, Collections.emptyList(), swap,
                stack -> ConstructionPlan.same(stack, new ItemStack(Blocks.DIRT))).canPlace(stone));
        inventory.set(8, new ItemStack(Items.DIAMOND_PICKAXE));
        assertFalse(new PlacementStock(inventory, Collections.emptyList(), swap, stack -> false).canPlace(stone));
        inventory.set(0, new ItemStack(Blocks.STONE));
        assertTrue(new PlacementStock(inventory, Collections.emptyList(), swap, stack -> false).canPlace(stone));
    }

    @Test
    public void partialStacksDoNotPromiseAPlacementRequiringTwoItems() {
        List<ItemStack> inventory = new ArrayList<>(Collections.nCopies(36, ItemStack.EMPTY));
        inventory.set(0, new ItemStack(Blocks.STONE));
        inventory.set(9, new ItemStack(Blocks.STONE));
        ConstructionPlan.Target doubleStack = new ConstructionPlan.Target(BlockPos.ORIGIN,
                Blocks.STONE.getDefaultState(), new ItemStack(Blocks.STONE, 2));
        assertFalse(new PlacementStock(inventory, Collections.emptyList(), Collections.singletonList(8),
                stack -> false).canPlace(doubleStack));
    }

    @Test
    public void balancedOrderUsesNearTargetsFirstAndStillVisitsDistantOnes() {
        ValleySections pending = new ValleySections();
        for (int x = -32; x < 32; x++) {
            for (int z = -32; z < 32; z++) {
                BlockPos pos = new BlockPos(x, 64 + (x & 1), z);
                pending.put(pos, target(pos));
            }
        }
        BlockPos feet = new BlockPos(-9, 65, -6);
        Iterator<ConstructionPlan.Target> ordered = ConstructionPlan.order(pending, feet, ConstructionJob.Mode.BALANCED).iterator();
        assertTrue(feet.distanceSq(ordered.next().pos) <= 1);
        // A distant section can change while we inspect the nearby entries.
        BlockPos added = new BlockPos(200, 65, 200);
        pending.put(added, target(added));
        Set<BlockPos> seen = new HashSet<>();
        double previous = 0;
        while (ordered.hasNext()) {
            BlockPos pos = ordered.next().pos;
            double distance = feet.distanceSq(pos);
            assertTrue(distance >= previous);
            assertTrue(seen.add(pos));
            previous = distance;
        }
        assertTrue(seen.contains(added));
        assertEquals(pending.size() - 1, seen.size());
    }

    @Test
    public void reachPreservesBodyCollisionAndBothDistanceChecks() {
        Vec3d feet = new Vec3d(-1.72, 65.0, 7.57);
        double width = .6, height = 1.8, eyes = 1.62, reach = 4.25;
        AxisAlignedBB body = new AxisAlignedBB(feet.x - width / 2, feet.y, feet.z - width / 2,
                feet.x + width / 2, feet.y + height, feet.z + width / 2);
        for (BlockPos pos : BlockPos.getAllInBox(new BlockPos(-7, 60, 2), new BlockPos(3, 70, 13))) {
            Vec3d center = new Vec3d(pos).add(.5, .5, .5);
            boolean original = !body.intersects(new AxisAlignedBB(pos)) && feet.squareDistanceTo(center) < reach * reach
                    && feet.add(0, eyes, 0).squareDistanceTo(center) < reach * reach;
            assertEquals(pos.toString(), original, WorkStand.canReach(feet, pos, reach, width, height, eyes));
        }
    }

    private static ConstructionPlan.Target target(BlockPos pos) {
        return new ConstructionPlan.Target(pos, Blocks.STONE.getDefaultState(), new ItemStack(Blocks.STONE));
    }
}
