package fi.dy.masa.litematica.printerplus;

import net.minecraft.item.ItemStack;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Inventory as seen by the Printer, including its configured swap slots. */
final class PlacementStock {
    private static final int HOTBAR_SIZE = 9;
    private final Map<String, Integer> hotbar = new HashMap<>();
    private final Map<String, Integer> storage = new HashMap<>();
    private final boolean emptyHotbar;
    private final boolean canSwap;

    PlacementStock(List<ItemStack> inventory, List<Integer> protectedSlots, Collection<Integer> swapSlots,
                   Predicate<ItemStack> constructionMaterial) {
        boolean empty = false;
        for (int slot = 0; slot < inventory.size(); slot++) {
            if (protectedSlots.contains(slot)) continue;
            ItemStack stack = inventory.get(slot);
            if (stack.isEmpty()) {
                if (slot < HOTBAR_SIZE) {
                    empty = true;
                }
            } else {
                Map<String, Integer> counts = slot < HOTBAR_SIZE ? hotbar : storage;
                counts.merge(ConstructionPlan.materialKey(stack), stack.getCount(), Math::max);
            }
        }
        emptyHotbar = empty;
        canSwap = hasSwapSlot(inventory, protectedSlots, swapSlots, constructionMaterial);
    }

    static boolean hasSwapSlot(List<ItemStack> inventory, List<Integer> protectedSlots,
                               Collection<Integer> swapSlots, Predicate<ItemStack> constructionMaterial) {
        for (int configured : swapSlots) {
            int slot = configured % HOTBAR_SIZE;
            if (!protectedSlots.contains(slot)
                    && (inventory.get(slot).isEmpty() || constructionMaterial.test(inventory.get(slot)))) return true;
        }
        return false;
    }

    boolean canPlace(ConstructionPlan.Target target) {
        int count = hotbar.getOrDefault(target.materialId, 0);
        int stored = canSwap ? storage.getOrDefault(target.materialId, 0) : 0;
        return Math.max(count, stored) >= Math.max(1, target.material.getCount());
    }

    boolean canRestock(ConstructionPlan.Target target) {
        return canSwap || emptyHotbar || hotbar.containsKey(target.materialId);
    }
}
