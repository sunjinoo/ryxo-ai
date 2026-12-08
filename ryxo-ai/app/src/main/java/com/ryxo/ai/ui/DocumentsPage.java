package com.ryxo.ai.ui;

import com.ryxo.ai.core.I18n;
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
public final class DocumentsPage implements Page {

    private final VBox list = new VBox(10);
    private final Label status = new Label();
    private final TextField query = new TextField();
    private final VBox results = new VBox(6);
    private final TextField question = new TextField();
    private final Button askButton = new Button();
    private final VBox answer = new VBox(6);
    private String selected;

    public Region build() {
        list.setPadding(new Insets(16));
        status.getStyleClass().add("dim");
        status.setWrapText(true);
        query.setPromptText(I18n.t("docs.searchPrompt"));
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
        Label title = new Label(I18n.t("docs.title"));
        title.getStyleClass().add("brand");
        Region sub = Paragraph.of(I18n.t("docs.sub"), "dim");
        Button add = new Button(I18n.t("docs.add"));
        add.setOnAction(e -> choose());
        Button remove = new Button(I18n.t("docs.removeSelected"));
        remove.setOnAction(e -> {
            if (selected != null) {
                App.documents.remove(selected);
                selected = null;
                refresh();
            }
        });
        query.setPrefWidth(320);
        HBox tools = new HBox(8, add, remove, query, new Button(I18n.t("docs.search")) {{ setOnAction(e -> search()); }});
        tools.setAlignment(Pos.CENTER_LEFT);
        tools.setMaxWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        list.getChildren().addAll(title, sub, tools, status, results);

        question.setPromptText(I18n.t("docs.askPrompt"));
        question.setPrefWidth(320);
        question.setOnAction(e -> ask());
        askButton.setText(I18n.t("docs.ask"));
        askButton.setOnAction(e -> ask());
        HBox askRow = new HBox(8, question, askButton);
        askRow.setAlignment(Pos.CENTER_LEFT);
        askRow.setMaxWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        list.getChildren().addAll(askRow, answer);

        List<DocumentService.Document> docs = App.documents.all();
        if (docs.isEmpty()) {
            Label none = new Label(I18n.t("docs.none"));
            none.getStyleClass().add("dim");
            list.getChildren().add(none);
        }
        for (DocumentService.Document d : docs) {
            VBox box = new VBox(4);
            box.getStyleClass().add("card");
            Label name = new Label(d.name + "  " + I18n.t("docs.sizeLine", "size", Util.humanBytes(d.bytes), "chars", d.chars));
            name.getStyleClass().add("label");
            Label meta = new Label(I18n.t("docs.meta", "date", d.added, "hash", Util.ellipsis(d.sha256, 16),
                    "passages", d.chunks.size() == 1 ? I18n.t("docs.passagesOne") : I18n.t("docs.passages", "count", d.chunks.size())));
            meta.getStyleClass().add("dim");
            Button select = new Button(I18n.t(d.id.equals(selected) ? "docs.selected" : "docs.select"));
            select.setDisable(d.id.equals(selected));
            select.setOnAction(e -> {
                selected = d.id;
                refresh();
            });
            box.getChildren().addAll(name, meta, select);
            list.getChildren().add(box);
        }
        status.setText(I18n.t(docs.size() == 1 ? "docs.statusOne" : "docs.status",
                "count", docs.size(), "size", Util.humanBytes(App.documents.storageBytes()),
                "types", String.join(", ", App.documents.supportedExtensions())));
    }

    private void choose() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(I18n.t("docs.chooseTitle"));
        File f = chooser.showOpenDialog(null);
        if (f == null) return;
        try {
            DocumentService.Document d = App.documents.importFile(f.toPath());
            selected = d.id;
            refresh();
            status.setText(I18n.t("docs.added", "name", d.name, "chars", d.chars, "passages",
                    d.chunks.size() == 1 ? I18n.t("docs.passagesOne") : I18n.t("docs.passages", "count", d.chunks.size())));
        } catch (Exception e) {
            status.setText(I18n.t("docs.cannotRead", "error", e.getMessage()));
        }
    }

    /** Ask the model about the document that is selected, and show what it says. */
    private void ask() {
        answer.getChildren().clear();
        if (selected == null) {
            answer.getChildren().add(dim(I18n.t("docs.needSelect")));
            return;
        }
        String q = question.getText().trim();
        if (q.isEmpty()) return;
        if (App.engines == null || App.engines.state() != com.ryxo.ai.engine.EngineManager.State.READY) {
            answer.getChildren().add(dim(I18n.t("docs.needModel")));
            return;
        }
        askButton.setDisable(true);
        answer.getChildren().add(dim(I18n.t("docs.asking")));
        final String id = selected;
        Thread t = new Thread(() -> {
            final String said = App.documents.ask(id, q, App.engines, 4);
            Platform.runLater(() -> {
                answer.getChildren().clear();
                askButton.setDisable(false);
                if (said == null || said.trim().isEmpty()) {
                    answer.getChildren().add(dim(I18n.t("docs.askEmpty")));
                    return;
                }
                Label a = new Label(said);
                a.setWrapText(true);
                a.getStyleClass().add("label");
                answer.getChildren().add(a);
            });
        }, "doc-ask");
        t.setDaemon(true);
        t.start();
    }

    private void search() {
        results.getChildren().clear();
        if (selected == null) {
            results.getChildren().add(dim(I18n.t("docs.needSelect")));
            return;
        }
        String q = query.getText().trim();
        if (q.isEmpty()) return;
        List<String> hits = App.documents.search(selected, q, 5);
        if (hits.isEmpty()) {
            results.getChildren().add(dim(I18n.t("docs.noMatch", "query", q)));
            return;
        }
        for (String h : hits) {
            Label l = new Label(Util.ellipsis(h.replace('\n', ' '), 240));
            l.getStyleClass().add("dim");
            l.setWrapText(true);
            results.getChildren().add(l);
        }
        Platform.runLater(() -> status.setText(I18n.t(hits.size() == 1 ? "docs.matchedOne" : "docs.matched", "count", hits.size())));
    }

    private Label dim(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("dim");
        l.setWrapText(true);
        return l;
    }
}
