package com.ryxo.ai.ui;

import com.ryxo.ai.core.Util;
import com.ryxo.ai.kb.KnowledgeBase;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

/** Local knowledge: folders the user approved, what was indexed from them, and search with citations. */
public final class KnowledgePage {

    private final VBox list = new VBox(10);
    private final Label status = new Label();
    private final VBox results = new VBox(6);
    private final TextField query = new TextField();

    public Region build() {
        list.setPadding(new Insets(16));
        status.getStyleClass().add("dim");
        status.setWrapText(true);
        query.setPromptText("Ask the knowledge base");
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
        Label title = new Label("Knowledge base");
        title.getStyleClass().add("brand");
        Label sub = new Label("Folders you add are indexed on this machine. Answers quote the file and the passage they "
                + "came from, so nothing is claimed without a source.");
        sub.getStyleClass().add("dim");
        sub.setWrapText(true);
        Button add = new Button("Add a folder");
        add.setOnAction(e -> chooseFolder());
        Button reindex = new Button("Reindex");
        reindex.setOnAction(e -> {
            App.knowledge.reindex();
            refresh();
        });
        Button search = new Button("Search");
        search.setOnAction(e -> search());
        HBox actions = new HBox(8, add, reindex, query, search);
        actions.setAlignment(Pos.CENTER_LEFT);
        list.getChildren().addAll(title, sub, actions, status, results);

        List<KnowledgeBase.Source> sources = App.knowledge.sources();
        if (sources.isEmpty()) {
            list.getChildren().add(dim("No sources yet."));
        }
        for (KnowledgeBase.Source s : sources) {
            VBox box = new VBox(4);
            box.getStyleClass().add("card");
            Label name = new Label(s.path);
            name.getStyleClass().add("label");
            name.setWrapText(true);
            Label meta = new Label(s.files + " file(s), " + s.passages + " passage(s), added " + s.added
                    + (s.error.isEmpty() ? "" : "  -  " + s.error));
            meta.getStyleClass().add("dim");
            meta.setWrapText(true);
            Button remove = new Button("Remove");
            remove.setOnAction(e -> {
                App.knowledge.removeSource(s.path);
                refresh();
            });
            box.getChildren().addAll(name, meta, remove);
            list.getChildren().add(box);
        }
        status.setText(sources.size() == 1 ? "1 source indexed." : sources.size() + " sources indexed.");
    }

    private void chooseFolder() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Add a folder to the knowledge base");
        File f = chooser.showDialog(null);
        if (f == null) return;
        try {
            KnowledgeBase.Source s = App.knowledge.addSource(f.toPath());
            refresh();
            status.setText("Indexed " + s.path + ": " + s.files + " file(s), " + s.passages + " passage(s)."
                    + (s.error.isEmpty() ? "" : "  " + s.error));
        } catch (Exception e) {
            status.setText("Could not index that folder: " + e.getMessage());
        }
    }

    private void search() {
        results.getChildren().clear();
        String q = query.getText().trim();
        if (q.isEmpty()) return;
        List<KnowledgeBase.Hit> hits = App.knowledge.search(q, 5);
        if (hits.isEmpty()) {
            results.getChildren().add(dim("Nothing indexed matches \"" + q + "\"."));
            return;
        }
        for (KnowledgeBase.Hit h : hits) {
            Label l = new Label(h.citation() + "  " + Util.ellipsis(h.passage.text.replace('\n', ' '), 200));
            l.getStyleClass().add("dim");
            l.setWrapText(true);
            results.getChildren().add(l);
        }
        status.setText(hits.size() == 1 ? "1 passage matched." : hits.size() + " passages matched.");
    }

    private Label dim(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("dim");
        l.setWrapText(true);
        return l;
    }
}
