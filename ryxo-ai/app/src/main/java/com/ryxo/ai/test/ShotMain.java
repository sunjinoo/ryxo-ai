package com.ryxo.ai.test;

import com.ryxo.ai.core.AppPaths;
import com.ryxo.ai.core.I18n;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.ui.Page;
import com.ryxo.ai.ui.Pages;
import com.ryxo.ai.ui.Skins;
import com.ryxo.ai.ui.Theme;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;

/** Captures one page of the interface to a PNG, so the screens can be looked at without a display. */
public final class ShotMain {

    private ShotMain() { }

    public static void main(String[] args) throws Exception {
        Path home = Files.createTempDirectory("ryxo-shot-");
        AppPaths.init(home);
        Log.init(AppPaths.logs());
        I18n.load("en");
        final String out = args.length > 0 ? args[0] : "/tmp/page.png";
        final String pageClass = args.length > 1 ? args[1] : "com.ryxo.ai.ui.NotesPage";
        final String variant = args.length > 2 ? args[2] : "";
        // A page that shows stored content needs content, or the capture is an empty state.
        if (pageClass.contains("NotesPage")) {
            com.ryxo.ai.notes.NoteStore seed = new com.ryxo.ai.notes.NoteStore(AppPaths.root().resolve("notes"));
            com.ryxo.ai.notes.NoteStore.Note n = seed.create("Board minutes");
            seed.addSection(n, "Decisions", "Ship the Linux build on Thursday. Keep the Windows build on the same branch.");
            seed.addSection(n, "Open questions", "Whether the installer should offer a portable folder as well.");
            n.tags.add("work");
            n.tags.add("board");
            seed.save(n);
            com.ryxo.ai.notes.NoteStore.Note second = seed.create("Grocery list");
            seed.addSection(second, "Saturday", "Bread, olives, tomatoes.");
            second.tags.add("home");
            seed.save(second);
        }
        Platform.startup(() -> { });
        final CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                javafx.scene.layout.Region node;
                Scene scene;
                if ("extensions".equals(pageClass)) {
                    // A page of stored extensions needs one installed, or the capture is an empty state.
                    Path extRoot = home.resolve("extensions");
                    Path sample = home.resolve("sample-ext");
                    Files.createDirectories(sample);
                    Files.writeString(sample.resolve("manifest.json"), "{"
                            + "\"id\": \"sample.hello\","
                            + "\"name\": \"Sample hello\","
                            + "\"version\": \"1.0.0\","
                            + "\"apiVersion\": 1,"
                            + "\"main\": \"sample.Hello\","
                            + "\"permissions\": [\"chat.read\"],"
                            + "\"description\": \"the smallest working extension\","
                            + "\"author\": \"sample\"}");
                    Files.write(sample.resolve("extension.jar"), new byte[]{0x50, 0x4b, 0x03, 0x04});
                    com.ryxo.ai.ext.ExtensionDeveloper.install(sample, extRoot);
                    com.ryxo.ai.ui.App.extensions = new com.ryxo.ai.ext.ExtensionManager(extRoot);
                    com.ryxo.ai.ui.App.extensions.scan();
                    Page page = Pages.create("com.ryxo.ai.ui.ExtensionsPage");
                    node = shell(Pages.node(page));
                    scene = new Scene(node, 1180, 760);
                } else if ("settings".equals(pageClass)) {
                    // The panel reads App.settings, so the capture gives it a throwaway one.
                    com.ryxo.ai.ui.App.settings = com.ryxo.ai.core.Settings.load(home.resolve("settings.json"));
                    try {
                        com.ryxo.ai.ui.App.editions = com.ryxo.ai.editions.EditionRegistry.load("infinity");
                    } catch (RuntimeException ignored) {
                        // The about box needs an edition; without one the panel is not the thing being captured.
                    }
                    javafx.scene.layout.StackPane holder = new javafx.scene.layout.StackPane();
                    scene = new Scene(holder, 470, 900);
                    com.ryxo.ai.ui.SettingsPanel panel = new com.ryxo.ai.ui.SettingsPanel(scene, () -> { }, () -> { });
                    node = panel.build();
                    holder.getChildren().add(node);
                } else {
                    Page page = Pages.create(pageClass);
                    node = shell(Pages.node(page));
                    scene = new Scene(node, 1180, 760);
                }
                Theme.apply(scene, Skins.forMode(true), Theme.ACCENT_BLUE);
                com.ryxo.ai.core.Settings shot = com.ryxo.ai.core.Settings.load(home.resolve("shot.json"));
                if ("big".equals(variant)) shot.set("appearance.fontScale", 1.3);
                else if (!variant.isEmpty()) shot.set("appearance.density", variant);
                com.ryxo.ai.ui.Appearance.apply(scene, shot);
                node.applyCss();
                node.layout();
                WritableImage img = scene.snapshot(null);
                BufferedImage bi = new BufferedImage((int) img.getWidth(), (int) img.getHeight(),
                        BufferedImage.TYPE_INT_ARGB);
                PixelReader pr = img.getPixelReader();
                for (int y = 0; y < bi.getHeight(); y++) {
                    for (int x = 0; x < bi.getWidth(); x++) bi.setRGB(x, y, pr.getArgb(x, y));
                }
                ImageIO.write(bi, "png", new File(out));
                System.out.println("wrote " + out);
            } catch (Exception e) {
                e.printStackTrace();
            }
            done.countDown();
        });
        done.await();
        Platform.exit();
    }

    /**
     * Puts a page inside the window shell.
     *
     * <p>Pages that scroll keep their own background transparent and rely on the window behind them, so a page
     * captured on its own came out on the bare white scene instead of the theme's background.
     */
    private static javafx.scene.layout.Region shell(javafx.scene.layout.Region page) {
        javafx.scene.layout.StackPane holder = new javafx.scene.layout.StackPane();
        holder.getChildren().add(page);
        return holder;
    }
}
