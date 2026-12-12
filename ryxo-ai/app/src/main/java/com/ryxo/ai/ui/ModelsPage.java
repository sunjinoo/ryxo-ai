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
public final class ModelsPage implements Page {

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
        Label mine = new Label(levelNote());
        mine.getStyleClass().add("dim");
        mine.setWrapText(true);
        list.getChildren().addAll(title, sub, mine);
        // The runtime comes first: every model below it needs it, and a person who was told to install it should not
        // have to scroll past every engine card to find the control.
        list.getChildren().add(runtimeCard());
        list.getChildren().add(importCard());
        for (ModelSpec spec : App.models.all()) list.getChildren().add(card(spec));
        list.getChildren().add(imageCard());
        com.ryxo.ai.install.InstallPlan active = com.ryxo.ai.install.InstallPlan.forEdition(
                App.editions.activeId(), com.ryxo.ai.engine.RuntimeCatalog.platformId(), false);
        footnote.setText(I18n.t("models.footnote", "edition", active.edition(), "summary", active.summary(),
                "installed", Util.humanBytes(App.modelManager.installedBytes())));
        list.getChildren().add(footnote);
    }

    /**
     * A model is a plug, not a catalogue entry: any GGUF file on disk can be pointed at, read, and used.
     *
     * The card says what was read from the file itself - architecture, layers, context length - so the person can see
     * what they are about to load instead of trusting a file name. Loading starts straight away, because "I put the
     * model on it and it works" is the whole point; if it cannot fit in memory the engine says so in this card.
     */
    /** Which model level this edition installs, read from editions.json rather than assumed. */
    private String levelNote() {
        com.ryxo.ai.editions.EditionRegistry.Edition ed = App.editions.byId(App.editions.activeId());
        String level = ed == null ? "" : ed.modelLevel;
        if (level.isEmpty()) return "";
        ModelSpec spec = App.models.byLevel(level);
        return I18n.or("models.thisEdition", "This edition installs")
                + ": " + (spec == null ? level : spec.name + " (" + Util.humanBytes(spec.totalBytes) + ")");
    }

    private Region importCard() {
        VBox box = new VBox(6);
        box.getStyleClass().add("card");
        Label name = new Label(I18n.or("models.importTitle", "Use a model file you already have"));
        name.getStyleClass().add("label");
        Label what = new Label(I18n.or("models.importWhat",
                "Any .gguf file works: pick it, and RYXO AI reads what it is and loads it. Nothing is copied and "
                        + "nothing is uploaded."));
        what.getStyleClass().add("dim");
        what.setWrapText(true);
        Label read = new Label("");
        read.getStyleClass().add("dim");
        read.setWrapText(true);
        Button pick = new Button(I18n.or("models.importPick", "Choose a .gguf file"));
        pick.setAccessibleText(I18n.or("models.importPick", "Choose a .gguf file"));
        pick.setAccessibleRole(javafx.scene.AccessibleRole.BUTTON);
        pick.setOnAction(e -> {
            javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
            fc.setTitle(I18n.or("models.importPick", "Choose a .gguf file"));
            fc.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("GGUF model", "*.gguf"));
            java.io.File chosen = fc.showOpenDialog(pick.getScene() == null ? null : pick.getScene().getWindow());
            if (chosen == null) return;
            try {
                ModelSpec imported = App.modelManager.importFile(chosen.toPath());
                com.ryxo.ai.models.GgufReader.Meta meta = App.modelManager.metadata(imported);
                read.setText((meta == null ? imported.name : meta.name() + "  |  " + meta.architecture()
                        + "  |  " + meta.blockCount() + " layers  |  ctx " + meta.contextLength())
                        + "  |  " + Util.humanBytes(imported.totalBytes) + "  |  " + imported.quantization);
                App.modelManager.activate(imported);
                App.engines.refresh();
                // Both callbacks arrive on the engine's thread, and the page may only be touched on the FX thread.
                App.engines.prepareAsync(() -> Platform.runLater(this::refresh), message -> Platform.runLater(() -> {
                    read.setText(I18n.or("models.importFailed", "this model did not load") + ": " + message);
                    refresh();
                }));
                refresh();
            } catch (Exception ex) {
                read.setText(ex.getMessage());
            }
        });
        box.getChildren().addAll(name, what, read, pick);
        return box;
    }

    private Region card(ModelSpec spec) {
        ModelManager.Status st = App.modelManager.status(spec);
        VBox box = new VBox(6);
        box.getStyleClass().add("card");

        Label name = new Label(spec.name + "  " + spec.quantization);
        name.getStyleClass().add("label");
        Label meta = new Label(spec.levelLabel() + "  |  " + Util.humanBytes(spec.totalBytes) + "  "
                + I18n.t("size.download") + "  |  "
                + (spec.files.size() == 1 ? I18n.t("models.fileOne") : I18n.t("models.files", "count", spec.files.size()))
                + (spec.recommendedFor.isEmpty() ? "" : "  |  " + I18n.t("models.recommended", "for", spec.recommendedFor)));
        meta.getStyleClass().add("dim");
        Label licence = new Label(I18n.t("models.licence", "licence", spec.license));
        licence.getStyleClass().add("dim");
        Label hash = new Label("sha256 " + (spec.files.isEmpty() ? "" : Util.ellipsis(spec.files.get(0).sha256, 24)));
        hash.getStyleClass().add("dim");

        Label state = new Label(I18n.or("models.state." + st.state.name(), st.state.name()) + (st.active ? "  " + I18n.t("models.active") : "")
                + (st.totalBytes > 0 ? "  " + st.percentLabel() : "")
                + (st.error == null || st.error.isEmpty() ? "" : "  " + st.error));
        state.getStyleClass().add("label");
        state.setWrapText(true);

        ProgressBar bar = new ProgressBar(st.progress);
        bar.setMaxWidth(Double.MAX_VALUE);
        bar.setVisible(st.state == ModelManager.State.DOWNLOADING || st.state == ModelManager.State.VERIFYING);

        Button install = new Button(st.state == ModelManager.State.INSTALLED ? I18n.t("models.reverify") : I18n.t("Install"));
        // Several cards carry a button called "Install". Read aloud, identical names say nothing about which model each
        // one belongs to, so each carries the model name as its accessible text.
        install.setAccessibleText((st.state == ModelManager.State.INSTALLED ? I18n.t("models.reverify") : I18n.t("Install"))
                + " " + spec.name + " " + spec.quantization);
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
        activate.setAccessibleText(I18n.t("Use this engine") + " " + spec.name + " " + spec.quantization);
        activate.setDisable(st.state != ModelManager.State.INSTALLED || st.active);
        activate.setOnAction(e -> {
            App.modelManager.activate(spec);
            // If the press did not take, the card says so in words instead of looking like it worked.
            if (App.modelManager.activeSpec() == null || !spec.id.equals(App.modelManager.activeSpec().id)) {
                String why = App.modelManager.status(spec).error;
                state.setText(why == null || why.isEmpty() ? I18n.t("models.activateFailed") : why);
            }
            App.engines.refresh();
            refresh();
            // Choosing a model is the moment to start it: this press used to leave the window saying "is starting"
            // with nothing starting, because no screen on this page asks the engine for anything.
            App.engines.activateAndStart(spec,
                    () -> Platform.runLater(this::refresh),
                    message -> Platform.runLater(() -> {
                        state.setText(message == null || message.isEmpty() ? I18n.t("models.activateFailed") : message);
                        refresh();
                    }));
        });

        Button remove = new Button(I18n.t("Delete"));
        remove.setAccessibleText(I18n.t("Delete") + " " + spec.name + " " + spec.quantization);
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
    /**
     * The llama.cpp runtime itself, with the one control that installs it.
     *
     * The Coding page used to tell the person to install this "from Settings, AI models, runtime", and no screen in the
     * window offered it: a sentence pointing at a step that did not exist. This card is that step. It names the
     * version, the size and the licence before anything is downloaded, and it works on a fresh install where nothing
     * has been fetched yet.
     */
    private Region runtimeCard() {
        VBox box = new VBox(6);
        box.getStyleClass().add("card");
        com.ryxo.ai.engine.RuntimeComponent rt = App.runtimeManager.catalog()
                .forPlatform("llm", com.ryxo.ai.engine.RuntimeCatalog.platformId(), false);
        Label name = new Label(I18n.t("models.runtimeTitle"));
        name.getStyleClass().add("label");
        Label what = new Label(I18n.t("models.runtimeWhat"));
        what.getStyleClass().add("dim");
        what.setWrapText(true);
        if (rt == null) {
            Label none = new Label(I18n.t("models.runtimeNoBuild"));
            none.getStyleClass().add("dim");
            none.setWrapText(true);
            box.getChildren().addAll(name, what, none);
            return box;
        }
        boolean installed = App.runtimeManager.installed(rt);
        Label facts = new Label(I18n.t("models.runtimeFacts", "version", rt.version,
                "size", Util.humanBytes(rt.bytes), "licence", rt.license));
        facts.getStyleClass().add("dim");
        facts.setWrapText(true);
        Label state = new Label(installed ? I18n.t("models.runtimeInstalled") : I18n.t("models.runtimeMissingHere"));
        state.getStyleClass().add("label");
        state.setWrapText(true);
        Button install = new Button(installed ? I18n.t("models.runtimeVerify") : I18n.t("models.runtimeInstall"));
        install.setAccessibleText((installed ? I18n.t("models.runtimeVerify") : I18n.t("models.runtimeInstall"))
                + " llama.cpp " + rt.version);
        install.setAccessibleRole(javafx.scene.AccessibleRole.BUTTON);
        install.setOnAction(e -> {
            install.setDisable(true);
            Thread t = new Thread(() -> {
                boolean ok = App.runtimeManager.installNow(rt, (f, done, total, speed) -> Platform.runLater(() ->
                        state.setText(I18n.t("models.downloading", "file", f, "done", Util.humanBytes(done),
                                "total", Util.humanBytes(total)))));
                Platform.runLater(() -> {
                    state.setText(ok ? I18n.t("models.runtimeInstalled") : I18n.t("models.runtimeInstallFailed"));
                    refresh();
                });
            }, "runtime-install");
            t.setDaemon(true);
            t.start();
        });
        box.getChildren().addAll(name, what, facts, state, install);
        return box;
    }

    private Region imageCard() {
        VBox box = new VBox(6);
        box.getStyleClass().add("card");
        Label name = new Label(I18n.t("Image generation  (optional)"));
        name.getStyleClass().add("label");
        Label what = new Label(I18n.t("models.imageWhat"));
        what.getStyleClass().add("dim");
        what.setWrapText(true);
        Region licence = Paragraph.of(I18n.t("models.imageLicence"), "dim");
        Label size = new Label(I18n.t("models.imageSize"));
        size.getStyleClass().add("dim");
        size.setWrapText(true);
        Label state = new Label(App.images.message());
        state.getStyleClass().add("label");
        state.setWrapText(true);
        Button install = new Button(I18n.t("Install image generation"));
        install.setAccessibleText(I18n.t("Install image generation"));
        install.setAccessibleRole(javafx.scene.AccessibleRole.BUTTON);
        install.setDisable(App.images.state() == com.ryxo.ai.image.ImageService.State.READY);
        install.setOnAction(e -> {
            Thread t = new Thread(() -> {
                App.images.install((f, done, total, speed) -> Platform.runLater(() ->
                        state.setText(I18n.t("models.downloading", "file", f, "done", Util.humanBytes(done),
                                "total", Util.humanBytes(total)))));
                Platform.runLater(() -> state.setText(App.images.message()));
            }, "image-install");
            t.setDaemon(true);
            t.start();
        });
        box.getChildren().addAll(name, what, licence, size, state, install);
        return box;
    }
}
