package fi.dy.masa.litematica.printerplus;

import fi.dy.masa.litematica.printer.schematica.SchematicPrinter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.CPacketEntityAction;
import net.minecraft.network.play.server.SPacketBlockChange;
import net.minecraft.network.play.server.SPacketMultiBlockChange;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntPredicate;

/** Handles the extra blocks that are outside the regular Printer's schematic. */
final class TorchPlacement {
    private final AtomicReference<BlockPos> pending = new AtomicReference<>();

    boolean awaiting(BlockPos pos) {
        return pos.equals(pending.get());
    }

    void clear() {
        pending.set(null);
    }

    void receive(Minecraft mc, Packet<?> packet) {
        BlockPos pos = pending.get();
        if (pos == null) return;
        if (packet instanceof SPacketBlockChange) {
            if (pos.equals(((SPacketBlockChange) packet).getBlockPosition())) {
                mc.addScheduledTask(() -> pending.compareAndSet(pos, null));
            }
        } else if (packet instanceof SPacketMultiBlockChange) {
            for (SPacketMultiBlockChange.BlockUpdateData update : ((SPacketMultiBlockChange) packet).getChangedBlocks()) {
                if (pos.equals(update.getPos())) {
                    mc.addScheduledTask(() -> pending.compareAndSet(pos, null));
                    return;
                }
            }
        }
    }

    boolean place(Minecraft mc, BlockPos pos, IntPredicate usableSlot) {
        if (!TorchSurvey.needsTorch(mc, pos)) return false;
        EntityPlayerSP player = mc.player;
        RayTraceResult hit = hit(mc.world, player.getPositionEyes(1.0f), pos,
                mc.playerController.getBlockReachDistance());
        if (hit == null) return false;

        int oldSlot = player.inventory.currentItem;
        if (!SchematicPrinter.INSTANCE.swapToOwnedItem(player.inventory, new ItemStack(Blocks.TORCH), usableSlot)) return false;

        boolean wasSneaking = player.isSneaking();
        if (!wasSneaking) sneak(player, true);
        boolean sent = false;
        try {
            pending.set(pos);
            sent = mc.playerController.processRightClickBlock(player, mc.world, pos.down(),
                    EnumFacing.UP, hit.hitVec, EnumHand.MAIN_HAND) == EnumActionResult.SUCCESS;
            if (sent) player.swingArm(EnumHand.MAIN_HAND);
            return sent;
        } finally {
            if (!sent) pending.compareAndSet(pos, null);
            player.inventory.currentItem = oldSlot;
            if (!wasSneaking) sneak(player, false);
        }
    }

    private static void sneak(EntityPlayerSP player, boolean active) {
        player.setSneaking(active);
        player.connection.sendPacket(new CPacketEntityAction(player, active
                ? CPacketEntityAction.Action.START_SNEAKING : CPacketEntityAction.Action.STOP_SNEAKING));
    }

    static RayTraceResult hit(WorldClient world, Vec3d eyes, BlockPos pos, double reach) {
        Vec3d surface = new Vec3d(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        if (eyes.y <= surface.y || eyes.squareDistanceTo(surface) > reach * reach) return null;
        RayTraceResult hit = world.rayTraceBlocks(eyes, surface.add(0, -0.5, 0), false, true, false);
        return hit != null && pos.down().equals(hit.getBlockPos()) && hit.sideHit == EnumFacing.UP ? hit : null;
    }
}
