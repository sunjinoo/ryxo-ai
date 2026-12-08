package com.ryxo.ai.ui;

import com.ryxo.ai.core.I18n;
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
public final class PermissionsPage implements Page {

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
        Label title = new Label(I18n.t("permissions.title"));
        title.getStyleClass().add("brand");
        Region sub = Paragraph.of(I18n.t("permissions.sub"), "dim");
        list.getChildren().addAll(title, sub, status);

        List<ToolRegistry.Tool> tools = App.tools.available(App.editions);
        for (ToolRegistry.Tool t : tools) {
            VBox box = new VBox(4);
            box.getStyleClass().add("card");
            Label name = new Label(t.name + "  (" + t.id + ")");
            name.getStyleClass().add("label");
            Label desc = new Label(t.description + (t.requiresModel ? "  " + I18n.t("permissions.needsEngine") : ""));
            desc.getStyleClass().add("dim");
            desc.setWrapText(true);
            ChoiceBox<String> choice = new ChoiceBox<String>();
            for (String s : new String[]{PermissionStore.ASK, PermissionStore.ALLOWED, PermissionStore.DENIED}) choice.getItems().add(stateLabel(s));
            choice.setValue(stateLabel(App.permissions.state(t.id)));
            choice.setPrefWidth(140);
            choice.setOnAction(e -> {
                String stored = storedState(choice.getValue());
                App.permissions.set(t.id, stored);
                status.setText(I18n.t("permissions.now", "id", t.id, "state", stateLabel(stored)));
            });
            HBox row = new HBox(8, new Label(I18n.t("permissions.permission")), choice);
            row.setAlignment(Pos.CENTER_LEFT);
            box.getChildren().addAll(name, desc, row);
            list.getChildren().add(box);
        }

        Label auditTitle = new Label(I18n.t("permissions.done"));
        auditTitle.getStyleClass().add("label");
        Button refreshAudit = new Button(I18n.t("permissions.refresh"));
        refreshAudit.setOnAction(e -> refresh());
        list.getChildren().addAll(auditTitle, refreshAudit);
        List<AuditLog.Entry> entries = App.audit.recent(25);
        if (entries.isEmpty()) {
            list.getChildren().add(dim(I18n.t("permissions.empty")));
        }
        for (AuditLog.Entry e : entries) {
            Label l = new Label(e.line());
            l.getStyleClass().add("dim");
            l.setWrapText(true);
            list.getChildren().add(l);
        }
        status.setText(I18n.t("permissions.status",
                "tools", tools.isEmpty() ? I18n.t("permissions.toolsZero") : tools.size() == 1 ? I18n.t("permissions.toolOne") : I18n.t("permissions.tools", "count", tools.size()),
                "actions", entries.size() == 1 ? I18n.t("permissions.actionOne")
                        : I18n.t("permissions.actions", "count", entries.size())));
    }

    /** The stored value stays canonical; the screen shows it in the interface language. */
    private static String stateLabel(String stored) {
        if (PermissionStore.ASK.equals(stored)) return I18n.t("permissions.ask");
        if (PermissionStore.ALLOWED.equals(stored)) return I18n.t("permissions.allow");
        if (PermissionStore.DENIED.equals(stored)) return I18n.t("permissions.deny");
        return stored;
    }

    private static String storedState(String shown) {
        if (I18n.t("permissions.allow").equals(shown)) return PermissionStore.ALLOWED;
        if (I18n.t("permissions.deny").equals(shown)) return PermissionStore.DENIED;
        return PermissionStore.ASK;
    }

    private Label dim(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("dim");
        l.setWrapText(true);
        return l;
    }
}
