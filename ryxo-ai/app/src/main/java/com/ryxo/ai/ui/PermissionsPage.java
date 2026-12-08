package com.ryxo.ai.ui;

import com.ryxo.ai.assistant.AuditLog;
import com.ryxo.ai.assistant.PermissionStore;
import com.ryxo.ai.tools.ToolRegistry;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;

/** What Lisa may do on this machine, tool by tool, and the record of what she has actually done. */
public final class PermissionsPage {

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
        Label title = new Label("Permissions and activity");
        title.getStyleClass().add("brand");
        Label sub = new Label("Every tool Lisa can use is listed with what it does. Ask means she has to get your "
                + "agreement each time, Allow means she may use it without asking, Deny means she may not use it at all.");
        sub.getStyleClass().add("dim");
        sub.setWrapText(true);
        list.getChildren().addAll(title, sub, status);

        List<ToolRegistry.Tool> tools = App.tools.available(App.editions);
        for (ToolRegistry.Tool t : tools) {
            VBox box = new VBox(4);
            box.getStyleClass().add("card");
            Label name = new Label(t.name + "  (" + t.id + ")");
            name.getStyleClass().add("label");
            Label desc = new Label(t.description + (t.requiresModel ? "  Needs the engine." : ""));
            desc.getStyleClass().add("dim");
            desc.setWrapText(true);
            ChoiceBox<String> choice = new ChoiceBox<String>();
            choice.getItems().addAll(PermissionStore.ASK, PermissionStore.ALLOWED, PermissionStore.DENIED);
            choice.setValue(App.permissions.state(t.id));
            choice.setPrefWidth(140);
            choice.setOnAction(e -> {
                App.permissions.set(t.id, choice.getValue());
                status.setText(t.id + " is now " + choice.getValue() + ".");
            });
            HBox row = new HBox(8, new Label("Permission"), choice);
            row.setAlignment(Pos.CENTER_LEFT);
            box.getChildren().addAll(name, desc, row);
            list.getChildren().add(box);
        }

        Label auditTitle = new Label("What she has done");
        auditTitle.getStyleClass().add("label");
        Button refreshAudit = new Button("Refresh");
        refreshAudit.setOnAction(e -> refresh());
        list.getChildren().addAll(auditTitle, refreshAudit);
        List<AuditLog.Entry> entries = App.audit.recent(25);
        if (entries.isEmpty()) {
            list.getChildren().add(dim("Nothing recorded yet."));
        }
        for (AuditLog.Entry e : entries) {
            Label l = new Label(e.line());
            l.getStyleClass().add("dim");
            l.setWrapText(true);
            list.getChildren().add(l);
        }
        status.setText(tools.size() + (tools.size() == 1 ? " tool" : " tools") + " can act on this machine. "
                + (entries.size() == 1 ? "1 recorded action." : entries.size() + " recorded actions."));
    }

    private Label dim(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("dim");
        l.setWrapText(true);
        return l;
    }
}
