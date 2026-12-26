package fi.dy.masa.litematica.printerplus;

import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.input.Keyboard;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class PrinterPlusGui extends GuiScreen {
    private final GuiScreen parent;
    private final PrinterPlusController controller = PrinterPlusController.INSTANCE;
    private final String world;
    private PrinterPlusSettings settings;
    private final List<GuiTextField> fields = new ArrayList<>();
    private int regionIndex;
    private int page;
    private int materialOffset;
    private boolean enabled = true;
    private String validation = "";
    private String applied = "";

    public PrinterPlusGui(GuiScreen parent) {
        this.parent = parent;
        world = controller.settingsWorld();
        settings = controller.settings(world);
    }

    @Override
    public void initGui() {
        int left = width / 2 - 155;
        fields.clear();
        buttonList.clear();
        Keyboard.enableRepeatEvents(true);
        add(20, left, 23, 75, "Job");
        add(21, left + 78, 23, 75, "Supply regions");
        add(22, left + 156, 23, 75, "Options");
        add(23, left + 234, 23, 75, "Materials");
        if (page == 0) {
            String[] operations = {"START", "PAUSE", "RESUME", "STOP", "SAVE JOB", "LOAD JOB", "VERIFY"};
            for (int i = 0; i < operations.length; i++) {
                add(i, left + (i % 4) * 78, height - (i < 4 ? 52 : 28), 75, operations[i]);
            }
        } else if (page == 1) {
            ConstructionJob.SupplyRegion region = regionIndex < settings.regions.size() ? settings.regions.get(regionIndex) : null;
            BlockPos here = mc.player == null ? BlockPos.ORIGIN : mc.player.getPosition();
            BlockPos a = region == null ? here : region.first();
            BlockPos b = region == null ? here : region.last();
            String[] input = {region == null ? "Warehouse " + (regionIndex + 1) : region.name,
                    Integer.toString(a.getX()), Integer.toString(a.getY()), Integer.toString(a.getZ()),
                    Integer.toString(b.getX()), Integer.toString(b.getY()), Integer.toString(b.getZ()),
                    Integer.toString(region == null ? mc.world == null ? 0 : mc.world.provider.getDimension() : region.dimension)};
            field(0, left + 99, 62, 210, input[0], 70);
            for (int i = 0; i < 6; i++) {
                field(i + 1, left + 99 + (i % 3) * 55, 87 + (i / 3) * 23, 51, input[i + 1], 12);
            }
            field(7, left + 99, 133, 51, input[7], 12);
            add(31, left + 265, 86, 45, "Here");
            add(32, left + 265, 109, 45, "Here");
            enabled = region == null || region.enabled;
            add(33, left + 158, 132, 74, "Enable region");
            add(39, left + 235, 132, 74, "Disable region");
            add(34, left, 158, 75, "Apply");
            add(35, left + 78, 158, 75, "Delete");
            add(36, left + 157, 158, 32, "<");
            add(37, left + 192, 158, 32, ">");
            add(38, left + 228, 158, 82, "Add region");
        } else if (page == 2) {
            add(40, left, 65, 210, modeButton());
            add(41, left, 155, 210, lightingButton());
            add(44, left + 230, 155, 75, "Apply");
            String slots = settings.protectedSlots.toString();
            field(0, left, 130, 305, slots.substring(1, slots.length() - 1), 135);
        } else {
            add(42, left, height - 25, 75, "<");
            add(43, left + 78, height - 25, 75, ">");
        }
    }

    private void add(int id, int x, int y, int width, String text) {
        buttonList.add(new GuiButton(id, x, y, width, 20, PrinterPlusText.t(text)));
    }

    private void field(int i, int x, int y, int width, String text, int limit) {
        GuiTextField field = new GuiTextField(i, fontRenderer, x, y, width, 18);
        field.setMaxStringLength(limit);
        field.setText(text);
        fields.add(field);
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        validation = "";
        applied = "";
        switch (button.id) {
            case 0: case 6:
                controller.start(settings.regions, settings.protectedSlots, settings.mode, button.id == 6, settings.spawnProof);
                break;
            case 1: controller.pause("Paused by user."); break;
            case 2: controller.resume(); break;
            case 3: controller.stop(); break;
            case 4: controller.save(); break;
            case 5: controller.load(); break;
            case 20: case 21: case 22: case 23:
                if (page != button.id - 20 && (page != 2 || saveProtectedSlots())) {
                    page = button.id - 20;
                    initGui();
                }
                break;
            case 31: case 32:
                if (mc.player != null) {
                    BlockPos pos = mc.player.getPosition();
                    int first = button.id == 31 ? 1 : 4;
                    fields.get(first).setText(Integer.toString(pos.getX()));
                    fields.get(first + 1).setText(Integer.toString(pos.getY()));
                    fields.get(first + 2).setText(Integer.toString(pos.getZ()));
                }
                break;
            case 33: enabled = true; break;
            case 39: enabled = false; break;
            case 34: applyRegion(); break;
            case 35:
                if (regionIndex < settings.regions.size()) {
                    List<ConstructionJob.SupplyRegion> regions = new ArrayList<>(settings.regions);
                    regions.remove(regionIndex);
                    if (saveSettings(new PrinterPlusSettings(regions, settings.protectedSlots, settings.mode, settings.spawnProof))) {
                        regionIndex = Math.max(0, Math.min(regionIndex, regions.size() - 1));
                        initGui();
                    }
                }
                break;
            case 36: regionIndex = Math.max(0, regionIndex - 1); initGui(); break;
            case 37: regionIndex = Math.min(settings.regions.size(), regionIndex + 1); initGui(); break;
            case 38: regionIndex = settings.regions.size(); initGui(); break;
            case 40:
                ConstructionJob.Mode[] modes = ConstructionJob.Mode.values();
                ConstructionJob.Mode mode = modes[(settings.mode.ordinal() + 1) % modes.length];
                if (saveSettings(new PrinterPlusSettings(settings.regions, settings.protectedSlots, mode, settings.spawnProof))) {
                    button.displayString = modeButton();
                }
                break;
            case 41:
                if (saveSettings(new PrinterPlusSettings(settings.regions, settings.protectedSlots, settings.mode,
                        !settings.spawnProof))) button.displayString = lightingButton();
                break;
            case 42: materialOffset = Math.max(0, materialOffset - materialRows()); break;
            case 43:
                if (controller.current() != null) {
                    materialOffset = Math.min(materialOffset + materialRows(),
                            Math.max(0, controller.current().requiredMaterials.size() - materialRows()));
                }
                break;
            case 44: if (saveProtectedSlots()) applied = PrinterPlusText.t("Printer+ settings saved."); break;
            default: break;
        }
    }

    private void applyRegion() {
        try {
            BlockPos first = readPosition(1);
            BlockPos last = readPosition(4);
            int dimension = Integer.parseInt(fields.get(7).getText().trim());
            String name = fields.get(0).getText().trim();
            if (name.isEmpty()) throw new NumberFormatException();
            ConstructionJob.SupplyRegion region = new ConstructionJob.SupplyRegion(name, dimension, first, last, enabled);
            List<ConstructionJob.SupplyRegion> regions = new ArrayList<>(settings.regions);
            if (regionIndex == regions.size()) regions.add(region);
            else regions.set(regionIndex, region);
            if (!saveSettings(new PrinterPlusSettings(regions, settings.protectedSlots, settings.mode, settings.spawnProof))) return;
            initGui();
            applied = PrinterPlusText.format("Applied in dimension %d: %s", dimension,
                    PrinterPlusText.t(enabled ? "Enabled" : "Disabled"));
        } catch (NumberFormatException ex) {
            validation = "Enter a name and valid integer coordinates.";
        }
    }

    private BlockPos readPosition(int index) {
        int x = Integer.parseInt(fields.get(index).getText().trim());
        int y = Integer.parseInt(fields.get(index + 1).getText().trim());
        int z = Integer.parseInt(fields.get(index + 2).getText().trim());
        if (Math.abs((long) x) > 30000000L || Math.abs((long) z) > 30000000L || y < 0 || y > 255) {
            throw new NumberFormatException();
        }
        return new BlockPos(x, y, z);
    }

    private boolean saveProtectedSlots() {
        List<Integer> slots = new ArrayList<>();
        String text = fields.get(0).getText().trim();
        try {
            if (!text.isEmpty()) {
                for (String raw : text.split(",", -1)) {
                    int slot = Integer.parseInt(raw.trim());
                    if (slot < 0 || slot > 35) throw new NumberFormatException();
                    if (!slots.contains(slot)) slots.add(slot);
                }
            }
        } catch (NumberFormatException ex) {
            validation = "Use protected slot numbers from 0 to 35.";
            return false;
        }
        return slots.equals(settings.protectedSlots)
                || saveSettings(new PrinterPlusSettings(settings.regions, slots, settings.mode, settings.spawnProof));
    }

    private boolean saveSettings(PrinterPlusSettings updated) {
        if (!controller.saveSettings(world, updated)) {
            validation = "Could not save Printer+ settings.";
            return false;
        }
        settings = updated;
        return true;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        int left = width / 2 - 155;
        drawCenteredString(fontRenderer, "Printer+", width / 2, 8, 0xFFFFCC66);
        if (page == 0) {
            SchematicPlacement selected = PrinterPlusController.selected();
            int row = 51;
            if (selected != null) {
                drawLine(left, row, selected.getName());
                row += 12;
                BlockPos origin = selected.getOrigin();
                drawLine(left, row, origin.getX() + ", " + origin.getY() + ", " + origin.getZ() + " | "
                        + selected.getRotation().name() + " / " + selected.getMirror().name()
                        + (mc.world == null ? "" : " | " + PrinterPlusText.t("Dimension") + " " + mc.world.provider.getDimension()));
                row += 14;
            }
            if (mc.world != null) {
                drawSupplyStatus(left, row);
                row += 12;
            }
            for (String line : controller.statusLines()) {
                if (row >= height - 56) break;
                drawLine(left, row, line);
                row += 11;
            }
        } else if (page == 1) {
            String regionLabel = regionIndex < settings.regions.size()
                    ? PrinterPlusText.format("Region %d / %d", regionIndex + 1, settings.regions.size())
                    : PrinterPlusText.t("Unregistered region. Press Apply.");
            drawLine(left, 49, regionLabel + " | " + PrinterPlusText.t(enabled ? "Enabled" : "Disabled"));
            drawLine(left, 66, PrinterPlusText.t("Name"));
            drawLine(left, 91, PrinterPlusText.t("Start X Y Z"));
            drawLine(left, 114, PrinterPlusText.t("End X Y Z"));
            drawLine(left, 137, PrinterPlusText.t("Dimension"));
            if (mc.world != null) drawSupplyStatus(left, 185);
        } else if (page == 2) {
            drawLine(left, 93, PrinterPlusText.t("Ground movement") + " · Baritone");
            drawLine(left, 116, PrinterPlusText.t("Protected slots (0–35, comma separated)"));
            int row = 182;
            for (String line : controller.movementLines()) {
                drawLine(left, row, line);
                row += 11;
            }
        } else {
            drawLine(left, 52, PrinterPlusText.t("Materials in analyzed sections"));
            ConstructionJob job = controller.current();
            if (job != null) {
                int row = 0;
                int index = 0;
                for (java.util.Map.Entry<String, Integer> material : job.requiredMaterials.entrySet()) {
                    if (index++ < materialOffset) continue;
                    if (row >= materialRows()) break;
                    drawLine(left, 67 + (row++ * 11), material.getValue() + " × " + material.getKey());
                }
            }
        }
        for (GuiTextField field : fields) field.drawTextBox();
        if (!validation.isEmpty()) drawCenteredString(fontRenderer, PrinterPlusText.t(validation), width / 2, height - 15, 0xFFFF5555);
        else if (!applied.isEmpty()) drawCenteredString(fontRenderer, applied, width / 2, height - 15, 0xFF77FF77);
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    private int materialRows() { return Math.max(1, (height - 95) / 11); }

    private String modeButton() {
        return PrinterPlusText.t("Construction mode") + "  " + settings.mode.name();
    }

    private String lightingButton() {
        return PrinterPlusText.t("Torch spawn-proofing") + " · " + PrinterPlusText.t(settings.spawnProof ? "Enabled" : "Disabled");
    }

    private void drawSupplyStatus(int x, int y) {
        int dimension = mc.world.provider.getDimension();
        long active = settings.regions.stream().filter(region -> region.isEnabledIn(dimension)).count();
        drawLine(x, y, PrinterPlusText.format("Dimension %d: %d active supply regions", dimension, active));
    }

    private void drawLine(int x, int y, String value) {
        drawString(fontRenderer, fontRenderer.trimStringToWidth(value, Math.min(width - 12, 310)), x, y, 0xFFFFFF);
    }

    @Override
    protected void keyTyped(char character, int key) throws IOException {
        if (key == Keyboard.KEY_ESCAPE) {
            if (page == 2 && !saveProtectedSlots()) return;
            mc.displayGuiScreen(parent);
            return;
        }
        for (GuiTextField field : fields) if (field.textboxKeyTyped(character, key)) return;
        super.keyTyped(character, key);
    }

    @Override
    protected void mouseClicked(int x, int y, int button) throws IOException {
        for (GuiTextField field : fields) field.mouseClicked(x, y, button);
        super.mouseClicked(x, y, button);
    }

    @Override
    public void updateScreen() {
        for (GuiTextField field : fields) field.updateCursorCounter();
    }

    @Override
    public void onGuiClosed() {
        if (page == 2 && !fields.isEmpty()) saveProtectedSlots();
        Keyboard.enableRepeatEvents(false);
    }

    @Override
    public boolean doesGuiPauseGame() { return false; }
}
