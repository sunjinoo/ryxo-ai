package com.ryxo.ai.test;

import com.ryxo.ai.core.AppPaths;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Settings;
import com.ryxo.ai.docs.DocumentService;
import com.ryxo.ai.engine.EngineManager;
import com.ryxo.ai.engine.LlamaCppEngine;
import com.ryxo.ai.engine.RuntimeCatalog;
import com.ryxo.ai.engine.RuntimeManager;
import com.ryxo.ai.models.ModelCatalog;
import com.ryxo.ai.models.ModelManager;
import com.ryxo.ai.ui.App;
import com.ryxo.ai.ui.DocumentsPage;
import com.ryxo.ai.ui.Skins;
import com.ryxo.ai.ui.Theme;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.TextField;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;

/**
 * Opens the real Documents page on a display, asks one question through the page's own ask(), and writes what the
 * window shows to a PNG. The point is the passage under the answer: it has to be looked at, not assumed.
 */
public final class UiCapture extends Application {

    private static DocumentsPage page;
    private static String docId;
    private static String question;
    private static Path out;
    private static String skinId = "midnight";

    /** Called from UiCaptureMain: a class that extends Application cannot be the launch class from the classpath. */
    public static void run(String[] args) throws Exception {
        Path home = Path.of(args[0]);
        docId = null;
        // The question comes from a UTF-8 file, not argv: a shell hands Java bytes in the platform charset.
        question = new String(java.nio.file.Files.readAllBytes(Path.of(args[1])),
                java.nio.charset.StandardCharsets.UTF_8).trim();
        out = Path.of(args[2]);
        if (args.length > 4) skinId = args[4];
        AppPaths.init(home);
        Log.init(AppPaths.logs());
        App.settings = Settings.load(AppPaths.settingsFile());
        com.ryxo.ai.core.I18n.load("ar");   // the product ships in Egyptian Arabic; the capture should show it
        App.settings.set("models.contextTokens", 2048);
        App.settings.set("models.maxTokens", 160);
        App.modelManager = new ModelManager(ModelCatalog.load(), AppPaths.models());
        App.runtimeManager = new RuntimeManager(RuntimeCatalog.load(), AppPaths.runtimes());
        LlamaCppEngine.resolver = App.runtimeManager;
        LlamaCppEngine.models = App.modelManager;
        App.modelManager.activate(App.modelManager.catalog().byLevel("compact"));
        App.engines = new EngineManager(App.modelManager, App.runtimeManager, App.settings);
        App.engines.refresh();
        App.engines.prepare();
        System.out.println("engine: " + App.engines.state() + " " + App.engines.message());
        App.documents = new DocumentService(AppPaths.root().resolve("documents"));
        DocumentService.Document d = App.documents.importFile(Path.of(args.length > 3 ? args[3] : "/tmp/ai-eval/document-ar.txt"));
        docId = d.id;
        launch(new String[0]);
    }

    @Override public void start(Stage stage) throws Exception {
        page = new DocumentsPage();
        Region root = page.build();
        Scene scene = new Scene(new StackPane(root), 1180, 860);
        Theme.apply(scene, Skins.byId(skinId), "");
        stage.setScene(scene);
        stage.setTitle("RYXO AI - documents");
        stage.show();

        Field sel = DocumentsPage.class.getDeclaredField("selected");
        sel.setAccessible(true);
        sel.set(page, docId);
        page.refresh();

        Field q = DocumentsPage.class.getDeclaredField("question");
        q.setAccessible(true);
        ((TextField) q.get(page)).setText(question);
        Method ask = DocumentsPage.class.getDeclaredMethod("ask");
        ask.setAccessible(true);
        ask.invoke(page);

        Field answerField = DocumentsPage.class.getDeclaredField("answer");
        answerField.setAccessible(true);
        final javafx.scene.layout.VBox answer = (javafx.scene.layout.VBox) answerField.get(page);

        new Thread(() -> {
            try {
                for (int i = 0; i < 200; i++) {
                    Thread.sleep(200);
                    final int[] n = {0};
                    Platform.runLater(() -> n[0] = answer.getChildren().size());
                    Thread.sleep(50);
                    if (n[0] >= 3) break;      // answer, source line, at least one passage
                }
                Thread.sleep(1200);
                Platform.runLater(() -> {
                    try {
                        WritableImage img = scene.snapshot(null);
                        int w = (int) img.getWidth(), h = (int) img.getHeight();
                        BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                        PixelReader pr = img.getPixelReader();
                        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) bi.setRGB(x, y, pr.getArgb(x, y));
                        ImageIO.write(bi, "png", new File(out.toString()));
                        System.out.println("RESULT: wrote " + out + " (" + w + "x" + h + "), answer children "
                                + answer.getChildren().size());
                    } catch (Exception e) {
                        System.out.println("RESULT: capture failed: " + e);
                    }
                    try { App.engines.unload(); } catch (Exception ignored) { }   // no orphan llama-server per capture
                    Platform.exit();
                });
            } catch (Exception e) {
                System.out.println("RESULT: wait failed: " + e);
                Platform.exit();
            }
        }, "capture").start();
    }
}
