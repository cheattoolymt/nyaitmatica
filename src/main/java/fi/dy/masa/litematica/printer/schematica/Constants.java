package fi.dy.masa.litematica.printer.schematica;

public final class Constants {
    public static final class Inventory {
        public static final class Size {
            public static final int CRAFTING_OUT = 1;
            public static final int CRAFTING_IN = 4;
            public static final int ARMOR = 4;
            public static final int INVENTORY = 3 * 9;
            public static final int HOTBAR = 9;
        }

        public static final class SlotOffset {
            public static final int CRAFTING_OUT = 0;
            public static final int CRAFTING_IN = CRAFTING_OUT + Size.CRAFTING_OUT;
            public static final int ARMOR = CRAFTING_IN + Size.CRAFTING_IN;
            public static final int INVENTORY = ARMOR + Size.ARMOR;
            public static final int HOTBAR = INVENTORY + Size.INVENTORY;
        }

        public static final class InventoryOffset {
            public static final int HOTBAR = 0;
            public static final int INVENTORY = HOTBAR + 9;
        }
    }

}
