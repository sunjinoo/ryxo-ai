package com.ryxo.ai.ui;

import com.ryxo.ai.core.I18n;
import com.ryxo.ai.core.AppPaths;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.editions.EditionRegistry;
import com.ryxo.ai.engine.RuntimeCatalog;
import com.ryxo.ai.install.InstallPlan;
import com.ryxo.ai.install.Installer;
import com.ryxo.ai.models.Downloader;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The first-run sequence: welcome, edition, what it installs, progress, done.
 *
 * It shows one thing at a time and never starts a download before the size and the licence of that component are on
 * screen. Every number comes from the install plan, the same one the installer walks.
 */
public final class Wizard {

    private static final String[] TITLES = {
        "Welcome to RYXO AI", "Choose an edition", "What it will install", "Installing", "Ready"
    };

    private final BorderPane page = new BorderPane();
    private final VBox content = new VBox(12);
    private final Label stepLabel = new Label();
    private final Label progressLabel = new Label();
    private final ProgressBar bar = new ProgressBar(0);
    private final Button back = new Button(I18n.t("Back"));
    private final Button next = new Button(I18n.t("Get started"));
    private final Set<String> declined = new LinkedHashSet<String>();
    private String editionId = App.editions.activeId();
    private int step;
    private boolean busy;
    private String installSummary = "";
    private Runnable onFinish;

    public Region build(Runnable onFinish) {
        this.onFinish = onFinish;
        content.setPadding(new Insets(28, 32, 20, 32));
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background:transparent;-fx-background-color:transparent;");
        stepLabel.getStyleClass().add("dim");
        progressLabel.getStyleClass().add("dim");
        progressLabel.setWrapText(true);
        bar.setMaxWidth(Double.MAX_VALUE);
        back.setOnAction(e -> go(step - 1));
        next.setId("wizard-next");
        next.setOnAction(e -> advance());
        HBox buttons = new HBox(8, back, next);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        VBox footer = new VBox(6, bar, progressLabel, buttons);
        footer.setPadding(new Insets(10, 32, 16, 32));
        page.setTop(stepLabel);
        BorderPane.setMargin(stepLabel, new Insets(18, 32, 0, 32));
        page.setCenter(scroll);
        page.setBottom(footer);
        go(0);
        return page;
    }

    private InstallPlan plan() {
        return InstallPlan.forEdition(editionId, RuntimeCatalog.platformId(), false);
    }

    private void go(int target) {
        if (busy) return;
        step = Math.max(0, Math.min(TITLES.length - 1, target));
        stepLabel.setText("Step " + (step + 1) + " of " + TITLES.length);
        content.getChildren().clear();
        bar.setVisible(step == 3);
        progressLabel.setText("");
        back.setDisable(step == 0 || step >= 3);
        switch (step) {
            case 0: welcome(); break;
            case 1: editions(); break;
            case 2: components(); break;
            case 3: installing(); break;
            default: done(); break;
        }
    }

    private Label title(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("brand");
        l.setWrapText(true);
        return l;
    }

    private Label line(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("dim");
        l.setWrapText(true);
        return l;
    }

    private void welcome() {
        content.getChildren().addAll(
                title("Welcome to RYXO AI"),
                line("Lisa is an assistant that runs on this machine. No account, no server, nothing leaves the computer "
                        + "unless you send it somewhere yourself."),
                line("This takes a few minutes: choose an edition, look at exactly what it installs, and it downloads "
                        + "only what you agree to."),
                line("Everything you see on the next screens is a real size taken from the publisher of each component."));
        next.setText("Get started");
        next.setDisable(false);
    }

    private void editions() {
        content.getChildren().addAll(title("Choose an edition"),
                line("The same application with different amounts of capability. You can change this later in Setup."));
        HBox cards = new HBox(10);
        for (EditionRegistry.Edition e : App.editions.all()) {
            InstallPlan p = InstallPlan.forEdition(e.id, RuntimeCatalog.platformId(), false);
            VBox box = new VBox(5);
            box.getStyleClass().add("card");
            box.setPrefWidth(320);
            HBox.setHgrow(box, Priority.ALWAYS);
            Label name = new Label(e.name);
            name.getStyleClass().add("label");
            Label size = new Label(p.summary());
            size.getStyleClass().add("label");
            Label detail = new Label(e.limit);
            detail.getStyleClass().add("dim");
            detail.setWrapText(true);
            Button pick = new Button(e.id.equals(editionId) ? "Chosen" : "Choose " + e.name);
            pick.setDisable(e.id.equals(editionId));
            pick.setOnAction(ev -> {
                editionId = e.id;
                App.editions.setActive(e.id);
                App.settings.setQuiet("edition.active", e.id);
                App.settings.save();
                declined.clear();
                editions();
            });
            box.getChildren().addAll(name, size, detail, pick);
            cards.getChildren().add(box);
        }
        content.getChildren().add(cards);
        next.setText("Next");
        next.setDisable(false);
    }

    private void components() {
        InstallPlan plan = plan();
        Installer installer = new Installer(plan, AppPaths.root());
        content.getChildren().addAll(title("What " + plan.edition() + " installs"),
                line("Each component shows its size and its licence before anything is downloaded. Anything marked "
                        + "optional can be left out."));
        for (String component : plan.componentTotals().keySet()) {
            VBox box = new VBox(3);
            box.getStyleClass().add("card");
            boolean optional = true;
            int installed = 0;
            int count = 0;
            StringBuilder detail = new StringBuilder();
            for (InstallPlan.Step s : plan.steps()) {
                if (!s.component.equals(component)) continue;
                count++;
                optional = optional && s.optional;
                if (installer.isInstalled(s)) installed++;
                detail.append("     ").append(s.label).append("  ").append(s.sizeLabel()).append("  ")
                        .append(s.license).append(s.available ? "" : "  -  not downloadable yet").append('\n');
            }
            String nice = "core".equals(component) ? "Core" : "image-generation".equals(component)
                    ? "Image generation" : "voice-output".equals(component) ? "Egyptian voice" : component;
            Label name = new Label(nice + "  " + Util.humanBytes(plan.bytesFor(component))
                    + (optional ? "  (optional)" : ""));
            name.getStyleClass().add("label");
            Label files = line(detail.toString().replaceAll("\\s+$", ""));
            box.getChildren().addAll(name, files);
            if (installed == count && count > 0) box.getChildren().add(line("Already installed"));
            if (optional) {
                CheckBox include = new CheckBox(I18n.t("Include this component"));
                include.setSelected(!declined.contains(component));
                include.setOnAction(ev -> {
                    if (include.isSelected()) declined.remove(component);
                    else declined.add(component);
                    components();
                });
                box.getChildren().add(include);
            }
            content.getChildren().add(box);
        }
        content.getChildren().add(title("Total: " + totalText(plan)));
        next.setText("Install");
        next.setDisable(false);
    }

    private String totalText(InstallPlan plan) {
        long optional = plan.optionalBytes();
        long declinedOptional = 0;
        for (InstallPlan.Step s : plan.steps()) if (s.optional && declined.contains(s.component)) declinedOptional += s.bytes;
        long required = plan.totalBytes();
        long included = optional - declinedOptional;
        if (optional == 0) return String.format("%.2f GB", required / 1_000_000_000.0);
        if (included == 0) return String.format("%.2f GB, with %.2f GB of optional components left out",
                required / 1_000_000_000.0, optional / 1_000_000_000.0);
        return String.format("%.2f GB plus %.2f GB optional = %.2f GB", required / 1_000_000_000.0,
                included / 1_000_000_000.0, (required + included) / 1_000_000_000.0);
    }

    private void installing() {
        content.getChildren().addAll(title("Installing"),
                line("Each component is checked against the publisher's checksum and encrypted as it lands. If this is "
                        + "interrupted, run it again: it picks up where it stopped."));
        next.setDisable(true);
    }

    private void done() {
        content.getChildren().addAll(title("RYXO AI is ready"),
                line(installSummary),
                line("Everything stays on this machine. You can install or remove components at any time from Setup."));
        next.setText("Start chatting");
        next.setDisable(false);
    }

    private void advance() {
        if (step == 2) {
            startInstall();
            return;
        }
        if (step == 4) {
            App.settings.setQuiet("firstRun.done", true);
            App.settings.save();
            if (onFinish != null) onFinish.run();
            return;
        }
        go(step + 1);
    }

    private void startInstall() {
        final InstallPlan plan = plan();
        final Installer installer = new Installer(plan, AppPaths.root());
        final Set<String> declinedNow = new LinkedHashSet<String>(declined);
        busy = true;
        go(3);
        next.setDisable(true);
        Thread t = new Thread(() -> {
            Installer.Result result = installer.run(declinedNow,
                    (file, doneBytes, totalBytes, speed) -> Platform.runLater(() -> {
                        bar.setProgress(totalBytes <= 0 ? 0 : (double) doneBytes / totalBytes);
                        progressLabel.setText(file + "  " + Util.humanBytes(doneBytes) + " of " + Util.humanBytes(totalBytes));
                    }),
                    new Downloader.Control(),
                    (s, phase, fraction) -> Platform.runLater(() -> progressLabel.setText(s.label + ": " + phase)));
            Platform.runLater(() -> {
                busy = false;
                installSummary = (result.ok ? "" : "Stopped: ") + result.summary() + "."
                        + (result.error == null ? "" : "  " + result.error);
                com.ryxo.ai.core.Notifications.record(result.ok ? "install" : "install-failed",
                        result.ok ? plan.edition() + " installed" : "Install stopped", installSummary);
                go(4);
            });
        }, "ryxo-wizard-install");
        t.setDaemon(true);
        t.start();
    }
}
