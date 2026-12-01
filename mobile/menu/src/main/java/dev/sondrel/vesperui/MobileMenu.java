package dev.sondrel.vesperui;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.network.chat.Component;
import sonder.hud.Menu;
import vesper.cosmetics.WardrobeScreen;
import vesper.cosmetics.MobileCape;

public final class MobileMenu extends Screen {
    private final Screen parent;
    private final Path game = FabricLoader.getInstance().getGameDir();
    private final Path library = game.resolve("vesper-library");
    private final Properties inventory = new Properties();
    private final Properties dependencies = new Properties();
    private boolean performance;
    private int page;
    private String status = "";

    public MobileMenu(Screen parent) {
        super(Component.literal("Vesper Mobile"));
        this.parent = parent;
        try (Reader reader = Files.newBufferedReader(library.resolve("catalog.properties"))) {
            inventory.load(reader);
            try (Reader deps = Files.newBufferedReader(library.resolve("dependencies.properties"))) {
                dependencies.load(deps);
            }
        } catch (IOException ex) {
            status = "Performance catalog unavailable";
        }
    }

    private Button button(String label, int x, int y, int width, Runnable action) {
        return addRenderableWidget(Button.builder(Component.literal(label), b -> action.run())
            .bounds(x, y, width, 20).build());
    }

    @Override protected void init() {
        int x = width / 2 - 100;
        if (!performance) {
            int y = Math.max(20, height / 2 - 65);
            button("Wardrobe", x, y, 200, () -> minecraft.setScreen(new WardrobeScreen())).active = minecraft.player != null;
            button("HUD editor", x, y + 22, 200, () -> minecraft.setScreen(new Menu())).active = minecraft.player != null;
            button("Resource packs", x, y + 44, 200, () -> {
                var repository = minecraft.getResourcePackRepository();
                repository.reload();
                minecraft.setScreen(new PackSelectionScreen(repository, packs -> {
                    minecraft.options.updateResourcePacks(packs);
                    minecraft.setScreen(this);
                }, game.resolve("resourcepacks"), Component.translatable("resourcePack.title")));
            });
            button("Performance mods", x, y + 66, 200, () -> {
                performance = true;
                rebuildWidgets();
            }).active = !inventory.isEmpty();
            button("Import custom cape", x, y + 88, 200, this::importCape);
        } else {
            List<String> mods = inventory.stringPropertyNames().stream().sorted().toList();
            int rows = Math.max(1, (height - 95) / 21);
            for (int row = 0; row < rows && page * rows + row < mods.size(); row++) {
                String slug = mods.get(page * rows + row);
                boolean active = Files.isRegularFile(target(slug));
                button(slug + (active ? "  ON" : "  OFF"), x, 24 + row * 21, 200, () -> toggle(slug));
            }
            button("Previous", x, height - 66, 98, () -> { page--; rebuildWidgets(); }).active = page > 0;
            button("Next", x + 102, height - 66, 98, () -> { page++; rebuildWidgets(); }).active = (page + 1) * rows < mods.size();
        }
        button("Back", x, height - 24, 200, this::onClose);
    }

    private void importCape() {
        Path png = game.resolve("resourcepacks/vesper-cape.png");
        if (!Files.isRegularFile(png)) {
            status = "Place vesper-cape.png in resourcepacks";
            return;
        }
        try {
            MobileCape.equip(png);
            status = "Custom cape equipped";
        } catch (IOException ex) {
            status = ex.getMessage();
        }
    }

    private Path target(String slug) { return game.resolve("mods").resolve(inventory.getProperty(slug)); }

    private List<String> requires(String slug) {
        String value = dependencies.getProperty(slug, "");
        return value.isBlank() ? List.of() : List.of(value.split(","));
    }

    private void toggle(String slug) {
        Path target = target(slug);
        Path source = library.resolve(inventory.getProperty(slug));
        try {
            if (Files.exists(target)) {
                String dependent = inventory.stringPropertyNames().stream().filter(other ->
                    requires(other).contains(slug) && Files.isRegularFile(target(other))).sorted().findFirst().orElse(null);
                if (dependent != null) {
                    status = "Turn off " + dependent + " first";
                } else if (Files.mismatch(source, target) != -1) {
                    status = "A different version is installed";
                } else {
                    Files.delete(target);
                    status = "Restart Minecraft to apply";
                }
            } else {
                for (String dependency : requires(slug)) {
                    if (!Files.isRegularFile(target(dependency))) {
                        status = "Turn on " + dependency + " first";
                        rebuildWidgets();
                        return;
                    }
                }
                Path temp = Files.createTempFile(target.getParent(), ".vesper-", ".part");
                try {
                    Files.copy(source, temp, StandardCopyOption.REPLACE_EXISTING);
                    Files.move(temp, target);
                } finally {
                    Files.deleteIfExists(temp);
                }
                status = "Restart Minecraft to apply";
            }
        } catch (IOException ex) {
            status = "Couldn't update " + slug;
        }
        rebuildWidgets();
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(font, performance ? "Vesper performance" : "Vesper Mobile", width / 2, 8, 0xffd5b5ff);
        if (!status.isEmpty()) graphics.drawCenteredString(font, status, width / 2, height - 40, -1);
    }

    @Override public void onClose() {
        if (performance) {
            performance = false;
            page = 0;
            rebuildWidgets();
        } else {
            minecraft.setScreen(parent);
        }
    }
}
