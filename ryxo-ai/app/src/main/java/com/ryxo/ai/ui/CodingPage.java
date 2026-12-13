package com.ryxo.ai.ui;

import com.ryxo.ai.core.I18n;
import com.ryxo.ai.engine.ChatMessage;
import com.ryxo.ai.engine.EngineManager;
import com.ryxo.ai.engine.TokenListener;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * The coding workspace: a place to put code and ask about it.
 *
 * <p>It never runs anything. There is no button on this page that executes code, and the page says so in as many
 * words, because a coding surface that quietly ran what a model wrote would be a hole in the machine rather than a
 * feature.
 */
public final class CodingPage implements Page {

    /** The languages the highlighted viewer covers; anything else opens unhighlighted, which the page states. */
    public static final String[] LANGUAGES = {"Java", "Python", "JavaScript", "TypeScript", "C#", "SQL", "Other"};

    private final TextArea editor = new TextArea();
    private final TextArea output = new TextArea();
    private final TextField question = new TextField();
    private final ComboBox<String> language = new ComboBox<String>();

    {
        language.setAccessibleText(I18n.t("code.language"));
    }
    private final Label status = new Label();
    /** What the model in use can actually do, when it is the small one. */
    private final Label modelNote = new Label();
    private final List<Button> actions = new ArrayList<Button>();
    private boolean running;

    public Region build() {
        VBox page = new VBox(10);
        page.setPadding(new Insets(16));

        Label title = new Label(I18n.t("code.title"));
        title.getStyleClass().add("brand");
        page.getChildren().addAll(title, Paragraph.of(I18n.t("code.sub"), "dim"), Paragraph.of(I18n.t("code.neverRuns"), "dim"));

        language.getItems().addAll(LANGUAGES);
        language.setValue("Java");
        Label langLabel = new Label(I18n.t("code.language"));
        langLabel.getStyleClass().add("dim");
        HBox langRow = new HBox(8, langLabel, language);
        langRow.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        page.getChildren().add(langRow);

        editor.setPromptText(I18n.t("code.editorPrompt"));
        editor.setPrefRowCount(14);
        editor.setStyle("-fx-font-family:monospace;");
        page.getChildren().add(editor);

        question.setPromptText(I18n.t("code.questionPrompt"));
        page.getChildren().add(question);

        HBox buttons = new HBox(8);
        buttons.getChildren().addAll(action("code.explain", Task.EXPLAIN), action("code.errors", Task.ERRORS),
                action("code.debug", Task.DEBUG), action("code.generate", Task.GENERATE),
                action("code.refactor", Task.REFACTOR), action("code.docs", Task.DOCS));
        page.getChildren().add(buttons);
        // The status line sits above the answer, where it can be seen: below the answer it was off the bottom of the
        // window on a small screen, which is the same as having no status at all.
        status.getStyleClass().add("dim");
        status.setWrapText(true);
        page.getChildren().add(status);
        modelNote.getStyleClass().add("dim");
        modelNote.setWrapText(true);
        modelNote.setVisible(false);
        modelNote.setManaged(false);
        page.getChildren().add(modelNote);

        output.setPromptText(I18n.t("code.outputPrompt"));
        output.setPrefRowCount(12);
        output.setEditable(false);
        output.setStyle("-fx-font-family:monospace;");
        VBox.setVgrow(output, Priority.ALWAYS);
        page.getChildren().add(output);

        Button copy = new Button(I18n.t("Copy"));
        copy.setOnAction(e -> copyOutput());
        Button export = new Button(I18n.t("code.export"));
        export.setOnAction(e -> exportOutput());
        Button stop = new Button(I18n.t("code.stop"));
        stop.setOnAction(e -> stop());
        HBox tools = new HBox(8, copy, export, stop);
        tools.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        page.getChildren().add(tools);

        ScrollPane scroll = new ScrollPane(page);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background:transparent;-fx-background-color:transparent;");
        refresh();
        return scroll;
    }

    private Button action(String key, Task task) {
        Button b = new Button(I18n.t(key));
        b.setOnAction(e -> run(task));
        actions.add(b);
        return b;
    }

    /** What the page can be asked for. Each is a prompt over the code in the editor; none of them executes anything. */
    private enum Task { EXPLAIN, ERRORS, DEBUG, GENERATE, REFACTOR, DOCS }

    public void refresh() {
        boolean allowed = App.editions != null && App.editions.active().has("coding-assist");
        for (Button b : actions) b.setDisable(!allowed || running);
        if (!allowed) {
            status.setText(I18n.t("code.locked"));
            return;
        }
        if (App.engines == null || App.engines.state() != EngineManager.State.READY) {
            status.setText(com.ryxo.ai.core.AiStatus.of(App.engines, App.modelManager).sentence());
            return;
        }
        status.setText(I18n.t("code.ready", "name",
                App.modelManager.activeSpec() == null ? "" : App.modelManager.activeSpec().name));
        // The small engine can be installed on any edition, and it is not a coding model. Saying so here is the
        // difference between a page that oversells and a page that tells the person what they have.
        com.ryxo.ai.models.ModelSpec active = App.modelManager.activeSpec();
        boolean compact = active != null && "compact".equals(active.level);
        modelNote.setText(compact ? I18n.t("code.compactNote") : "");
        modelNote.setVisible(compact);
        modelNote.setManaged(compact);
    }

    private void run(Task task) {
        String code = editor.getText() == null ? "" : editor.getText().trim();
        String asked = question.getText() == null ? "" : question.getText().trim();
        if (task != Task.GENERATE && code.isEmpty()) {
            status.setText(I18n.t("code.empty"));
            return;
        }
        if (task == Task.GENERATE && asked.isEmpty()) {
            status.setText(I18n.t("code.askWhatToBuild"));
            return;
        }
        if (App.engines == null) {
            status.setText(I18n.t("ai.notChecked"));
            return;
        }
        String lang = language.getValue() == null ? "text" : language.getValue();
        if (App.engines.state() != EngineManager.State.READY) {
            // The page starts the model itself. A workspace that only works after a chat message has been sent is a
            // workspace that looks broken on a fresh start.
            status.setText(I18n.t("code.starting"));
            App.engines.prepareAsync(() -> Platform.runLater(() -> generate(task, code, asked, lang)),
                    err -> Platform.runLater(() -> status.setText(err == null ? I18n.t("ai.noReason") : err)));
            return;
        }
        generate(task, code, asked, lang);
    }

    private void generate(Task task, String code, String asked, String lang) {
        List<ChatMessage> messages = new ArrayList<ChatMessage>();
        messages.add(ChatMessage.system(system()));
        messages.add(ChatMessage.user(prompt(task, lang, code, asked)));
        running = true;
        refresh();
        output.setText("");
        status.setText(I18n.t("code.working"));
        StringBuilder full = new StringBuilder();
        Thread worker = new Thread(() -> {
            try {
                App.engines.generate(messages, new TokenListener() {
                    @Override public void onToken(String piece) {
                        full.append(piece);
                        Platform.runLater(() -> output.appendText(piece));
                    }

                    @Override public void onDone(String text) {
                        Platform.runLater(() -> {
                            running = false;
                            refresh();
                        });
                    }

                    @Override public void onError(String message) {
                        Platform.runLater(() -> {
                            running = false;
                            status.setText(message);
                            refresh();
                        });
                    }
                });
            } catch (Exception e) {
                Platform.runLater(() -> {
                    running = false;
                    status.setText(e.getMessage() == null ? e.toString() : e.getMessage());
                    refresh();
                });
            }
        }, "coding");
        worker.setDaemon(true);
        worker.start();
    }

    /** The instruction the model gets. It is told not to claim it ran anything, because it cannot. */
    private String system() {
        return "You are a careful programming assistant working inside a desktop application that never executes code. "
                + "You cannot run anything, so never say that you ran, tested or executed the code. "
                + "Answer in " + ("ar".equals(I18n.lang()) ? "Egyptian Arabic" : "English") + ". "
                + "Be concrete and brief, and quote only the lines that matter.";
    }

    private String prompt(Task task, String lang, String code, String asked) {
        String head;
        switch (task) {
            case EXPLAIN: head = "Explain what this " + lang + " code does, step by step, then list anything that looks wrong."; break;
            case ERRORS: head = "Explain the errors in this " + lang + " code: what each one means and what to change."; break;
            case DEBUG: head = "Help debug this " + lang + " code. Say what you would check first and why, in order."; break;
            case GENERATE: head = "Write " + lang + " code for this request: " + asked
                    + "\nReturn the code, then a short note on how to run it yourself."; break;
            case REFACTOR: head = "Suggest refactorings for this " + lang + " code, strongest first, and show the changed lines."; break;
            default: head = "Write documentation comments for this " + lang + " code, in the style the code already uses."; break;
        }
        StringBuilder sb = new StringBuilder(head);
        if (!code.isEmpty()) sb.append("\n\nCode:\n```\n").append(code).append("\n```");
        if (!asked.isEmpty() && task != Task.GENERATE) sb.append("\n\nAlso asked: ").append(asked);
        return sb.toString();
    }

    private void stop() {
        // Through the chat service when there is one: it marks the cancel, so a chat answer that was streaming on the
        // same engine is not mistaken for an empty answer and asked again behind the person's back.
        if (App.chat != null) App.chat.stop();
        else if (App.engines != null) App.engines.cancel();
        running = false;
        refresh();
    }

    private void copyOutput() {
        javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
        content.putString(output.getText() == null ? "" : output.getText());
        javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
        status.setText(I18n.t("chat.copied", "n", String.valueOf(output.getText() == null ? 0 : output.getText().length())));
    }

    private void exportOutput() {
        String text = output.getText() == null ? "" : output.getText();
        if (text.isEmpty()) {
            status.setText(I18n.t("code.noOutput"));
            return;
        }
        FileChooser fc = new FileChooser();
        fc.setInitialFileName("answer.md");
        File f = fc.showSaveDialog(null);
        if (f == null) return;
        try {
            Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
            status.setText(I18n.t("code.exported", "path", f.getAbsolutePath()));
        } catch (Exception e) {
            status.setText(e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }
}
