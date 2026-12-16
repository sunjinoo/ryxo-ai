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
        Platform.startup(() -> { });
        final CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                Page page = Pages.create(pageClass);
                javafx.scene.layout.Region node = Pages.node(page);
                Scene scene = new Scene(node, 1180, 760);
                Theme.apply(scene, Skins.forMode(true), Theme.ACCENT_BLUE);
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
}
