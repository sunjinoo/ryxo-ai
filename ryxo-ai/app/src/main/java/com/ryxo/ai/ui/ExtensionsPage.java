package com.ryxo.ai.ui;

import com.ryxo.ai.core.I18n;
import com.ryxo.ai.ext.ExtensionManager;
import javafx.geometry.Insets;
import javafx.geometry.NodeOrientation;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** Installed extensions with the permissions each one asks for, and whether it is running. */
public final class ExtensionsPage implements Page {

    private final VBox list = new VBox(10);
    private final Label status = new Label();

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
    }
}
