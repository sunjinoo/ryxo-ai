package com.ryxo.ai.ui;

import com.ryxo.ai.core.I18n;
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
        query.setPromptText(I18n.t("kb.prompt"));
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
        Label title = new Label(I18n.t("kb.title"));
        title.getStyleClass().add("brand");
        Region sub = Paragraph.of(I18n.t("kb.sub"), "dim");
        Button add = new Button(I18n.t("kb.add"));
        add.setOnAction(e -> chooseFolder());
        Button reindex = new Button(I18n.t("kb.reindex"));
        reindex.setOnAction(e -> {
            App.knowledge.reindex();
            refresh();
        });
        Button search = new Button(I18n.t("kb.search"));
        search.setOnAction(e -> search());
        query.setPrefWidth(320);
        HBox actions = new HBox(8, add, reindex, query, search);
        actions.setAlignment(Pos.CENTER_LEFT);
        actions.setMaxWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        list.getChildren().addAll(title, sub, actions, status, results);

        List<KnowledgeBase.Source> sources = App.knowledge.sources();
        if (sources.isEmpty()) {
            list.getChildren().add(dim(I18n.t("kb.none")));
        }
        for (KnowledgeBase.Source s : sources) {
            VBox box = new VBox(4);
            box.getStyleClass().add("card");
            Label name = new Label(s.path);
            name.getStyleClass().add("label");
            name.setWrapText(true);
            Label meta = new Label(I18n.t("kb.meta",
                    "files", s.files == 1 ? I18n.t("kb.filesOne") : I18n.t("kb.files", "count", s.files),
                    "passages", s.passages == 1 ? I18n.t("kb.passagesOne") : I18n.t("kb.passages", "count", s.passages),
                    "date", s.added) + (s.error.isEmpty() ? "" : "  -  " + s.error));
            meta.getStyleClass().add("dim");
            meta.setWrapText(true);
            Button remove = new Button(I18n.t("kb.remove"));
            remove.setOnAction(e -> {
                App.knowledge.removeSource(s.path);
                refresh();
            });
            box.getChildren().addAll(name, meta, remove);
            list.getChildren().add(box);
        }
        status.setText(sources.isEmpty() ? I18n.t("kb.indexedZero") : I18n.t(sources.size() == 1 ? "kb.indexedOne" : "kb.indexed", "count", sources.size()));
    }

    private void chooseFolder() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle(I18n.t("kb.chooseTitle"));
        File f = chooser.showDialog(null);
        if (f == null) return;
        try {
            KnowledgeBase.Source s = App.knowledge.addSource(f.toPath());
            refresh();
            status.setText(I18n.t("kb.added", "path", s.path,
                    "files", s.files == 1 ? I18n.t("kb.filesOne") : I18n.t("kb.files", "count", s.files),
                    "passages", s.passages == 1 ? I18n.t("kb.passagesOne") : I18n.t("kb.passages", "count", s.passages))
                    + (s.error.isEmpty() ? "" : "  " + s.error));
        } catch (Exception e) {
            status.setText(I18n.t("kb.cannotIndex", "error", e.getMessage()));
        }
    }

    private void search() {
        results.getChildren().clear();
        String q = query.getText().trim();
        if (q.isEmpty()) return;
        List<KnowledgeBase.Hit> hits = App.knowledge.search(q, 5);
        if (hits.isEmpty()) {
            results.getChildren().add(dim(I18n.t("kb.noMatch", "query", q)));
            return;
        }
        for (KnowledgeBase.Hit h : hits) {
            Label l = new Label(h.citation() + "  " + Util.ellipsis(h.passage.text.replace('\n', ' '), 200));
            l.getStyleClass().add("dim");
            l.setWrapText(true);
            results.getChildren().add(l);
        }
        status.setText(I18n.t(hits.size() == 1 ? "kb.matchedOne" : "kb.matched", "count", hits.size()));
    }

    private Label dim(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("dim");
        l.setWrapText(true);
        return l;
    }
}
