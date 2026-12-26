package fi.dy.masa.litematica.printer.schematica;

import fi.dy.masa.litematica.printer.schematica.math.BlockPosHelper;
import fi.dy.masa.litematica.printer.schematica.state.BlockStateHelper;
import fi.dy.masa.litematica.printer.schematica.nbtsync.NBTSync;
import fi.dy.masa.litematica.printer.schematica.nbtsync.SyncRegistry;
import fi.dy.masa.litematica.printer.schematica.registry.PlacementData;
import fi.dy.masa.litematica.printer.schematica.registry.PlacementRegistry;
import fi.dy.masa.litematica.printer.schematica.util.BlockStateToItemStack;
import fi.dy.masa.litematica.printer.PrinterSchematic;
import fi.dy.masa.litematica.printer.PrinterConfig;
import fi.dy.masa.litematica.printer.schematica.Constants;
import fi.dy.masa.litematica.Litematica;
import net.minecraft.block.Block;
import net.minecraft.block.BlockFalling;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.ClickType;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemBucket;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.CPacketEntityAction;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import fi.dy.masa.malilib.util.IntBoundingBox;
import net.minecraftforge.fluids.BlockFluidBase;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.function.Consumer;

public class SchematicPrinter {
    public static final SchematicPrinter INSTANCE = new SchematicPrinter();

    private final Minecraft minecraft = Minecraft.getMinecraft();

    private boolean isEnabled = true;
    private boolean isPrinting = false;

    private PrinterSchematic schematic = null;
    private final Set<BlockPos> pendingSupportUpdates = new HashSet<>();
    private final HashMap<BlockPos, Byte> timeout = new HashMap<>();
    private HashMap<BlockPos, Integer> syncBlacklist = new HashMap<BlockPos, Integer>();

    public boolean isEnabled() {
        return this.isEnabled;
    }

    public void setEnabled(final boolean isEnabled) {
        this.isEnabled = isEnabled;
    }

    public boolean togglePrinting() {
        this.isPrinting = !this.isPrinting && this.schematic != null;
        return this.isPrinting;
    }

    public boolean isPrinting() {
        return this.isPrinting;
    }

    public void setPrinting(final boolean isPrinting) {
        this.isPrinting = isPrinting;
    }

    public PrinterSchematic getSchematic() {
        return this.schematic;
    }

    public void setSchematic(final PrinterSchematic schematic) {
        this.isPrinting = false;
        this.schematic = schematic;
        refresh();
    }

    public void refresh() {
        this.timeout.clear();
        this.syncBlacklist.clear();
    }

    public void resetPendingSupportUpdates() {
        this.pendingSupportUpdates.clear();
    }

    public void onServerBlockUpdate(final BlockPos pos) {
        this.pendingSupportUpdates.remove(pos);
    }

    public void onClientChunkUnload(final int x, final int z) {
        this.pendingSupportUpdates.removeIf(pos -> (pos.getX() >> 4) == x && (pos.getZ() >> 4) == z);
    }

    public boolean print(final WorldClient world, final EntityPlayerSP player, final Vec3d playerPosition) {
        return this.print(world, player, playerPosition, null, null, null);
    }

    public boolean isAwaitingServer(BlockPos pos)
    {
        return this.pendingSupportUpdates.contains(pos);
    }

    public void printTargets(final WorldClient world, final EntityPlayerSP player, final Vec3d playerPosition,
                             final List<BlockPos> targets, final IntPredicate usableSlot, final Consumer<BlockPos> placed) {
        this.print(world, player, playerPosition, targets, usableSlot, placed);
    }

    private boolean print(final WorldClient world, final EntityPlayerSP player, final Vec3d playerPosition,
                          final List<BlockPos> targets, final IntPredicate usableSlot, final Consumer<BlockPos> placed) {
        final double dX = playerPosition.x - this.schematic.getOrigin().getX();
        final double dY = playerPosition.y - this.schematic.getOrigin().getY();
        final double dZ = playerPosition.z - this.schematic.getOrigin().getZ();
        final int x = (int) Math.floor(dX);
        final int y = (int) Math.floor(dY);
        final int z = (int) Math.floor(dZ);
        final int range = PrinterConfig.PLACE_DISTANCE.getIntegerValue();

        final int minX = Math.max(0, x - range);
        final int maxX = Math.min(this.schematic.getWidth() - 1, x + range);
        final int minY = Math.max(0, y - range);
        final int maxY = Math.min(this.schematic.getHeight() - 1, y + range);
        final int minZ = Math.max(0, z - range);
        final int maxZ = Math.min(this.schematic.getLength() - 1, z + range);

        if (minX > maxX || minY > maxY || minZ > maxZ) {
            return false;
        }

        final int slot = player.inventory.currentItem;
        final boolean isSneaking = player.isSneaking();

        final IntBoundingBox bounds = this.schematic.clampToLayers(minX, minY, minZ, maxX, maxY, maxZ);
        if (bounds == null) {
            return false;
        }
        this.schematic.prepareChunks(world, bounds);

        syncSneaking(player, true);

        final double blockReachDistance = this.minecraft.playerController.getBlockReachDistance() - 0.1;
        final double blockReachDistanceSq = blockReachDistance * blockReachDistance;
        final BlockPos origin = this.schematic.getOrigin();
        final Iterable<? extends BlockPos> positions = targets == null
                ? BlockPosHelper.getAllInBoxXZY(bounds.minX, bounds.minY, bounds.minZ, bounds.maxX, bounds.maxY, bounds.maxZ)
                : targets;
        for (final BlockPos pos : positions) {
            final BlockPos realPos = targets == null ? origin.add(pos) : pos;
            final BlockPos local = targets == null ? pos : pos.subtract(origin);
            if (targets != null && (local.getX() < bounds.minX || local.getX() > bounds.maxX
                    || local.getY() < bounds.minY || local.getY() > bounds.maxY
                    || local.getZ() < bounds.minZ || local.getZ() > bounds.maxZ)) {
                continue;
            }
            if (local.distanceSqToCenter(dX, dY, dZ) > blockReachDistanceSq) {
                continue;
            }

            try {
                if (placeBlock(world, player, realPos, usableSlot, placed)) {
                    return syncSlotAndSneaking(player, slot, isSneaking, true);
                }
            } catch (final Exception e) {
                Litematica.logger.error("Could not place block!", e);
                return syncSlotAndSneaking(player, slot, isSneaking, false);
            }
        }

        return syncSlotAndSneaking(player, slot, isSneaking, true);
    }

    private boolean syncSlotAndSneaking(final EntityPlayerSP player, final int slot, final boolean isSneaking, final boolean success) {
        player.inventory.currentItem = slot;
        syncSneaking(player, isSneaking);
        return success;
    }

    private boolean placeBlock(final WorldClient world, final EntityPlayerSP player, final BlockPos realPos,
                               final IntPredicate usableSlot, final Consumer<BlockPos> placed) {
        if (!this.schematic.contains(realPos)) {
            return false;
        }

        final byte remaining = this.timeout.getOrDefault(realPos, (byte) 0);
        if (remaining > 0) {
            if (remaining == 1) {
                this.timeout.remove(realPos);
            } else {
                this.timeout.put(realPos, (byte) (remaining - 1));
            }
            return false;
        }

        final World schematicWorld = this.schematic.getWorld();
        final IBlockState blockState = schematicWorld.getBlockState(realPos);
        final IBlockState realBlockState = world.getBlockState(realPos);
        final Block realBlock = realBlockState.getBlock();

        if (BlockStateHelper.areBlockStatesEqual(blockState, realBlockState)) {
            // TODO: clean up this mess
            final NBTSync handler = SyncRegistry.INSTANCE.getHandler(realBlock);
            if (handler != null) {
                markTimeout(realPos);

                Integer tries = this.syncBlacklist.get(realPos);
                if (tries == null) {
                    tries = 0;
                } else if (tries >= 10) {
                    return false;
                }

                Litematica.logger.trace("Trying to sync block at {} {}", realPos, tries);
                final boolean success = handler.execute(player, schematicWorld, realPos, world, realPos);
                if (success) {
                    this.syncBlacklist.put(realPos, tries + 1);
                }

                return success;
            }

            return false;
        }

        if (usableSlot == null && PrinterConfig.DESTROY_BLOCKS.getBooleanValue() && !world.isAirBlock(realPos) && this.minecraft.playerController.isInCreativeMode()) {
            this.minecraft.playerController.clickBlock(realPos, EnumFacing.DOWN);

            markTimeout(realPos);

            return !PrinterConfig.DESTROY_INSTANTLY.getBooleanValue();
        }

        if (schematicWorld.isAirBlock(realPos)) {
            return false;
        }

        if (!realBlock.isReplaceable(world, realPos)) {
            return false;
        }

        if (isFallingBlock(blockState.getBlock()) && !hasStableSupport(world, realPos)) {
            return false;
        }

        final ItemStack itemStack = BlockStateToItemStack.getItemStack(blockState, new RayTraceResult(player), schematicWorld, realPos, player);
        if (itemStack.isEmpty()) {
            Litematica.logger.debug("{} is missing a mapping!", blockState);
            return false;
        }

        if (placeBlock(world, player, realPos, blockState, itemStack, usableSlot)) {
            // processRightClickBlock may place the block locally before the server accepts it.
            // A falling block in this or the next pass must not use that predicted support.
            if (world.getBlockState(realPos) != realBlockState) {
                this.pendingSupportUpdates.add(realPos);
            }
            markTimeout(realPos);
            if (placed != null) placed.accept(realPos);

            if (!PrinterConfig.PLACE_INSTANTLY.getBooleanValue()) {
                return true;
            }
        }

        return false;
    }

    private static boolean isFallingBlock(final Block block) {
        return block instanceof BlockFalling || block == Blocks.DRAGON_EGG;
    }

    private boolean hasStableSupport(final WorldClient world, final BlockPos pos) {
        for (BlockPos support = pos.down(); support.getY() >= 0; support = support.down()) {
            if (!world.isBlockLoaded(support) || this.pendingSupportUpdates.contains(support)) {
                return false;
            }

            final IBlockState state = world.getBlockState(support);
            if (BlockFalling.canFallThrough(state) || state.getBlock().isReplaceable(world, support)) {
                return false;
            }
            if (!isFallingBlock(state.getBlock())) {
                return true;
            }
        }

        return false;
    }

    private void markTimeout(final BlockPos pos) {
        final int ticks = PrinterConfig.TIMEOUT.getIntegerValue();
        if (ticks > 0) {
            this.timeout.put(pos, (byte) ticks);
        }
    }

    private boolean isSolid(final World world, final BlockPos pos, final EnumFacing side) {
        final BlockPos offset = pos.offset(side);

        final IBlockState blockState = world.getBlockState(offset);
        final Block block = blockState.getBlock();

        if (block == null) {
            return false;
        }

        if (block.isAir(blockState, world, offset)) {
            return false;
        }

        if (block instanceof BlockFluidBase) {
            return false;
        }

        if (block.isReplaceable(world, offset)) {
            return false;
        }

        return true;
    }

    private List<EnumFacing> getSolidSides(final World world, final BlockPos pos) {
        if (!PrinterConfig.PLACE_ADJACENT.getBooleanValue()) {
            return Arrays.asList(EnumFacing.VALUES);
        }

        final List<EnumFacing> list = new ArrayList<EnumFacing>();

        for (final EnumFacing side : EnumFacing.VALUES) {
            if (isSolid(world, pos, side)) {
                list.add(side);
            }
        }

        return list;
    }

    private boolean placeBlock(final WorldClient world, final EntityPlayerSP player, final BlockPos pos, final IBlockState blockState, final ItemStack itemStack, final IntPredicate usableSlot) {
        if (itemStack.getItem() instanceof ItemBucket) {
            return false;
        }

        final PlacementData data = PlacementRegistry.INSTANCE.getPlacementData(blockState, itemStack);
        if (data != null && !data.isValidPlayerFacing(blockState, player, pos, world)) {
            return false;
        }

        final List<EnumFacing> solidSides = getSolidSides(world, pos);

        if (solidSides.size() == 0) {
            return false;
        }

        final EnumFacing direction;
        final float offsetX;
        final float offsetY;
        final float offsetZ;
        final int extraClicks;

        if (data != null) {
            final List<EnumFacing> validDirections = data.getValidBlockFacings(solidSides, blockState);
            if (validDirections.size() == 0) {
                return false;
            }

            direction = validDirections.get(0);
            offsetX = data.getOffsetX(blockState);
            offsetY = data.getOffsetY(blockState);
            offsetZ = data.getOffsetZ(blockState);
            extraClicks = data.getExtraClicks(blockState);
        } else {
            direction = solidSides.get(0);
            offsetX = 0.5f;
            offsetY = 0.5f;
            offsetZ = 0.5f;
            extraClicks = 0;
        }

        if (usableSlot == null ? !swapToItem(player.inventory, itemStack)
                : !swapToOwnedItem(player.inventory, itemStack, usableSlot)) {
            return false;
        }

        return placeBlock(world, player, pos, direction, offsetX, offsetY, offsetZ, extraClicks);
    }

    private boolean placeBlock(final WorldClient world, final EntityPlayerSP player, final BlockPos pos, final EnumFacing direction, final float offsetX, final float offsetY, final float offsetZ, final int extraClicks) {
        final EnumHand hand = EnumHand.MAIN_HAND;
        final ItemStack itemStack = player.getHeldItem(hand);
        boolean success = false;

        if (!this.minecraft.playerController.isInCreativeMode() && !itemStack.isEmpty() && itemStack.getCount() <= extraClicks) {
            return false;
        }

        final BlockPos offset = pos.offset(direction);
        final EnumFacing side = direction.getOpposite();
        final Vec3d hitVec = new Vec3d(offset.getX() + offsetX, offset.getY() + offsetY, offset.getZ() + offsetZ);

        success = placeBlock(world, player, itemStack, offset, side, hitVec, hand);
        for (int i = 0; success && i < extraClicks; i++) {
            success = placeBlock(world, player, itemStack, offset, side, hitVec, hand);
        }

        if (itemStack.getCount() == 0 && success) {
            player.inventory.mainInventory.set(player.inventory.currentItem, ItemStack.EMPTY);
        }

        return success;
    }

    private boolean placeBlock(final WorldClient world, final EntityPlayerSP player, final ItemStack itemStack, final BlockPos pos, final EnumFacing side, final Vec3d hitVec, final EnumHand hand) {
        // FIXME: where did this event go?
        /*
        if (ForgeEventFactory.onPlayerInteract(player, Action.RIGHT_CLICK_BLOCK, world, pos, side, hitVec).isCanceled()) {
            return false;
        }
        */

        // FIXME: when an adjacent block is not required the blocks should be placed 1 block away from the actual position (because air is replaceable)
        final BlockPos actualPos = PrinterConfig.PLACE_ADJACENT.getBooleanValue() ? pos : pos.offset(side);
        final EnumActionResult result = this.minecraft.playerController.processRightClickBlock(player, world, actualPos, side, hitVec, hand);
        if ((result != EnumActionResult.SUCCESS)) {
            return false;
        }

        player.swingArm(hand);
        return true;
    }

    private void syncSneaking(final EntityPlayerSP player, final boolean isSneaking) {
        player.setSneaking(isSneaking);
        player.connection.sendPacket(new CPacketEntityAction(player, isSneaking ? CPacketEntityAction.Action.START_SNEAKING : CPacketEntityAction.Action.STOP_SNEAKING));
    }

    private boolean swapToItem(final InventoryPlayer inventory, final ItemStack itemStack) {
        return swapToItem(inventory, itemStack, true);
    }

    private boolean swapToItem(final InventoryPlayer inventory, final ItemStack itemStack, final boolean swapSlots) {
        final int slot = getInventorySlotWithItem(inventory, itemStack);

        if (this.minecraft.playerController.isInCreativeMode() && (slot < Constants.Inventory.InventoryOffset.HOTBAR || slot >= Constants.Inventory.InventoryOffset.HOTBAR + Constants.Inventory.Size.HOTBAR) && PrinterConfig.SWAP_SLOTS_QUEUE.size() > 0) {
            inventory.currentItem = getNextSlot();
            inventory.setInventorySlotContents(inventory.currentItem, itemStack.copy());
            this.minecraft.playerController.sendSlotPacket(inventory.getStackInSlot(inventory.currentItem), Constants.Inventory.SlotOffset.HOTBAR + inventory.currentItem);
            return true;
        }

        if (slot >= Constants.Inventory.InventoryOffset.HOTBAR && slot < Constants.Inventory.InventoryOffset.HOTBAR + Constants.Inventory.Size.HOTBAR) {
            inventory.currentItem = slot;
            return true;
        } else if (swapSlots && slot >= Constants.Inventory.InventoryOffset.INVENTORY && slot < Constants.Inventory.InventoryOffset.INVENTORY + Constants.Inventory.Size.INVENTORY) {
            if (swapSlots(inventory, slot)) {
                return swapToItem(inventory, itemStack, false);
            }
        }

        return false;
    }

    /** Selects a carried stack for an externally managed job without touching protected slots. */
    public boolean swapToOwnedItem(InventoryPlayer inventory, ItemStack required, IntPredicate usableSlot) {
        int storage = -1;
        int quantity = Math.max(1, required.getCount());
        for (int i = 0; i < inventory.mainInventory.size(); i++) {
            ItemStack stack = inventory.mainInventory.get(i);
            if (!usableSlot.test(i) || stack.getCount() < quantity || !ItemStack.areItemsEqual(stack, required)
                    || !ItemStack.areItemStackTagsEqual(stack, required)) continue;
            if (i < Constants.Inventory.Size.HOTBAR) {
                inventory.currentItem = i;
                return true;
            }
            if (storage < 0) storage = i;
        }
        if (storage < 0) return false;

        int destination = -1;
        for (int configured : PrinterConfig.SWAP_SLOTS_QUEUE) {
            int slot = configured % Constants.Inventory.Size.HOTBAR;
            if (!usableSlot.test(slot)) continue;
            if (inventory.getStackInSlot(slot).isEmpty()) {
                destination = slot;
                break;
            }
            if (destination < 0 || slot != inventory.currentItem) destination = slot;
        }
        if (destination < 0) return false;
        // SWAP preserves the displaced stack in the slot the material came from.
        if (!swapSlots(storage, destination)) return false;
        inventory.currentItem = destination;
        return true;
    }

    private int getInventorySlotWithItem(final InventoryPlayer inventory, final ItemStack itemStack) {
        for (int i = 0; i < inventory.mainInventory.size(); i++) {
            if (inventory.mainInventory.get(i).isItemEqual(itemStack)) {
                return i;
            }
        }
        return -1;
    }

    private boolean swapSlots(final InventoryPlayer inventory, final int from) {
        if (PrinterConfig.SWAP_SLOTS_QUEUE.size() > 0) {
            final int slot = getNextSlot();

            swapSlots(from, slot);
            return true;
        }

        return false;
    }

    private int getNextSlot() {
        final int slot = PrinterConfig.SWAP_SLOTS_QUEUE.poll() % Constants.Inventory.Size.HOTBAR;
        PrinterConfig.SWAP_SLOTS_QUEUE.offer(slot);
        return slot;
    }

    private boolean swapSlots(final int from, final int to) {
        return this.minecraft.playerController.windowClick(this.minecraft.player.inventoryContainer.windowId, from, to, ClickType.SWAP, this.minecraft.player) == ItemStack.EMPTY;
    }
}
