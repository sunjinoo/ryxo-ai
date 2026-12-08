package com.ryxo.ai.ui;

import com.ryxo.ai.core.I18n;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.engine.ChatMessage;
import com.ryxo.ai.engine.EngineManager;
import com.ryxo.ai.engine.TokenListener;
import com.ryxo.ai.kb.GroundedAnswer;
import com.ryxo.ai.kb.KnowledgeBase;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Local knowledge: folders the user approved, what was indexed from them, and search with citations. */
public final class KnowledgePage {

    private final VBox list = new VBox(10);
    private final Label status = new Label();
    private final VBox results = new VBox(6);
    private final TextField query = new TextField();
    private final TextArea answer = new TextArea();
    private ScrollPane page;
    private boolean asking;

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
        page = scroll;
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
        Button ask = new Button(I18n.t("kb.answer"));
        ask.setOnAction(e -> ask());
        ask.setDisable(asking);
        query.setPrefWidth(320);
        HBox actions = new HBox(8, add, reindex, query, search, ask);
        actions.setAlignment(Pos.CENTER_LEFT);
        actions.setMaxWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        answer.setEditable(false);
        answer.setWrapText(true);
        answer.setPrefRowCount(10);
        answer.setPromptText(I18n.t("kb.answerPrompt"));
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
        // The answer sits below the sources it came from, so the pane reads as a result of them rather than above them.
        list.getChildren().add(answer);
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

    /**
     * Asks the model over the passages that matched, then shows the answer with the passages it used. The answer is
     * only called grounded when it names at least one of them; {@link GroundedAnswer} decides that and says so.
     */
    private void ask() {
        String q = query.getText() == null ? "" : query.getText().trim();
        if (q.isEmpty()) {
            status.setText(I18n.t("kb.prompt"));
            return;
        }
        List<KnowledgeBase.Hit> hits = App.knowledge.search(q, 5);
        if (hits.isEmpty()) {
            answer.setText("");
            status.setText(I18n.t("kb.noMatch", "query", q));
            return;
        }
        if (App.engines == null) {
            status.setText(I18n.t("ai.notChecked"));
            return;
        }
        if (App.engines.state() != EngineManager.State.READY) {
            // The page starts the model itself, so asking a question on a fresh start does not look broken.
            status.setText(I18n.t("kb.starting"));
            App.engines.prepareAsync(() -> Platform.runLater(() -> answerFrom(q, hits)),
                    err -> Platform.runLater(() -> status.setText(err == null ? I18n.t("ai.noReason") : err)));
            return;
        }
        answerFrom(q, hits);
    }

    private void answerFrom(String q, List<KnowledgeBase.Hit> hits) {
        List<ChatMessage> messages = new ArrayList<ChatMessage>();
        messages.add(ChatMessage.system(GroundedAnswer.instruction(hits) + " Answer in "
                + ("ar".equals(I18n.lang()) ? "Egyptian Arabic." : "English.")));
        messages.add(ChatMessage.user(GroundedAnswer.prompt(q, hits)));
        asking = true;
        refresh();
        answer.setText("");
        status.setText(I18n.t("kb.answering", "count", hits.size()));
        StringBuilder full = new StringBuilder();
        Thread worker = new Thread(() -> {
            try {
                App.engines.generate(messages, 0.2, 220, new TokenListener() {
                    @Override public void onToken(String piece) {
                        full.append(piece);
                        Platform.runLater(() -> answer.setText(GroundedAnswer.render(full.toString(), hits)));
                    }

                    @Override public void onDone(String text) {
                        Platform.runLater(() -> {
                            asking = false;
                            String raw = full.length() == 0 ? text : full.toString();
                            String shown = GroundedAnswer.render(raw, hits);
                            answer.setText(shown);
                            refresh();
                            // The status is read off what the model said, not off the rendered pane: the pane names
                            // the passage the app matched, which would otherwise count as a second citation.
                            int used = GroundedAnswer.cited(raw, hits).size();
                            status.setText(GroundedAnswer.mislabelled(raw, hits) ? I18n.t("kb.answerMislabelled")
                                    : !GroundedAnswer.hasContent(raw, hits) ? I18n.t("kb.answerFailed")
                                    : used == 0 ? I18n.t("kb.answeredUnsourced")
                                    : used == 1 ? I18n.t("kb.answeredOne")
                                    : I18n.t("kb.answered", "count", used));
                            if (page != null) page.setVvalue(1);
                        });
                    }

                    @Override public void onError(String message) {
                        Platform.runLater(() -> {
                            asking = false;
                            refresh();
                            status.setText(message);
                        });
                    }
                });
            } catch (Exception e) {
                Platform.runLater(() -> {
                    asking = false;
                    refresh();
                    status.setText(e.getMessage() == null ? e.toString() : e.getMessage());
                });
            }
        }, "knowledge");
        worker.setDaemon(true);
        worker.start();
    }

    private Label dim(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("dim");
        l.setWrapText(true);
        return l;
    }
}
