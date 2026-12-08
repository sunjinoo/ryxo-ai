package com.ryxo.ai.ui;

import com.ryxo.ai.core.I18n;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.models.ModelManager;
import com.ryxo.ai.models.ModelSpec;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * The model library. Every engine shows its size, its licence and its verified hash before anything is downloaded,
 * and nothing is ever bundled with the installer.
 */
public final class ModelsPage {

    private final VBox list = new VBox(10);
    private final Label footnote = new Label();

    public Region build() {
        list.setPadding(new Insets(16));
        footnote.getStyleClass().add("dim");
        footnote.setWrapText(true);
        ScrollPane scroll = new ScrollPane(list);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background:transparent;-fx-background-color:transparent;");
        refresh();
        return scroll;
    }

    public void refresh() {
        list.getChildren().clear();
        Label title = new Label(I18n.t("Models"));
        title.getStyleClass().add("brand");
        Label sub = new Label(I18n.t("Each engine is downloaded and verified separately. Sizes and hashes come from the publisher."));
        sub.getStyleClass().add("dim");
        sub.setWrapText(true);
        list.getChildren().addAll(title, sub);
        for (ModelSpec spec : App.models.all()) list.getChildren().add(card(spec));
        list.getChildren().add(imageCard());
        com.ryxo.ai.install.InstallPlan active = com.ryxo.ai.install.InstallPlan.forEdition(
                App.editions.activeId(), com.ryxo.ai.engine.RuntimeCatalog.platformId(), false);
        footnote.setText(I18n.t("models.footnote", "edition", active.edition(), "summary", active.summary(),
                "installed", Util.humanBytes(App.modelManager.installedBytes())));
        list.getChildren().add(footnote);
    }

    private Region card(ModelSpec spec) {
        ModelManager.Status st = App.modelManager.status(spec);
        VBox box = new VBox(6);
        box.getStyleClass().add("card");

        Label name = new Label(spec.name + "  " + spec.quantization);
        name.getStyleClass().add("label");
        Label meta = new Label(spec.levelLabel() + "  |  " + Util.humanBytes(spec.totalBytes) + "  |  "
                + (spec.files.size() == 1 ? I18n.t("models.fileOne") : I18n.t("models.files", "count", spec.files.size()))
                + (spec.recommendedFor.isEmpty() ? "" : "  |  " + I18n.t("models.recommended", "for", spec.recommendedFor)));
        meta.getStyleClass().add("dim");
        Label licence = new Label(I18n.t("models.licence", "licence", spec.license));
        licence.getStyleClass().add("dim");
        Label hash = new Label("sha256 " + (spec.files.isEmpty() ? "" : Util.ellipsis(spec.files.get(0).sha256, 24)));
        hash.getStyleClass().add("dim");

        Label state = new Label(st.state + (st.active ? "  " + I18n.t("models.active") : "")
                + (st.totalBytes > 0 ? "  " + st.percentLabel() : "")
                + (st.error == null || st.error.isEmpty() ? "" : "  " + st.error));
        state.getStyleClass().add("label");
        state.setWrapText(true);

        ProgressBar bar = new ProgressBar(st.progress);
        bar.setMaxWidth(Double.MAX_VALUE);
        bar.setVisible(st.state == ModelManager.State.DOWNLOADING || st.state == ModelManager.State.VERIFYING);

        Button install = new Button(st.state == ModelManager.State.INSTALLED ? I18n.t("models.reverify") : I18n.t("Install"));
        install.setOnAction(e -> {
            Thread t = new Thread(() -> {
                if (st.state == ModelManager.State.INSTALLED) {
                    App.modelManager.verifyNow(spec, (f, done, total, speed) ->
                            Platform.runLater(() -> state.setText(I18n.t("models.verifying", "file", f, "done", Util.humanBytes(done)))));
                } else {
                    App.modelManager.installNow(spec, (f, done, total, speed) ->
                            Platform.runLater(() -> {
                                bar.setProgress(total <= 0 ? 0 : (double) done / total);
                                state.setText(I18n.t("models.downloading", "file", f,
                                        "done", Util.humanBytes(done), "total", Util.humanBytes(total)));
                            }));
                }
                Platform.runLater(this::refresh);
            }, "model-install");
            t.setDaemon(true);
            t.start();
        });

        Button activate = new Button(I18n.t("Use this engine"));
        activate.setDisable(st.state != ModelManager.State.INSTALLED || st.active);
        activate.setOnAction(e -> {
            App.modelManager.activate(spec);
            App.engines.refresh();
            refresh();
        });

        Button remove = new Button(I18n.t("Delete"));
        remove.setDisable(st.state != ModelManager.State.INSTALLED);
        remove.setOnAction(e -> {
            App.modelManager.delete(spec);
            refresh();
        });

        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox actions = new HBox(8, install, activate, remove, gap);
        actions.setAlignment(Pos.CENTER_LEFT);

        box.getChildren().addAll(name, meta, licence, hash, state, bar, actions);
        return box;
    }

    /** The image component: optional, separately downloaded, and its licence is stated plainly. */
    private Region imageCard() {
        VBox box = new VBox(6);
        box.getStyleClass().add("card");
        Label name = new Label(I18n.t("Image generation  (optional)"));
        name.getStyleClass().add("label");
        Label what = new Label("A text engine cannot make pictures. This is a separate runtime and a licensed image "
                + "model, downloaded only if you ask for it.");
        what.getStyleClass().add("dim");
        what.setWrapText(true);
        Label licence = new Label("Licence: CreativeML Open RAIL-M. This is not MIT or Apache: commercial use is "
                + "allowed under its use restrictions, and the terms are shown before download.");
        licence.getStyleClass().add("dim");
        licence.setWrapText(true);
        Label size = new Label(I18n.t("This component is 1.76 GB. It is not part of the 6.1 GB core install."));
        size.getStyleClass().add("dim");
        size.setWrapText(true);
        Label state = new Label(App.images.message());
        state.getStyleClass().add("label");
        state.setWrapText(true);
        Button install = new Button(I18n.t("Install image generation"));
        install.setDisable(App.images.state() == com.ryxo.ai.image.ImageService.State.READY);
        install.setOnAction(e -> {
            Thread t = new Thread(() -> {
                App.images.install((f, done, total, speed) -> Platform.runLater(() ->
                        state.setText("Downloading " + f + "  " + Util.humanBytes(done) + " of " + Util.humanBytes(total))));
                Platform.runLater(() -> state.setText(App.images.message()));
            }, "image-install");
            t.setDaemon(true);
            t.start();
        });
        box.getChildren().addAll(name, what, licence, size, state, install);
        return box;
    }
}
