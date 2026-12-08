package com.ryxo.ai.ui;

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
public final class WorkflowsPage {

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
        name.setPromptText("Workflow name");
        name.setPrefWidth(200);
        steps.setPromptText("Tools, comma separated");
        steps.setPrefWidth(340);
        input.setPromptText("Input text to run it on");
        input.setPrefWidth(340);
        ScrollPane scroll = new ScrollPane(list);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background:transparent;-fx-background-color:transparent;");
        refresh();
        return scroll;
    }

    public void refresh() {
        list.getChildren().clear();
        Label title = new Label("Workflows");
        title.getStyleClass().add("brand");
        Label sub = new Label("A workflow is a named list of local tool steps. It runs on this machine, and each step's "
                + "result is shown, so a failure is visible instead of hidden.");
        sub.getStyleClass().add("dim");
        sub.setWrapText(true);
        Button create = new Button("Create");
        create.setOnAction(e -> create());
        HBox maker = new HBox(8, name, steps, create);
        maker.setAlignment(Pos.CENTER_LEFT);
        list.getChildren().addAll(title, sub, maker, status, output);

        List<Workflow> all = App.workflows.all();
        if (all.isEmpty()) {
            list.getChildren().add(dim("No workflows yet. " + toolCount()));
        }
        for (Workflow w : all) {
            VBox box = new VBox(4);
            box.getStyleClass().add("card");
            Label title2 = new Label(w.name + "  (" + w.steps.size() + " step(s))");
            title2.getStyleClass().add("label");
            Label stepList = dim(String.join(" -> ", w.steps));
            Button run = new Button("Run");
            run.setOnAction(e -> run(w));
            Button delete = new Button("Delete");
            delete.setOnAction(e -> {
                App.workflows.delete(w.id);
                refresh();
            });
            box.getChildren().addAll(title2, stepList, new HBox(8, run, delete));
            list.getChildren().add(box);
        }
        status.setText(count(all.size(), "workflow") + ", " + toolCount());
    }

    private void create() {
        String n = name.getText().trim();
        List<String> stepList = new ArrayList<String>();
        for (String s : steps.getText().split(",")) if (!s.trim().isEmpty()) stepList.add(s.trim());
        if (n.isEmpty() || stepList.isEmpty()) {
            status.setText("A workflow needs a name and at least one tool.");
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
        status.setText("Running " + w.name + "...");
        Thread t = new Thread(() -> {
            WorkflowEngine.RunResult r = App.workflows.run(w, text, (tool, detail) -> true,
                    line -> Platform.runLater(() -> output.getChildren().add(dim(line))));
            Platform.runLater(() -> {
                for (WorkflowEngine.StepResult s : r.steps) {
                    output.getChildren().add(dim((s.ok ? "ok  " : "failed  ") + s.tool + ": "
                            + Util.ellipsis(s.ok ? s.output.replace('\n', ' ') : s.error, 200)));
                }
                status.setText(r.ok ? "Finished " + w.name + "." : "Stopped: " + (r.error == null ? "a step failed" : r.error));
            });
        }, "ryxo-workflow");
        t.setDaemon(true);
        t.start();
    }

    private String toolCount() {
        int n = App.tools.available(App.editions).size();
        return n + (n == 1 ? " local tool is available." : " local tools are available.");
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
