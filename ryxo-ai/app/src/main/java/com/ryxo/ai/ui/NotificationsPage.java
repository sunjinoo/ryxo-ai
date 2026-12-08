package com.ryxo.ai.ui;

import com.ryxo.ai.core.Notifications;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;

/** The notification and status centre: what happened, when, and nothing that did not happen. */
public final class NotificationsPage {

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
        Label title = new Label("Notifications");
        title.getStyleClass().add("brand");
        Label sub = new Label("A record of things that happened in this installation: components installed, installs "
                + "that failed, the engine failing to start. Nothing is written here that did not take place.");
        sub.getStyleClass().add("dim");
        sub.setWrapText(true);
        Button read = new Button("Mark all read");
        read.setOnAction(e -> {
            Notifications.markAllRead();
            refresh();
        });
        Button clear = new Button("Clear");
        clear.setOnAction(e -> {
            Notifications.clear();
            refresh();
        });
        list.getChildren().addAll(title, sub, new HBox(8, read, clear), status);

        List<Notifications.Entry> entries = Notifications.recent(50);
        if (entries.isEmpty()) {
            list.getChildren().add(dim("Nothing yet."));
        }
        for (Notifications.Entry e : entries) {
            VBox box = new VBox(3);
            box.getStyleClass().add("card");
            Label head = new Label((e.read ? "" : "* ") + e.title + "  (" + e.kind + ")");
            head.getStyleClass().add("label");
            head.setWrapText(true);
            Label when = new Label(when(e.ts) + (e.body.isEmpty() ? "" : "  " + e.body));
            when.getStyleClass().add("dim");
            when.setWrapText(true);
            box.getChildren().addAll(head, when);
            list.getChildren().add(box);
        }
        status.setText(entries.size() + (entries.size() == 1 ? " entry, " : " entries, ") + Notifications.unread()
                + " unread.");
    }

    /** Stored as UTC ISO; shown in the user's own time, to the second. */
    private static String when(String ts) {
        if (ts == null || ts.isEmpty()) return "";
        try {
            java.time.Instant instant = java.time.Instant.parse(ts);
            return java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                    .withZone(java.time.ZoneId.systemDefault()).format(instant);
        } catch (RuntimeException e) {
            String trimmed = ts.length() > 19 ? ts.substring(0, 19) : ts;
            return trimmed.replace('T', ' ');
        }
    }

    private Label dim(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("dim");
        l.setWrapText(true);
        return l;
    }
}
