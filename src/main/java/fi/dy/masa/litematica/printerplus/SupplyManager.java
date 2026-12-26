package fi.dy.masa.litematica.printerplus;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.ClickType;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.ContainerShulkerBox;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.CPacketClickWindow;
import net.minecraft.network.play.server.SPacketConfirmTransaction;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.tileentity.TileEntityShulkerBox;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.Chunk;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class SupplyManager {
    enum Transfer { OPENING, BUSY, EXHAUSTED, FULL, UNOPENABLE, UNSYNCED, INTERRUPTED }

    private final Set<BlockPos> tried = new HashSet<>();
    private final Set<ChunkPos> triedChunks = new HashSet<>();
    private boolean unregisteredChestHalf;
    private boolean unloadedChestNeighbor;
    private Container opened;
    private BlockPos opening;
    private int ticks;
    private int contentsWindow = -1;
    private int settle;
    private Slot source;
    private Slot destination;
    private ItemStack moving = ItemStack.EMPTY;
    private int expectedSource;
    private int expectedDestination;
    private boolean moved;
    private boolean failed;
    private volatile int transferWindow = -1;
    private boolean sending;
    private final Set<Short> outstanding = ConcurrentHashMap.newKeySet();
    private volatile boolean rejected;
    private boolean sent;

    void contentsReceived(int window) {
        if (opening != null || (opened != null && opened.windowId == window)) contentsWindow = window;
    }

    void sent(CPacketClickWindow packet) {
        if (sending && packet.getWindowId() == transferWindow) {
            outstanding.add(packet.getActionNumber());
            sent = true;
        }
    }

    void confirmed(SPacketConfirmTransaction packet) {
        if (packet.getWindowId() == transferWindow && outstanding.contains(packet.getActionNumber())) {
            if (!packet.wasAccepted()) rejected = true;
            outstanding.remove(packet.getActionNumber());
        }
    }

    boolean pending() { return settle > 0; }

    boolean settleOnPause() {
        if (settle <= 0) return true;
        if (rejected || outstanding.isEmpty() || --settle <= 0) {
            settle = 0;
            return true;
        }
        return false;
    }

    void reset(Minecraft mc) {
        close(mc);
        tried.clear();
        triedChunks.clear();
        unregisteredChestHalf = unloadedChestNeighbor = false;
    }

    boolean hasUnregisteredChestHalf() { return unregisteredChestHalf; }
    boolean hasUnloadedChestNeighbor() { return unloadedChestNeighbor; }

    boolean ownsScreen(Minecraft mc) {
        return mc.player != null && mc.currentScreen instanceof GuiContainer
                && ((opened != null && mc.player.openContainer == opened)
                || (opening != null && compatible(mc.player.openContainer)));
    }

    private boolean contains(ConstructionJob job, BlockPos pos) {
        for (ConstructionJob.SupplyRegion region : job.regions) {
            if (region.dimension == job.dimension && region.contains(pos)) return true;
        }
        return false;
    }

    private BlockPos valid(Minecraft mc, ConstructionJob job, TileEntity tile) {
        BlockPos pos = tile.getPos();
        if (!contains(job, pos)) return null;
        if (tile instanceof TileEntityShulkerBox) return pos;
        if (!(tile instanceof TileEntityChest)) return null;
        BlockPos canonical = pos;
        for (EnumFacing direction : EnumFacing.HORIZONTALS) {
            BlockPos adjacent = pos.offset(direction);
            if (!ConstructionPlan.loaded(mc, adjacent)) {
                unloadedChestNeighbor = true;
                return null;
            }
            if (mc.world.getTileEntity(adjacent) instanceof TileEntityChest
                    && mc.world.getBlockState(pos).getBlock() == mc.world.getBlockState(adjacent).getBlock()) {
                if (!contains(job, adjacent)) {
                    unregisteredChestHalf = true;
                    return null;
                }
                if (adjacent.toLong() < canonical.toLong()) canonical = adjacent;
            }
        }
        return canonical;
    }

    BlockPos choose(Minecraft mc, ConstructionJob job) {
        List<BlockPos> candidates = new ArrayList<>();
        BlockPos feet = mc.player.getPosition();
        int radius = mc.gameSettings.renderDistanceChunks;
        for (int x = (feet.getX() >> 4) - radius; x <= (feet.getX() >> 4) + radius; x++) {
            for (int z = (feet.getZ() >> 4) - radius; z <= (feet.getZ() >> 4) + radius; z++) {
                if (!inWarehouse(job, x, z)) continue;
                Chunk chunk = mc.world.getChunkProvider().getLoadedChunk(x, z);
                if (chunk == null) continue;
                for (TileEntity tile : chunk.getTileEntityMap().values()) {
                    BlockPos pos = valid(mc, job, tile);
                    if (pos != null && !tried.contains(pos)) candidates.add(pos);
                }
            }
        }
        return candidates.stream().min(Comparator.comparingDouble(feet::distanceSq)).orElse(null);
    }

    private boolean inWarehouse(ConstructionJob job, int x, int z) {
        for (ConstructionJob.SupplyRegion region : job.regions) {
            if (region.dimension != job.dimension || !region.enabled) continue;
            BlockPos a = region.first();
            BlockPos b = region.last();
            if (x >= (Math.min(a.getX(), b.getX()) >> 4) && x <= (Math.max(a.getX(), b.getX()) >> 4)
                    && z >= (Math.min(a.getZ(), b.getZ()) >> 4) && z <= (Math.max(a.getZ(), b.getZ()) >> 4)) return true;
        }
        return false;
    }

    BlockPos discover(Minecraft mc, ConstructionJob job) {
        BlockPos feet = mc.player.getPosition();
        BlockPos best = null;
        double distance = Double.POSITIVE_INFINITY;
        for (ConstructionJob.SupplyRegion region : job.regions) {
            if (!region.enabled || region.dimension != job.dimension) continue;
            BlockPos a = region.first();
            BlockPos b = region.last();
            int minX = Math.min(a.getX(), b.getX()) >> 4;
            int maxX = Math.max(a.getX(), b.getX()) >> 4;
            int minZ = Math.min(a.getZ(), b.getZ()) >> 4;
            int maxZ = Math.max(a.getZ(), b.getZ()) >> 4;
            int nearestX = Math.max(minX, Math.min(feet.getX() >> 4, maxX));
            int nearestZ = Math.max(minZ, Math.min(feet.getZ() >> 4, maxZ));
            for (int radius = 0; radius <= mc.gameSettings.renderDistanceChunks + 2; radius++) {
                for (int x = Math.max(minX, nearestX - radius); x <= Math.min(maxX, nearestX + radius); x++) {
                    for (int z = Math.max(minZ, nearestZ - radius); z <= Math.min(maxZ, nearestZ + radius); z++) {
                        if (Math.max(Math.abs(x - nearestX), Math.abs(z - nearestZ)) != radius) continue;
                        if (mc.world.getChunkProvider().getLoadedChunk(x, z) != null || triedChunks.contains(new ChunkPos(x, z))) continue;
                        BlockPos candidate = new BlockPos((x << 4) + 8, region.first().getY(), (z << 4) + 8);
                        double d = feet.distanceSq(candidate);
                        if (d < distance) {
                            best = candidate;
                            distance = d;
                        }
                    }
                }
                if (best != null) break;
            }
        }
        if (best != null) triedChunks.add(new ChunkPos(best));
        return best;
    }

    void reject(BlockPos pos) {
        tried.add(pos);
    }

    boolean moved() { return moved; }

    Transfer transfer(Minecraft mc, ConstructionJob job, BlockPos pos, Map<String, Integer> demand,
                      ConstructionPlan plan) {
        if (opened == null) return open(mc, job, pos);
        if (mc.player.openContainer != opened || !ownsScreen(mc) || !mc.player.inventory.getItemStack().isEmpty()
                || !ConstructionPlan.loaded(mc, pos) || mc.world.getTileEntity(pos) == null) return Transfer.INTERRUPTED;
        if (contentsWindow != opened.windowId) return ++ticks < 100 ? Transfer.OPENING : Transfer.UNSYNCED;
        if (settle > 0) {
            if (rejected || (--settle == 0 && !outstanding.isEmpty())) return Transfer.INTERRUPTED;
            if (!outstanding.isEmpty()) return Transfer.BUSY;
            settle = 0;
            ItemStack actualSource = source.getStack();
            ItemStack actualDestination = destination.getStack();
            if (actualSource.getCount() != expectedSource || (!actualSource.isEmpty() && !ConstructionPlan.same(moving, actualSource))
                    || actualDestination.getCount() != expectedDestination || !ConstructionPlan.same(moving, actualDestination)) {
                failed = true;
                return Transfer.INTERRUPTED;
            }
            moved = true;
        }
        if (failed) return Transfer.INTERRUPTED;

        boolean needed = false;
        for (Slot slot : opened.inventorySlots) {
            if (slot.inventory == mc.player.inventory || slot.getStack().isEmpty()) continue;
            ItemStack stack = slot.getStack();
            int requested = demand.getOrDefault(ConstructionPlan.materialKey(stack), 0);
            int quantity = requested - plan.stock(mc, job, stack);
            if (quantity <= 0) continue;
            needed = true;
            Slot to = destination(mc, job, stack, plan.usableSlotCount(mc, job));
            if (to == null) continue;
            int capacity = Math.min(to.getSlotStackLimit(), stack.getMaxStackSize()) - to.getStack().getCount();
            int amount = Math.min(Math.min(quantity, capacity), stack.getCount());
            if (amount <= 0) continue;
            moving = stack.copy();
            source = slot;
            destination = to;
            int before = stack.getCount();
            boolean bulk = amount == before || amount == capacity;
            boolean half = !bulk && amount == (before + 1) / 2;
            if (!bulk && !half) amount = Math.min(amount, 8);
            expectedSource = before - amount;
            expectedDestination = to.getStack().getCount() + amount;
            transferWindow = opened.windowId;
            sent = rejected = false;
            sending = true;
            try {
                click(mc, slot, half ? 1 : 0);
                if (bulk || half) click(mc, to, 0);
                else for (int i = 0; i < amount; i++) click(mc, to, 1);
                if (!mc.player.inventory.getItemStack().isEmpty()) click(mc, slot, 0);
            } finally {
                sending = false;
            }
            if (!sent || !mc.player.inventory.getItemStack().isEmpty()) return Transfer.INTERRUPTED;
            settle = 90;
            return Transfer.BUSY;
        }
        return needed ? Transfer.FULL : Transfer.EXHAUSTED;
    }

    private Slot destination(Minecraft mc, ConstructionJob job, ItemStack material, int usableSlots) {
        Slot empty = null;
        for (Slot slot : opened.inventorySlots) {
            int i = slot.getSlotIndex();
            if (slot.inventory != mc.player.inventory || i < 0 || i >= usableSlots || job.protectedSlots.contains(i)
                    || !slot.isItemValid(material)) continue;
            ItemStack present = slot.getStack();
            if (ConstructionPlan.same(present, material) && present.getCount() < Math.min(slot.getSlotStackLimit(), material.getMaxStackSize())) return slot;
            if (present.isEmpty() && (empty == null || (i < 9 && empty.getSlotIndex() >= 9))) empty = slot;
        }
        return empty;
    }

    private Transfer open(Minecraft mc, ConstructionJob job, BlockPos pos) {
        if (opening != null && compatible(mc.player.openContainer) && mc.currentScreen instanceof GuiContainer) {
            opened = mc.player.openContainer;
            opening = null;
            job.containerOpens++;
            return Transfer.BUSY;
        }
        if (opening != null) return ++ticks < 100 ? Transfer.OPENING : Transfer.UNOPENABLE;
        if (mc.currentScreen != null || !mc.player.inventory.getItemStack().isEmpty() || mc.player.isSneaking()
                || !ConstructionPlan.loaded(mc, pos) || mc.world.getTileEntity(pos) == null
                || !pos.equals(valid(mc, job, mc.world.getTileEntity(pos)))) return Transfer.UNOPENABLE;
        Vec3d eyes = mc.player.getPositionEyes(1);
        RayTraceResult hit = mc.world.rayTraceBlocks(eyes, new Vec3d(pos).add(0.5, 0.5, 0.5), false, true, false);
        if (hit == null || !pos.equals(hit.getBlockPos())
                || eyes.squareDistanceTo(hit.hitVec) > Math.pow(mc.playerController.getBlockReachDistance(), 2)) return Transfer.UNOPENABLE;
        EnumActionResult response = mc.playerController.processRightClickBlock(mc.player, mc.world, pos, hit.sideHit, hit.hitVec, EnumHand.MAIN_HAND);
        if (response != EnumActionResult.SUCCESS) return Transfer.UNOPENABLE;
        opening = pos;
        ticks = 0;
        return Transfer.OPENING;
    }

    private static boolean compatible(Container container) {
        return container instanceof ContainerChest || container instanceof ContainerShulkerBox;
    }

    private void click(Minecraft mc, Slot slot, int button) {
        mc.playerController.windowClick(opened.windowId, slot.slotNumber, button, ClickType.PICKUP, mc.player);
    }

    void close(Minecraft mc) {
        if (ownsScreen(mc) && mc.player.inventory.getItemStack().isEmpty()) mc.player.closeScreen();
        clearTransfer();
    }

    void clearTransfer() {
        transferWindow = -1;
        contentsWindow = -1;
        outstanding.clear();
        opened = null;
        opening = null;
        source = destination = null;
        moving = ItemStack.EMPTY;
        moved = failed = false;
        ticks = settle = 0;
    }
}
