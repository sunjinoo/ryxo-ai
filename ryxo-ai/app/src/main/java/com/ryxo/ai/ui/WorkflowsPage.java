package com.ryxo.ai.ui;

import com.ryxo.ai.core.I18n;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.workflow.Workflow;
import com.ryxo.ai.workflow.WorkflowEngine;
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

import java.util.ArrayList;
import java.util.List;

/** Local workflows: a named list of tool steps the user can run on an input, with each step's result shown. */
public final class WorkflowsPage implements Page {

    private final VBox list = new VBox(10);
    private final Label status = new Label();
    private final VBox output = new VBox(4);
    private final TextField name = new TextField();
    private final TextField steps = new TextField();
    private final TextField input = new TextField();

    public Region build() {
        list.setPadding(new Insets(16));
        status.getStyleClass().add("dim");
        status.setWrapText(true);
        name.setPromptText(I18n.t("wf.namePrompt"));
        name.setPrefWidth(200);
        steps.setPromptText(I18n.t("wf.stepsPrompt"));
        steps.setPrefWidth(340);
        input.setPromptText(I18n.t("wf.inputPrompt"));
        input.setPrefWidth(340);
        ScrollPane scroll = new ScrollPane(list);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background:transparent;-fx-background-color:transparent;");
        refresh();
        return scroll;
    }

    public void refresh() {
        list.getChildren().clear();
        Label title = new Label(I18n.t("wf.title"));
        title.getStyleClass().add("brand");
        Region sub = Paragraph.of(I18n.t("wf.sub"), "dim");
        Button create = new Button(I18n.t("wf.create"));
        create.setOnAction(e -> create());
        name.setPrefWidth(240);
        steps.setPrefWidth(300);
        HBox maker = new HBox(8, name, steps, create);
        maker.setAlignment(Pos.CENTER_LEFT);
        maker.setMaxWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        // The tool count is its own line. Appending it to the empty-state sentence welded two sentences into one,
        // and the full stop that ended the first one landed in the middle of the second.
        Region tools = Paragraph.of(toolCount(), "dim");
        // The input box is where a workflow's text goes. It was created and read by run() but never added to the
        // window, so a workflow could only ever run on an empty string and every step failed with nothing to work on.
        input.setPrefWidth(560);
        list.getChildren().addAll(title, sub, tools, maker, input, status, output);

        List<Workflow> all = App.workflows.all();
        if (all.isEmpty()) {
            list.getChildren().add(dim(I18n.t("wf.none")));
        }
        for (Workflow w : all) {
            VBox box = new VBox(4);
            box.getStyleClass().add("card");
            Label title2 = new Label(w.name + "  " + (w.steps.size() == 1 ? I18n.t("wf.stepOne") : I18n.t("wf.steps", "count", w.steps.size())));
            title2.getStyleClass().add("label");
            Label stepList = dim(String.join(" -> ", w.steps));
            Button run = new Button(I18n.t("wf.run"));
            run.setOnAction(e -> run(w));
            Button delete = new Button(I18n.t("wf.delete"));
            delete.setOnAction(e -> {
                App.workflows.delete(w.id);
                refresh();
            });
            box.getChildren().addAll(title2, stepList, new HBox(8, run, delete));
            list.getChildren().add(box);
        }
        status.setText(all.size() == 1 ? I18n.t("wf.workflowOne") : I18n.t("wf.workflows", "count", all.size()));
    }

    private void create() {
        String n = name.getText().trim();
        List<String> stepList = new ArrayList<String>();
        for (String s : steps.getText().split(",")) if (!s.trim().isEmpty()) stepList.add(s.trim());
        if (n.isEmpty() || stepList.isEmpty()) {
            status.setText(I18n.t("wf.needName"));
            return;
        }
        App.workflows.create(n, stepList, true);
        name.clear();
        steps.clear();
        refresh();
    }

    private void run(Workflow w) {
        String text = input.getText().trim();
        output.getChildren().clear();
        status.setText(I18n.t("wf.running", "name", w.name));
        Thread t = new Thread(() -> {
            WorkflowEngine.RunResult r = App.workflows.run(w, text, (tool, detail) -> true,
                    line -> Platform.runLater(() -> output.getChildren().add(dim(line))));
            Platform.runLater(() -> {
                for (WorkflowEngine.StepResult s : r.steps) {
                    output.getChildren().add(dim((s.ok ? I18n.t("wf.ok") : I18n.t("wf.failed")) + "  " + s.tool + ": "
                            + Util.ellipsis(s.ok ? s.output.replace('\n', ' ') : s.error, 200)));
                }
                status.setText(r.ok ? I18n.t("wf.finished", "name", w.name) : I18n.t("wf.stopped", "error", r.error == null ? I18n.t("wf.stepFailed") : r.error));
            });
        }, "ryxo-workflow");
        t.setDaemon(true);
        t.start();
    }

    private String toolCount() {
        int n = App.tools.available(App.editions).size();
        return n == 1 ? I18n.t("wf.toolOne") : I18n.t("wf.tools", "count", n);
    }

    private static String count(int n, String noun) {
        return n + " " + noun + (n == 1 ? "" : "s");
    }

    private Label dim(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("dim");
        l.setWrapText(true);
        return l;
    }
}
