package com.ryxo.ai.ui;

import com.ryxo.ai.core.I18n;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.image.ImageService;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.nio.file.Files;
import java.nio.file.Path;

/** Image generation: the component's size and licence before it downloads, then a prompt and a real local run. */
public final class ImagesPage implements Page {

    private final VBox list = new VBox(10);
    private final Label status = new Label();
    private final ProgressBar bar = new ProgressBar(0);
    private final TextField prompt = new TextField();
    private final TextField size = new TextField("512x512");
    private final TextField steps = new TextField("20");
    {
        // A field with no name is read out as "text field" and nothing else. Each carries the words of the label
        // beside it, so the name and the visible text agree.
        prompt.setAccessibleText(I18n.t("img.prompt"));
        size.setAccessibleText(I18n.t("img.size"));
        steps.setAccessibleText(I18n.t("img.steps"));
    }
    private final VBox output = new VBox(6);
    private boolean busy;
    /** The picture on the page: the one just made, or the last one in the folder after a reload. */
    private Path shown;

    public Region build() {
        list.setPadding(new Insets(16));
        status.getStyleClass().add("dim");
        status.setWrapText(true);
        prompt.setPromptText(I18n.t("img.prompt"));
        prompt.setPrefWidth(420);
        size.setPrefWidth(90);
        steps.setPrefWidth(60);
        bar.setMaxWidth(Double.MAX_VALUE);
        bar.setVisible(false);
        ScrollPane scroll = new ScrollPane(list);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background:transparent;-fx-background-color:transparent;");
        refresh();
        return scroll;
    }

    public void refresh() {
        list.getChildren().clear();
        Label title = new Label(I18n.t("img.title"));
        title.getStyleClass().add("brand");
        Region sub = Paragraph.of(I18n.t("img.sub"), "dim");
        list.getChildren().addAll(title, sub, status);

        ImageService images = App.images;
        if (images.runtime() == null) {
            list.getChildren().add(dim(I18n.t("img.noRuntime")));
            return;
        }
        boolean installed = images.state() == ImageService.State.READY;
        // State and message are two sentences, so they get two lines; joined, the message read as the tail of the state.
        Label stateLabel = new Label(stateWord(images.state()));
        stateLabel.getStyleClass().add("dim");
        stateLabel.setWrapText(true);
        list.getChildren().add(stateLabel);
        Label msgLabel = new Label(images.message());
        msgLabel.getStyleClass().add("dim");
        msgLabel.setWrapText(true);
        list.getChildren().add(msgLabel);

        if (!installed) {
            Button install = new Button(I18n.t("img.install"));
            // The visible label already says what it does and what it costs; the accessible name repeats it so a
            // screen reader and an automation tree both find a named button where the page tells you to press one.
            install.setAccessibleText(I18n.t("img.install"));
            install.setAccessibleRole(javafx.scene.AccessibleRole.BUTTON);
            install.setDisable(busy);
            install.setOnAction(e -> installNow());
            list.getChildren().addAll(install, bar);
            return;
        }
        Button make = new Button(I18n.t("img.make"));
        make.setAccessibleText(I18n.t("img.make"));
        make.setAccessibleRole(javafx.scene.AccessibleRole.BUTTON);
        make.setDisable(busy);
        make.setOnAction(e -> generate());
        // The prompt is the field people write in, so it is the one that grows; the two number fields stay narrow and
        // the row hugs, so the whole action sits together on the side the page starts from.
        prompt.setPrefWidth(360);
        size.setPrefWidth(90);
        size.setMaxWidth(90);
        steps.setPrefWidth(90);
        steps.setMaxWidth(90);
        HBox row = new HBox(8, prompt, new Label(I18n.t("img.size")), size, new Label(I18n.t("img.steps")), steps, make);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMaxWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        list.getChildren().addAll(row, bar, output);
        // A finished render used to leave only a file name and a path on the page, so the one thing the person asked
        // for - the picture - was somewhere else on disk. The page shows it now, and reopening the page shows the last
        // picture again rather than a blank space.
        if (!busy && shown == null) shown = App.images.lastImage();
        if (shown != null && Files.isRegularFile(shown)) show(shown);
    }

    /**
     * The picture at its own size, with the name, the size on disk and the path kept beside it. Nothing is scaled
     * down: a 512x512 render is shown at 512x512, and the page scrolls if the window is smaller than that.
     */
    private void show(Path png) {
        output.getChildren().clear();
        Image image = new Image(png.toUri().toString(), false);
        ImageView view = new ImageView(image);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        view.setFitWidth(image.getWidth());
        view.setFitHeight(image.getHeight());
        view.setAccessibleText(I18n.t("img.shown", "name", png.getFileName().toString()));
        Label caption = new Label(I18n.t("img.made", "name", png.getFileName().toString(),
                "size", Util.humanBytes(png.toFile().length())));
        Label file = new Label(png.toString());
        file.getStyleClass().add("dim");
        file.setWrapText(true);
        // Name, size and path sit above the picture, so a full-size render never pushes the one line that says which
        // file this is off the bottom of the page.
        output.getChildren().addAll(caption, file, view);
    }

    private void installNow() {
        busy = true;
        bar.setVisible(true);
        status.setText(I18n.t("img.downloading"));
        Thread t = new Thread(() -> {
            boolean ok = App.images.install((file, done, total, speed) -> Platform.runLater(() -> {
                bar.setProgress(total <= 0 ? 0 : (double) done / total);
                status.setText(I18n.t("img.progress", "file", file, "done", Util.humanBytes(done), "total", Util.humanBytes(total)));
            }));
            Platform.runLater(() -> {
                busy = false;
                status.setText(I18n.t(ok ? "img.installedOk" : "img.installFailed"));
                refresh();
            });
        }, "ryxo-image-install");
        t.setDaemon(true);
        t.start();
    }

    private void generate() {
        String p = prompt.getText().trim();
        if (p.isEmpty()) {
            status.setText(I18n.t("img.needPrompt"));
            return;
        }
        int w = 512;
        int h = 512;
        try {
            String[] wh = size.getText().toLowerCase().split("x");
            w = Integer.parseInt(wh[0].trim());
            h = Integer.parseInt(wh[1].trim());
        } catch (RuntimeException ignored) {
            status.setText(I18n.t("img.badSize"));
            return;
        }
        int stepCount;
        try {
            stepCount = Integer.parseInt(steps.getText().trim());
        } catch (RuntimeException e) {
            stepCount = 20;
        }
        final int fw = w;
        final int fh = h;
        final int fs = stepCount;
        busy = true;
        bar.setVisible(true);
        bar.setProgress(-1);
        status.setText(I18n.t("img.working"));
        Thread t = new Thread(() -> {
            try {
                Path out = App.images.generate(p, fs, fw, fh, System.nanoTime() & 0xFFFFFF);
                Platform.runLater(() -> {
                    busy = false;
                    bar.setVisible(false);
                    shown = out;
                    show(out);
                    status.setText(I18n.t("img.made", "name", out.getFileName(), "size", Util.humanBytes(out.toFile().length())));
                });
            } catch (Exception e) {
                Platform.runLater(() -> {
                    busy = false;
                    bar.setVisible(false);
                    status.setText(I18n.t("img.couldNot", "error", e.getMessage()));
                });
            }
        }, "ryxo-image-generate");
        t.setDaemon(true);
        t.start();
    }

    private static String stateWord(ImageService.State state) {
        switch (state) {
            case READY: return I18n.t("img.stateReady");
            case NO_RUNTIME: return I18n.t("img.stateNoRuntime");
            case NO_MODEL: return I18n.t("img.stateNoModel");
            default: return I18n.t("img.stateError");
        }
    }

    private Label dim(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("dim");
        l.setWrapText(true);
        return l;
    }
}
