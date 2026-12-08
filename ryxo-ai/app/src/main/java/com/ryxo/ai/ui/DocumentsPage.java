package com.ryxo.ai.ui;

import com.ryxo.ai.core.Util;
import com.ryxo.ai.docs.DocumentService;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.util.List;

/** Documents the user added: what is in them, what they cost on disk, and search inside one of them. */
public final class DocumentsPage {

    private final VBox list = new VBox(10);
    private final Label status = new Label();
    private final TextField query = new TextField();
    private final VBox results = new VBox(6);
    private String selected;

    public Region build() {
        list.setPadding(new Insets(16));
        status.getStyleClass().add("dim");
        status.setWrapText(true);
        query.setPromptText("Search inside the selected document");
        query.setPrefWidth(320);
        query.setOnAction(e -> search());
        ScrollPane scroll = new ScrollPane(list);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background:transparent;-fx-background-color:transparent;");
        refresh();
        return scroll;
    }

    public void refresh() {
        list.getChildren().clear();
        Label title = new Label("Documents");
        title.getStyleClass().add("brand");
        Label sub = new Label("Files you add are read on this machine and kept in the application data folder. Nothing "
                + "is uploaded anywhere.");
        sub.getStyleClass().add("dim");
        sub.setWrapText(true);
        Button add = new Button("Add a file");
        add.setOnAction(e -> choose());
        Button remove = new Button("Remove selected");
        remove.setOnAction(e -> {
            if (selected != null) {
                App.documents.remove(selected);
                selected = null;
                refresh();
            }
        });
        HBox tools = new HBox(8, add, remove, query, new Button("Search") {{ setOnAction(e -> search()); }});
        tools.setAlignment(Pos.CENTER_LEFT);
        list.getChildren().addAll(title, sub, tools, status, results);

        List<DocumentService.Document> docs = App.documents.all();
        if (docs.isEmpty()) {
            Label none = new Label("No documents yet.");
            none.getStyleClass().add("dim");
            list.getChildren().add(none);
        }
        for (DocumentService.Document d : docs) {
            VBox box = new VBox(4);
            box.getStyleClass().add("card");
            Label name = new Label(d.name + "  " + Util.humanBytes(d.bytes) + "  " + d.chars + " characters");
            name.getStyleClass().add("label");
            Label meta = new Label(d.added + "  sha256 " + Util.ellipsis(d.sha256, 16)
                    + "  " + d.chunks.size() + " passages");
            meta.getStyleClass().add("dim");
            Button select = new Button(d.id.equals(selected) ? "Selected" : "Select");
            select.setDisable(d.id.equals(selected));
            select.setOnAction(e -> {
                selected = d.id;
                refresh();
            });
            box.getChildren().addAll(name, meta, select);
            list.getChildren().add(box);
        }
        status.setText((docs.size() == 1 ? "1 document, " : docs.size() + " documents, ") + Util.humanBytes(App.documents.storageBytes())
                + " on disk. Readable types: " + String.join(", ", App.documents.supportedExtensions()) + ".");
    }

    private void choose() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Add a document");
        File f = chooser.showOpenDialog(null);
        if (f == null) return;
        try {
            DocumentService.Document d = App.documents.importFile(f.toPath());
            selected = d.id;
            refresh();
            status.setText("Added " + d.name + ": " + d.chars + " characters in " + d.chunks.size() + " passages.");
        } catch (Exception e) {
            status.setText("Could not read that file: " + e.getMessage());
        }
    }

    private void search() {
        results.getChildren().clear();
        if (selected == null) {
            results.getChildren().add(dim("Select a document first."));
            return;
        }
        String q = query.getText().trim();
        if (q.isEmpty()) return;
        List<String> hits = App.documents.search(selected, q, 5);
        if (hits.isEmpty()) {
            results.getChildren().add(dim("Nothing in that document matches \"" + q + "\"."));
            return;
        }
        for (String h : hits) {
            Label l = new Label(Util.ellipsis(h.replace('\n', ' '), 240));
            l.getStyleClass().add("dim");
            l.setWrapText(true);
            results.getChildren().add(l);
        }
        Platform.runLater(() -> status.setText((hits.size() == 1 ? "1 passage matched." : hits.size() + " passages matched.")));
    }

    private Label dim(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("dim");
        l.setWrapText(true);
        return l;
    }
}
