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

    /** Read from the catalogue each time, so a language change is picked up. */
    private static String[] titles() {
        return new String[]{I18n.t("wizard.title1"), I18n.t("wizard.title2"), I18n.t("wizard.title3"),
                I18n.t("wizard.title4"), I18n.t("wizard.title5")};
    }

    private final BorderPane page = new BorderPane();
    private final VBox content = new VBox(12);
    private final Label stepLabel = new Label();
    private final Label progressLabel = new Label();
    private final ProgressBar bar = new ProgressBar(0);
    private final Button back = new Button(I18n.t("Back"));
    private final Button next = new Button(I18n.t("Get started"));
    private final Set<String> declined = new LinkedHashSet<String>();
    /** True once the optional components have been switched off, so a later plan() does not switch them back on. */
    private boolean seeded;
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
        InstallPlan plan = InstallPlan.forEdition(editionId, RuntimeCatalog.platformId(), false);
        if (!seeded) {
            // Every optional component starts switched off: the screen promises that only what is agreed to is
            // downloaded, and the image component alone is 1.78 GB.
            declined.addAll(com.ryxo.ai.install.SetupDefaults.initiallyDeclined(plan));
            seeded = true;
        }
        return plan;
    }

    private void go(int target) {
        if (busy) return;
        step = Math.max(0, Math.min(titles().length - 1, target));
        stepLabel.setText(I18n.t("wizard.step", "step", step + 1, "total", titles().length));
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

    private Region line(String text) {
        return Paragraph.of(text, "dim");
    }

    private void welcome() {
        content.getChildren().addAll(
                title(I18n.t("wizard.title1")),
                line(I18n.t("wizard.welcome1")),
                line(I18n.t("wizard.welcome2")),
                line(I18n.t("wizard.welcome3")));
        next.setText(I18n.t("Get started"));
        next.setDisable(false);
    }

    private void editions() {
        content.getChildren().addAll(title(I18n.t("wizard.title2")), line(I18n.t("wizard.editionsNote")));
        HBox cards = new HBox(10);
        for (EditionRegistry.Edition e : App.editions.all()) {
            InstallPlan p = InstallPlan.forEdition(e.id, RuntimeCatalog.platformId(), false);
            VBox box = new VBox(3);
            box.getStyleClass().add("card");
            box.setPrefWidth(320);
            HBox.setHgrow(box, Priority.ALWAYS);
            Label name = new Label(e.name);
            name.getStyleClass().add("label");
            // Two figures, each saying what it measures: the download, and what the edition occupies on disk.
            Label size = new Label(p.totalGb());
            size.getStyleClass().add("label");
            size.setWrapText(true);
            size.setMaxWidth(Double.MAX_VALUE);
            javafx.scene.layout.Region disk = Paragraph.of(p.diskGb(), "dim");
            // The catalogue writes the card's lines as "\n" between them. A plain Label prints those two
            // characters on screen, which is why the edition cards read "...:\nالمحرّك الصغير" instead of
            // breaking into lines.
            Label detail = new Label(I18n.or("editions." + e.id + ".limit", e.limit).replace("\\n", "\n"));
            detail.getStyleClass().add("dim");
            detail.setWrapText(true);
            detail.setMaxWidth(Double.MAX_VALUE);
            Button pick = new Button(e.id.equals(editionId) ? I18n.t("setup.chosenButton") : I18n.t("setup.choose", "name", e.name));
            pick.setDisable(e.id.equals(editionId));
            pick.setOnAction(ev -> {
                editionId = e.id;
                App.editions.setActive(e.id);
                App.settings.setQuiet("edition.active", e.id);
                App.settings.save();
                declined.clear();
                editions();
            });
            box.getChildren().addAll(name, size, disk);
            box.getChildren().addAll(detail, pick);
            cards.getChildren().add(box);
        }
        content.getChildren().add(cards);
        next.setText(I18n.t("wizard.next"));
        next.setDisable(false);
    }

    private void components() {
        InstallPlan plan = plan();
        Installer installer = new Installer(plan, AppPaths.root());
        content.getChildren().addAll(title(I18n.t("setup.whatInstalls", "edition", plan.edition())),
                line(I18n.t("wizard.componentsNote")));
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
                        .append(s.license).append(s.available ? "" : "  -  " + I18n.t("setup.notDownloadable")).append('\n');
            }
            String nice = "core".equals(component) ? I18n.t("setup.compCore") : "image-generation".equals(component)
                    ? I18n.t("setup.compImages") : "voice-output".equals(component) ? I18n.t("setup.compVoice") : component;
            Label name = new Label(nice + "  " + Util.humanBytes(plan.bytesFor(component)) + "  "
                    + I18n.t("size.download") + (optional ? "  " + I18n.t("setup.optional") : ""));
            name.getStyleClass().add("label");
            Region files = line(detail.toString().replaceAll("\\s+$", ""));
            box.getChildren().addAll(name, files);
            if (installed == count && count > 0) box.getChildren().add(line(I18n.t("wizard.alreadyInstalled")));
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
        content.getChildren().add(title(I18n.t("setup.total", "summary", totalText(plan))));
        next.setText(I18n.t("Install"));
        next.setDisable(false);
    }

    private String totalText(InstallPlan plan) {
        long optional = plan.optionalBytes();
        long declinedOptional = 0;
        for (InstallPlan.Step s : plan.steps()) if (s.optional && declined.contains(s.component)) declinedOptional += s.bytes;
        long required = plan.totalBytes();
        long included = optional - declinedOptional;
        if (optional == 0) return I18n.t("setup.sizeOnly", "size", gb(required));
        if (included == 0) return I18n.t("setup.sizeDeclined", "size", gb(required), "optional", gb(optional));
        return I18n.t("setup.sizePlus", "size", gb(required), "optional", gb(included),
                "total", gb(required + included));
    }

    private static String gb(long bytes) {
        return String.format("%.2f", bytes / 1_000_000_000.0);
    }

    private void installing() {
        content.getChildren().addAll(title(I18n.t("wizard.title4")), line(I18n.t("wizard.installingNote")));
        next.setDisable(true);
    }

    private void done() {
        content.getChildren().addAll(title(I18n.t("wizard.readyTitle")), line(installSummary),
                line(I18n.t("wizard.readyNote")));
        next.setText(I18n.t("wizard.startChatting"));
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
                        progressLabel.setText(I18n.t("setup.progress", "file", file, "done", Util.humanBytes(doneBytes), "total", Util.humanBytes(totalBytes)));
                    }),
                    new Downloader.Control(),
                    (s, phase, fraction) -> Platform.runLater(() -> progressLabel.setText(I18n.t("setup.phase", "step", s.label, "phase", phase))));
            Platform.runLater(() -> {
                busy = false;
                installSummary = (result.ok ? "" : I18n.t("wizard.stoppedPrefix") + " ") + result.summary() + "."
                        + (result.error == null ? "" : "  " + result.error);
                com.ryxo.ai.core.Notifications.record(result.ok ? "install" : "install-failed",
                        result.ok ? I18n.t("setup.notifyInstalled", "edition", plan.edition()) : I18n.t("setup.notifyStopped"),
                        installSummary);
                go(4);
            });
        }, "ryxo-wizard-install");
        t.setDaemon(true);
        t.start();
    }
}
