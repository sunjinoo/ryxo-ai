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
    /** The scroller, so a rebuild puts the page back where the person left it. */
    private ScrollPane scroller;
    private final Label status = new Label();
    private final TextField query = new TextField();
    private final VBox results = new VBox(6);
    private final TextField question = new TextField();
    {
        query.setAccessibleText(I18n.t("docs.searchPrompt"));
        question.setAccessibleText(I18n.t("docs.askPrompt"));
    }
    private final Button askButton = new Button();
    private final VBox answer = new VBox(6);
    private String selected;
    /** The section being read, when one is open. A question asked now stays inside it. */
    private com.ryxo.ai.docs.DocumentOutline.Section openSection;
    /** Set when a section was just opened, so the page scrolls to the section it was asked for. */
    private boolean revealSection;
    private final VBox compareResults = new VBox(6);

    public Region build() {
        list.setPadding(new Insets(16));
        status.getStyleClass().add("dim");
        status.setWrapText(true);
        query.setPromptText(I18n.t("docs.searchPrompt"));
        query.setPrefWidth(320);
        query.setOnAction(e -> search());
        ScrollPane scroll = new ScrollPane(list);
        scroller = scroll;
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background:transparent;-fx-background-color:transparent;");
        refresh();
        return scroll;
    }

    public void refresh() {
        // A rebuild must not move the page: the thing just touched stays where it was.
        final double keep = scroller == null ? -1 : scroller.getVvalue();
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
            // A list of rows whose buttons all read "Select" says nothing about which document each one selects.
            select.setAccessibleText(I18n.t(d.id.equals(selected) ? "docs.selected" : "docs.select") + " " + d.name);
            select.setAccessibleRole(javafx.scene.AccessibleRole.BUTTON);
            select.setDisable(d.id.equals(selected));
            select.setOnAction(e -> {
                selected = d.id;
                refresh();
            });
            box.getChildren().addAll(name, meta, select);
            list.getChildren().add(box);
        }
        // The sections of the selected document: a heading list to jump by, and the section itself underneath.
        DocumentService.Document open = selected == null ? null : App.documents.byId(selected);
        if (open != null) {
            com.ryxo.ai.docs.DocumentOutline outline = App.documents.outline(selected);
            VBox sections = new VBox(4);
            sections.getStyleClass().add("card");
            Label sh = new Label(I18n.t("docs.sections", "count", String.valueOf(outline.sections().size())));
            sh.getStyleClass().add("label");
            sections.getChildren().add(sh);
            if (outline.sections().isEmpty()) {
                sections.getChildren().add(dim(I18n.t("docs.noSections")));
            }
            for (com.ryxo.ai.docs.DocumentOutline.Section sec : outline.sections()) {
                Button b = new Button(sec.title + "   (" + I18n.t("docs.lines",
                        "from", String.valueOf(sec.startLine + 1), "to", String.valueOf(sec.endLine)) + ")");
                b.setMaxWidth(Double.MAX_VALUE);
                b.setOnAction(e -> {
                    openSection = sec;
                    revealSection = true;
                    refresh();
                });
                sections.getChildren().add(b);
            }
            list.getChildren().add(sections);

            if (openSection != null) {
                VBox viewer = new VBox(4);
                viewer.getStyleClass().add("card");
                Label vh = new Label(openSection.title);
                vh.getStyleClass().add("label");
                Label cite = new Label(I18n.t("docs.source",
                        "where", App.documents.citation(selected, openSection)));
                cite.getStyleClass().add("dim");
                // The section text is shown as it reads, without the heading marker: the title above already says it,
                // and a raw "##" in an Arabic line gets reordered to the wrong end of it.
                String raw = App.documents.sectionText(selected, openSection).trim();
                String[] split = raw.split("\\R", 2);
                String head = split[0].replaceFirst("^#{1,6}\\s*", "").trim();
                String shown = head.equals(openSection.title.trim()) && split.length > 1
                        ? split[1].trim() : raw.replaceFirst("^#{1,6}\\s*", "");
                Label body = new Label(Util.ellipsis(shown, 4000));
                body.setWrapText(true);
                body.getStyleClass().add("dim");
                viewer.getChildren().addAll(vh, cite, body);
                list.getChildren().add(viewer);
                if (revealSection) {
                    revealSection = false;
                    // The section that was just opened is scrolled to, instead of opening below the fold.
                    javafx.application.Platform.runLater(() -> {
                        double top = viewer.getBoundsInParent().getMinY();
                        double visible = scroller.getViewportBounds().getHeight();
                        double span = Math.max(1, list.getHeight() - visible);
                        scroller.setVvalue(Math.max(0, Math.min(1, (top - 24) / span)));
                    });
                }
            }
        }

        // Comparison: two documents, section by section. Offered only when there are two to compare.
        if (docs.size() >= 2) {
            VBox compare = new VBox(6);
            compare.getStyleClass().add("card");
            Label ch = new Label(I18n.t("docs.compare"));
            ch.getStyleClass().add("label");
            javafx.scene.control.ComboBox<DocumentService.Document> other =
                    new javafx.scene.control.ComboBox<DocumentService.Document>();
            for (DocumentService.Document d : docs) if (!d.id.equals(selected)) other.getItems().add(d);
            if (!other.getItems().isEmpty()) other.setValue(other.getItems().get(0));
            other.setMaxWidth(Double.MAX_VALUE);
            other.setConverter(new javafx.util.StringConverter<DocumentService.Document>() {
                @Override public String toString(DocumentService.Document d) { return d == null ? "" : d.name; }
                @Override public DocumentService.Document fromString(String s) { return null; }
            });
            Button run = new Button(I18n.t("docs.compareRun"));
            run.setMaxWidth(Region.USE_PREF_SIZE);
            run.setDisable(selected == null || other.getValue() == null);
            run.setOnAction(e -> {
                compareResults.getChildren().clear();
                if (selected == null || other.getValue() == null) return;
                List<com.ryxo.ai.docs.DocumentComparison.Change> changes =
                        App.documents.compare(selected, other.getValue().id);
                if (changes.isEmpty()) {
                    compareResults.getChildren().add(dim(I18n.t("docs.compareEmpty")));
                    return;
                }
                Label sum = new Label(I18n.t("docs.compareSummary",
                        "summary", com.ryxo.ai.docs.DocumentComparison.summary(changes)));
                sum.getStyleClass().add("label");
                compareResults.getChildren().add(sum);
                for (com.ryxo.ai.docs.DocumentComparison.Change c : changes) {
                    Label l = new Label(c.kind + "  " + c.title + "  (" + c.wordsBefore + " -> " + c.wordsAfter
                            + ", " + Math.round(c.overlap * 100) + "%)");
                    l.getStyleClass().add("dim");
                    l.setWrapText(true);
                    compareResults.getChildren().add(l);
                }
            });
            Label need = new Label(selected == null ? I18n.t("docs.needSelect") : "");
            need.getStyleClass().add("dim");
            need.setWrapText(true);
            compare.getChildren().addAll(ch, other, run, need, compareResults);
            list.getChildren().add(compare);
        }

        status.setText(I18n.t(docs.size() == 1 ? "docs.statusOne" : "docs.status",
                "count", docs.size(), "size", Util.humanBytes(App.documents.storageBytes()),
                "types", String.join(", ", App.documents.supportedExtensions())));
        restore(keep);
    }

    private void restore(double value) {
        if (value < 0 || scroller == null) return;
        javafx.application.Platform.runLater(() -> scroller.setVvalue(value));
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
        final com.ryxo.ai.docs.DocumentOutline.Section section = openSection;
        Thread t = new Thread(() -> {
            final com.ryxo.ai.docs.DocumentService.Answer said = section == null
                    ? App.documents.answer(id, q, App.engines, 4)
                    : new com.ryxo.ai.docs.DocumentService.Answer(
                            App.documents.askInSection(id, section, q, App.engines), java.util.List.of());
            Platform.runLater(() -> {
                answer.getChildren().clear();
                askButton.setDisable(false);
                if (said.text == null || said.text.trim().isEmpty()) {
                    answer.getChildren().add(dim(I18n.t("docs.askEmpty")));
                    return;
                }
                Label a = new Label(said.text);
                a.setWrapText(true);
                a.getStyleClass().add("label");
                answer.getChildren().add(a);
                // The source is shown with the answer, so the claim can be checked against the document.
                String where = App.documents.citation(id, section);
                // Which line the answer came from, when the number can be found in the passage: a bare "372.50" is an
                // answer, "372.50 - قيمة الاستهلاك" is a claim the reader can judge.
                String label = said.label();
                if (!label.isEmpty()) where = where + " - " + label;
                answer.getChildren().add(dim(I18n.t("docs.source", "where", where)));
                // And the passage itself, word for word: a small model's wrong number is visibly wrong beside the
                // line it was read from, where the same number alone would read as an answer.
                for (String p : said.passages) {
                    Label from = new Label(Util.ellipsis(com.ryxo.ai.docs.DocumentService.Answer.readable(p), 240));
                    from.setWrapText(true);
                    from.getStyleClass().add("dim");
                    answer.getChildren().add(from);
                }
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
