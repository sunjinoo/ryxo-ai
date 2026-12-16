package com.ryxo.ai.ui;

import com.ryxo.ai.core.I18n;
import com.ryxo.ai.ext.ExtensionManager;
import javafx.geometry.Insets;
import javafx.geometry.NodeOrientation;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** Installed extensions with the permissions each one asks for, and whether it is running. */
public final class ExtensionsPage implements Page {

    private final VBox list = new VBox(10);
    private final Label status = new Label();
    private final TextField devPath = new TextField();
    private final Label devStatus = new Label();
    private final Label guideText = new Label(com.ryxo.ai.ext.ExtensionDeveloper.guide());
    private final VBox dev = new VBox(8);

    public Region build() {
        list.setPadding(new Insets(16));
        status.getStyleClass().add("dim");
        status.setWrapText(true);
        ScrollPane scroll = new ScrollPane(list);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background:transparent;-fx-background-color:transparent;");
        refresh();
        return scroll;
    }

    public void refresh() {
        list.getChildren().clear();
        Label title = new Label(I18n.t("extensions.title"));
        title.getStyleClass().add("brand");
        Region sub = Paragraph.of(I18n.t("extensions.sub"), "dim");
        Button rescan = new Button(I18n.t("extensions.rescan"));
        rescan.setOnAction(e -> {
            App.extensions.scan();
            refresh();
        });
        list.getChildren().addAll(title, sub, rescan, status);

        for (ExtensionManager.Info info : App.extensions.all()) {
            VBox box = new VBox(4);
            box.getStyleClass().add("card");
            Label name = new Label(info.name + "  " + info.version + (info.enabled ? "  " + I18n.t("extensions.running") : ""));
            name.getStyleClass().add("label");
            Label perms = new Label(I18n.t("extensions.permissions", "list", info.permissions.isEmpty() ? I18n.t("extensions.none") : String.join(", ", info.permissions)));
            perms.getStyleClass().add("dim");
            perms.setWrapText(true);
            Label desc = new Label(info.description + (info.error.isEmpty() ? "" : "  -  " + info.error));
            desc.getStyleClass().add("dim");
            desc.setWrapText(true);
            Button toggle = new Button(I18n.t(info.enabled ? "extensions.disable" : "extensions.enable"));
            toggle.setOnAction(e -> {
                if (info.enabled) App.extensions.disable(info.id);
                else App.extensions.enable(info.id);
                refresh();
            });
            Button remove = new Button(I18n.t("extensions.remove"));
            remove.setOnAction(e -> {
                App.extensions.remove(info.id);
                refresh();
            });
            box.getChildren().addAll(name, perms, desc, new HBox(8, toggle, remove));
            list.getChildren().add(box);
        }
        int n = App.extensions.all().size();
        status.setText(n == 0 ? I18n.t("extensions.zero") : n == 1 ? I18n.t("extensions.one") : I18n.t("extensions.many", "count", n));
        // The folder is a path, so it is read left to right and keeps its own direction on a line of its own.
        // On the same line as the count, the path's leading slash landed at the far end and the pair read as a fraction.
        Label where = new Label(String.valueOf(App.extensions.dir()));
        where.getStyleClass().add("dim");
        where.setWrapText(true);
        where.setNodeOrientation(NodeOrientation.LEFT_TO_RIGHT);
        list.getChildren().add(where);
        list.getChildren().add(developer());
    }

    /**
     * The developer side: install a folder, switch everything off, write and read the manifest guide.
     *
     * <p>Every control calls the same code the tests call, so the page cannot claim something the commands do not
     * do. The path field and the answer are fields, so a refresh after an install keeps what was typed and what the
     * last action said.
     */
    private VBox developer() {
        dev.getChildren().clear();
        dev.getStyleClass().add("card");
        Label title = new Label(I18n.t("extensions.dev.title"));
        title.getStyleClass().add("label");
        Region sub = Paragraph.of(I18n.t("extensions.dev.sub"), "dim");
        devPath.setPromptText(I18n.t("extensions.dev.path"));
        Button install = new Button(I18n.t("extensions.dev.install"));
        install.setOnAction(e -> {
            String typed = devPath.getText() == null ? "" : devPath.getText().trim();
            if (typed.isEmpty()) return;
            try {
                com.ryxo.ai.ext.ExtensionDeveloper.Install result =
                        com.ryxo.ai.ext.ExtensionDeveloper.install(
                                java.nio.file.Paths.get(typed), App.extensions.dir());
                if (result.ok) {
                    App.extensions.scan();
                    devStatus.setText(I18n.t("extensions.dev.installed", "id", result.id));
                    refresh();
                } else {
                    devStatus.setText(I18n.t("extensions.dev.refused", "problems", result.summary()));
                }
            } catch (Exception ex) {
                devStatus.setText(I18n.t("extensions.dev.failed", "error", String.valueOf(ex.getMessage())));
            }
        });
        Button safe = new Button(I18n.t("extensions.dev.safeMode"));
        safe.setOnAction(e -> {
            try {
                int off = com.ryxo.ai.ext.ExtensionDeveloper.safeMode(App.extensions.dir());
                App.extensions.scan();
                devStatus.setText(I18n.t("extensions.dev.safeModeDone", "count", off));
                refresh();
            } catch (Exception ex) {
                devStatus.setText(I18n.t("extensions.dev.failed", "error", String.valueOf(ex.getMessage())));
            }
        });
        Button write = new Button(I18n.t("extensions.dev.writeGuide"));
        write.setOnAction(e -> {
            try {
                java.nio.file.Path written =
                        com.ryxo.ai.ext.ExtensionDeveloper.writeGuide(App.extensions.dir());
                devStatus.setText(I18n.t("extensions.dev.guideWritten", "path", String.valueOf(written)));
            } catch (Exception ex) {
                devStatus.setText(I18n.t("extensions.dev.failed", "error", String.valueOf(ex.getMessage())));
            }
        });
        Button show = new Button(I18n.t("extensions.dev.showGuide"));
        guideText.setWrapText(true);
        guideText.getStyleClass().add("dim");
        guideText.setVisible(false);
        guideText.setManaged(false);
        // The guide is a manifest, written left to right, so it keeps its own direction inside an Arabic window.
        guideText.setNodeOrientation(NodeOrientation.LEFT_TO_RIGHT);
        show.setOnAction(e -> {
            boolean open = !guideText.isVisible();
            guideText.setVisible(open);
            guideText.setManaged(open);
        });
        devStatus.getStyleClass().add("dim");
        devStatus.setWrapText(true);
        HBox pathRow = new HBox(8, devPath, install);
        HBox.setHgrow(devPath, javafx.scene.layout.Priority.ALWAYS);
        dev.getChildren().addAll(title, sub, pathRow, new HBox(8, safe, write, show), devStatus, guideText);
        return dev;
    }
}
