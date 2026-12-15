package com.ryxo.ai.ui;

import com.ryxo.ai.code.CodeHighlighter;
import com.ryxo.ai.code.ProjectAnalysis;
import com.ryxo.ai.code.TextDiff;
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
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The coding workspace: a place to put code and ask about it.
 *
 * <p>It never runs anything. There is no button on this page that executes code, and the page says so in as many
 * words, because a coding surface that quietly ran what a model wrote would be a hole in the machine rather than a
 * feature. The same rule holds for the three local tools beside the model: the highlighted view, the comparison and
 * the folder analysis read the text and report on it, and none of them build, run or upload anything.
 */
public final class CodingPage implements Page {

    /** The languages the highlighted viewer covers; anything else opens unhighlighted, which the page states. */
    public static final String[] LANGUAGES = {"Java", "Python", "JavaScript", "TypeScript", "C#", "SQL", "Other"};

    /** What the lower half of the page is showing. The editor and the language stay put above it. */
    private enum Mode { ASK, HIGHLIGHT, COMPARE, PROJECT }

    private static final String MONO = "-fx-font-family:'DejaVu Sans Mono',monospace;-fx-font-size:12px;";

    private final TextArea editor = new TextArea();
    private final TextArea output = new TextArea();
    private final TextField question = new TextField();
    private final ComboBox<String> language = new ComboBox<String>();
    private final Label status = new Label();
    private final List<Button> actions = new ArrayList<Button>();
    private boolean running;

    private final VBox body = new VBox(10);
    private final List<Button> modes = new ArrayList<Button>();
    private final Button modeAsk = new Button();
    private final Button modeHighlight = new Button();
    private final Button modeCompare = new Button();
    private final Button modeProject = new Button();
    private Mode mode = Mode.ASK;

    private final TextFlow codeView = new TextFlow();
    private final VBox codeBox = new VBox();

    private final TextArea other = new TextArea();
    private final TextFlow diffView = new TextFlow();
    private final VBox diffBox = new VBox();
    private final Label diffStats = new Label();
    private TextDiff.Result lastDiff;

    private final TextArea reportView = new TextArea();
    private final Label projectNote = new Label();
    private Path projectRoot;

    private VBox askBox;
    private VBox highlightBox;
    private VBox compareBox;
    private VBox projectBox;

    public Region build() {
        VBox page = new VBox(10);
        page.setPadding(new Insets(16));

        Label title = new Label(I18n.t("code.title"));
        title.getStyleClass().add("brand");
        page.getChildren().addAll(title, Paragraph.of(I18n.t("code.sub"), "dim"),
                Paragraph.of(I18n.t("code.neverRuns"), "dim"));

        language.getItems().addAll(LANGUAGES);
        language.setValue("Java");
        Label langLabel = new Label(I18n.t("code.language"));
        langLabel.getStyleClass().add("dim");
        HBox langRow = new HBox(8, langLabel, language);
        langRow.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        page.getChildren().add(langRow);

        editor.setPromptText(I18n.t("code.editorPrompt"));
        editor.setPrefRowCount(12);
        editor.setStyle(MONO);
        page.getChildren().add(editor);
        editor.textProperty().addListener((obs, was, is) -> {
            if (mode == Mode.HIGHLIGHT) renderHighlight();
        });
        language.valueProperty().addListener((obs, was, is) -> {
            if (mode == Mode.HIGHLIGHT) renderHighlight();
        });

        modeAsk.setText(I18n.t("code.mode.ask"));
        modeHighlight.setText(I18n.t("code.mode.highlight"));
        modeCompare.setText(I18n.t("code.mode.compare"));
        modeProject.setText(I18n.t("code.mode.project"));
        modeAsk.setOnAction(e -> setMode(Mode.ASK));
        modeHighlight.setOnAction(e -> setMode(Mode.HIGHLIGHT));
        modeCompare.setOnAction(e -> setMode(Mode.COMPARE));
        modeProject.setOnAction(e -> setMode(Mode.PROJECT));
        modes.add(modeAsk);
        modes.add(modeHighlight);
        modes.add(modeCompare);
        modes.add(modeProject);
        HBox modeRow = new HBox(8, modeAsk, modeHighlight, modeCompare, modeProject);
        modeRow.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        page.getChildren().add(modeRow);

        page.getChildren().add(body);
        VBox.setVgrow(body, Priority.ALWAYS);

        status.getStyleClass().add("dim");
        status.setWrapText(true);
        page.getChildren().add(status);

        buildAsk();
        buildHighlight();
        buildCompare();
        buildProject();
        setMode(Mode.ASK);

        ScrollPane scroll = new ScrollPane(page);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background:transparent;-fx-background-color:transparent;");
        refresh();
        return scroll;
    }

    // ---- the model half, unchanged: ask about the code in the editor -------------------------------------------------

    private void buildAsk() {
        askBox = new VBox(10);
        question.setPromptText(I18n.t("code.questionPrompt"));
        askBox.getChildren().add(question);
        HBox buttons = new HBox(8);
        buttons.getChildren().addAll(action("code.explain", Task.EXPLAIN), action("code.errors", Task.ERRORS),
                action("code.debug", Task.DEBUG), action("code.generate", Task.GENERATE),
                action("code.refactor", Task.REFACTOR), action("code.docs", Task.DOCS));
        askBox.getChildren().add(buttons);
        output.setPromptText(I18n.t("code.outputPrompt"));
        output.setPrefRowCount(10);
        output.setEditable(false);
        output.setStyle(MONO);
        VBox.setVgrow(output, Priority.ALWAYS);
        askBox.getChildren().add(output);
        Button copy = new Button(I18n.t("Copy"));
        copy.setOnAction(e -> copy(output.getText(), "code.noOutput"));
        Button export = new Button(I18n.t("code.export"));
        export.setOnAction(e -> exportOutput());
        Button stop = new Button(I18n.t("code.stop"));
        stop.setOnAction(e -> stop());
        HBox tools = new HBox(8, copy, export, stop);
        tools.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        askBox.getChildren().add(tools);
    }

    private Button action(String key, Task task) {
        Button b = new Button(I18n.t(key));
        b.setOnAction(e -> run(task));
        actions.add(b);
        return b;
    }

    /** What the page can be asked for. Each is a prompt over the code in the editor; none of them executes anything. */
    private enum Task { EXPLAIN, ERRORS, DEBUG, GENERATE, REFACTOR, DOCS }

    // ---- the highlighted view ----------------------------------------------------------------------------------------

    private void buildHighlight() {
        highlightBox = new VBox(10);
        Label note = new Label(I18n.t("code.highlight.note"));
        note.getStyleClass().add("dim");
        note.setWrapText(true);
        codeBox.getChildren().add(codeView);
        codeBox.setStyle("-fx-background-color:" + skin().codeBg + ";-fx-padding:8;");
        highlightBox.getChildren().addAll(note, codeBox);
    }

    /** Draw the code with line numbers and colours. It reads the editor; it never writes to it. */
    private void renderHighlight() {
        if (codeView == null) return;
        codeView.getChildren().clear();
        String code = editor.getText() == null ? "" : editor.getText();
        if (code.isEmpty()) {
            status.setText(I18n.t("code.highlight.none"));
            return;
        }
        String lang = language.getValue();
        Skins.Skin skin = skin();
        codeBox.setStyle("-fx-background-color:" + skin.codeBg + ";-fx-padding:8;");
        List<CodeHighlighter.Span> spans = CodeHighlighter.highlight(code, lang);
        int line = 0;
        boolean lineStart = true;
        for (CodeHighlighter.Span span : spans) {
            String text = span.text(code);
            int from = 0;
            for (int i = 0; i < text.length(); i++) {
                if (text.charAt(i) == '\n') {
                    if (lineStart) {
                        codeView.getChildren().add(number(++line, skin));
                        lineStart = false;
                    }
                    token(text.substring(from, i), span.kind, skin);
                    codeView.getChildren().add(lineBreak());
                    lineStart = true;
                    from = i + 1;
                }
            }
            if (from < text.length()) {
                if (lineStart) {
                    codeView.getChildren().add(number(++line, skin));
                    lineStart = false;
                }
                token(text.substring(from), span.kind, skin);
            }
        }
        status.setText(CodeHighlighter.highlights(lang)
                ? I18n.t("code.highlight.done", "lines", String.valueOf(CodeHighlighter.lineCount(code)),
                        "lang", lang == null ? "" : lang)
                : I18n.t("code.highlight.unsupported", "lang", lang == null ? "" : lang));
    }

    private Text number(int n, Skins.Skin skin) {
        String digits = String.valueOf(n);
        while (digits.length() < 4) digits = " " + digits;
        Text t = new Text(digits + "  ");
        t.setStyle(MONO);
        t.setFill(Color.web(skin.dim));
        return t;
    }

    private Text lineBreak() {
        Text t = new Text("\n");
        t.setStyle(MONO);
        return t;
    }

    private void token(String text, CodeHighlighter.Kind kind, Skins.Skin skin) {
        if (text.isEmpty()) return;
        Text t = new Text(text);
        t.setStyle(MONO);
        t.setFill(colour(kind, skin));
        codeView.getChildren().add(t);
    }

    /**
     * Colours that read on both a light and a dark skin. The skin supplies the plain text and the comment colour, so
     * the view follows the owner's theme instead of fighting it.
     */
    private static Color colour(CodeHighlighter.Kind kind, Skins.Skin skin) {
        boolean dark = skin.dark;
        switch (kind) {
            case KEYWORD: return Color.web(dark ? "#b39dff" : "#5b3fd6");
            case STRING: return Color.web(dark ? "#8fd694" : "#0b6b34");
            case COMMENT: return Color.web(skin.dim);
            case NUMBER: return Color.web(dark ? "#ffb03a" : "#a24d00");
            default: return Color.web(skin.text);
        }
    }

    // ---- the comparison ----------------------------------------------------------------------------------------------

    private void buildCompare() {
        compareBox = new VBox(10);
        Label note = new Label(I18n.t("code.compare.note"));
        note.getStyleClass().add("dim");
        note.setWrapText(true);
        other.setPromptText(I18n.t("code.compare.otherPrompt"));
        other.setPrefRowCount(8);
        other.setStyle(MONO);
        Button run = new Button(I18n.t("code.compare.run"));
        run.setOnAction(e -> runCompare());
        diffStats.getStyleClass().add("dim");
        diffStats.setWrapText(true);
        diffBox.getChildren().add(diffView);
        diffBox.setStyle("-fx-background-color:" + skin().codeBg + ";-fx-padding:8;");
        Button copy = new Button(I18n.t("code.compare.copy"));
        copy.setOnAction(e -> copy(lastDiff == null ? "" : lastDiff.unified(3), "code.compare.nothing"));
        Button export = new Button(I18n.t("code.export"));
        export.setOnAction(e -> exportText(lastDiff == null ? "" : lastDiff.unified(3), "changes.diff"));
        HBox tools = new HBox(8, copy, export);
        tools.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        compareBox.getChildren().addAll(note, other, run, diffStats, diffBox, tools);
    }

    /** Compare the editor with the other version, and draw the result. */
    private void runCompare() {
        String left = editor.getText() == null ? "" : editor.getText();
        String right = other.getText() == null ? "" : other.getText();
        if (left.trim().isEmpty() || right.trim().isEmpty()) {
            status.setText(I18n.t("code.compare.empty"));
            return;
        }
        TextDiff.Result result = TextDiff.compare(left, right);
        lastDiff = result;
        Skins.Skin skin = skin();
        diffView.getChildren().clear();
        diffBox.setStyle("-fx-background-color:" + skin.codeBg + ";-fx-padding:8;");
        for (TextDiff.Row row : result.rows) {
            Text t = new Text(row.prefix() + row.text + "\n");
            t.setStyle(MONO);
            t.setFill(row.kind == TextDiff.Kind.ADDED ? Color.web(skin.dark ? "#8fd694" : "#0b6b34")
                    : row.kind == TextDiff.Kind.REMOVED ? Color.web(skin.dark ? "#ff8a80" : "#a3231b")
                    : Color.web(skin.dim));
            diffView.getChildren().add(t);
        }
        String stats = I18n.t("code.compare.result", "added", String.valueOf(result.added),
                "removed", String.valueOf(result.removed), "same", String.valueOf(result.same));
        diffStats.setText(result.truncated ? stats + " " + I18n.t("code.compare.truncated") : stats);
        status.setText(diffStats.getText());
    }

    // ---- the folder analysis ------------------------------------------------------------------------------------------

    private void buildProject() {
        projectBox = new VBox(10);
        projectNote.getStyleClass().add("dim");
        projectNote.setWrapText(true);
        projectNote.setText(I18n.t("code.project.note",
                "size", com.ryxo.ai.core.Util.humanBytes(ProjectAnalysis.Limits.defaults().maxFileBytes)));
        Button choose = new Button(I18n.t("code.project.choose"));
        choose.setOnAction(e -> chooseProject());
        Button again = new Button(I18n.t("code.project.again"));
        again.setOnAction(e -> analyseProject());
        HBox row = new HBox(8, choose, again);
        row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        reportView.setEditable(false);
        reportView.setPrefRowCount(14);
        reportView.setStyle(MONO);
        VBox.setVgrow(reportView, Priority.ALWAYS);
        Button copy = new Button(I18n.t("code.project.copy"));
        copy.setOnAction(e -> copy(reportView.getText(), "code.project.none"));
        HBox tools = new HBox(8, copy);
        tools.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        projectBox.getChildren().addAll(projectNote, row, reportView, tools);
    }

    private void chooseProject() {
        DirectoryChooser chooser = new DirectoryChooser();
        File chosen = chooser.showDialog(null);
        if (chosen == null) return;
        projectRoot = chosen.toPath();
        analyseProject();
    }

    /** Read the chosen folder on a worker thread: a big folder must not freeze the window. */
    private void analyseProject() {
        if (projectRoot == null) {
            status.setText(I18n.t("code.project.none"));
            return;
        }
        final Path root = projectRoot;
        status.setText(I18n.t("code.project.running"));
        reportView.setText("");
        Thread worker = new Thread(() -> {
            try {
                ProjectAnalysis.Report report = ProjectAnalysis.analyse(root, ProjectAnalysis.Limits.defaults());
                Platform.runLater(() -> {
                    reportView.setText(report.text());
                    status.setText(I18n.t("code.project.done", "files", String.valueOf(report.files),
                            "dirs", String.valueOf(report.dirs)));
                });
            } catch (RuntimeException e) {
                Platform.runLater(() -> status.setText(e.getMessage() == null ? e.toString() : e.getMessage()));
            }
        }, "coding-analysis");
        worker.setDaemon(true);
        worker.start();
    }

    // ---- shared --------------------------------------------------------------------------------------------------------

    private void setMode(Mode next) {
        mode = next;
        for (Button b : modes) b.getStyleClass().remove("primary");
        buttonFor(next).getStyleClass().add("primary");
        switch (next) {
            case HIGHLIGHT:
                body.getChildren().setAll(highlightBox);
                renderHighlight();
                break;
            case COMPARE:
                body.getChildren().setAll(compareBox);
                break;
            case PROJECT:
                body.getChildren().setAll(projectBox);
                break;
            default:
                body.getChildren().setAll(askBox);
                refresh();
                break;
        }
    }

    private Button buttonFor(Mode m) {
        switch (m) {
            case HIGHLIGHT: return modeHighlight;
            case COMPARE: return modeCompare;
            case PROJECT: return modeProject;
            default: return modeAsk;
        }
    }

    /** The skin the window is wearing, so the code view follows the theme instead of guessing at it. */
    private Skins.Skin skin() {
        if (App.settings == null) return Skins.MIDNIGHT;
        String id = App.settings.getString("appearance.skin", "");
        if (id != null && !id.isEmpty()) {
            Skins.Skin named = Skins.byId(id);
            if (named != null) return named;
        }
        return Skins.forMode("dark".equals(App.settings.getString("appearance.mode", "dark")));
    }

    public void refresh() {
        boolean allowed = App.editions != null && App.editions.active().has("coding-assist");
        for (Button b : actions) b.setDisable(!allowed || running);
        if (mode == Mode.HIGHLIGHT) {
            renderHighlight();
            return;
        }
        if (mode != Mode.ASK) return;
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
        if (App.engines != null) App.engines.cancel();
        running = false;
        refresh();
    }

    private void copy(String text, String emptyKey) {
        if (text == null || text.isEmpty()) {
            status.setText(I18n.t(emptyKey));
            return;
        }
        javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
        content.putString(text);
        javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
        status.setText(I18n.t("chat.copied", "n", String.valueOf(text.length())));
    }

    private void exportOutput() {
        exportText(output.getText() == null ? "" : output.getText(), "answer.md");
    }

    private void exportText(String text, String suggestedName) {
        if (text == null || text.isEmpty()) {
            status.setText(I18n.t("code.noOutput"));
            return;
        }
        FileChooser fc = new FileChooser();
        fc.setInitialFileName(suggestedName);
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
