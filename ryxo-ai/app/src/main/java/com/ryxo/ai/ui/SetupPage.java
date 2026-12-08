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
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * First-run setup and the install screen: pick an edition, see every component with its real size and licence, decline
 * what is optional, watch it install, and re-run it later without leaving anything half-installed.
 *
 * Every number here comes from the install plan, so the screen cannot quote a size the installer will not use.
 */
public final class SetupPage {

    private final VBox list = new VBox(12);
    private final VBox footer = new VBox(6);
    private final Label totalLabel = new Label();
    private Button installButton;
    private Button verifyButton;
    private final Label progressLabel = new Label();
    private final ProgressBar bar = new ProgressBar(0);
    private final Set<String> declined = new LinkedHashSet<String>();
    private volatile boolean busy;
    private String editionId = App.editions.activeId();

    public Region build() {
        list.setPadding(new Insets(16));
        progressLabel.getStyleClass().add("dim");
        progressLabel.setWrapText(true);
        ScrollPane scroll = new ScrollPane(list);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background:transparent;-fx-background-color:transparent;");
        buildFooter();
        javafx.scene.layout.BorderPane page = new javafx.scene.layout.BorderPane(scroll);
        page.setBottom(footer);
        refresh();
        return page;
    }

    /**
     * The total and the Install button sit outside the scroll area, so the action that matters is always visible
     * without scrolling past the component list.
     */
    private void buildFooter() {
        totalLabel.getStyleClass().add("label");
        totalLabel.setWrapText(true);
        installButton = new Button(I18n.t("Install"));
        installButton.setId("install-button");
        installButton.setOnAction(e -> startInstall(plan()));
        verifyButton = new Button(I18n.t("Verify installed components"));
        verifyButton.setId("verify-button");
        verifyButton.setOnAction(e -> startVerify(plan()));
        HBox actions = new HBox(8, installButton, verifyButton);
        actions.setAlignment(Pos.CENTER_LEFT);
        bar.setMaxWidth(Double.MAX_VALUE);
        bar.setVisible(false);
        footer.getChildren().addAll(totalLabel, actions, bar, progressLabel);
        footer.getStyleClass().add("card");
        footer.setPadding(new Insets(10, 16, 10, 16));
    }

    private InstallPlan plan() {
        return InstallPlan.forEdition(editionId, RuntimeCatalog.platformId(), false);
    }

    public void refresh() {
        list.getChildren().clear();
        Label title = new Label(I18n.t("Set up RYXO AI"));
        title.getStyleClass().add("brand");
        Label sub = new Label("Choose an edition, then look at what it installs. Every component shows its real size "
                + "and its licence before anything is downloaded, and optional components can be left out.");
        sub.getStyleClass().add("dim");
        sub.setWrapText(true);
        list.getChildren().addAll(title, sub);

        HBox editions = new HBox(10);
        for (EditionRegistry.Edition e : App.editions.all()) editions.getChildren().add(editionCard(e));
        list.getChildren().add(editions);

        InstallPlan plan = plan();
        Installer installer = new Installer(plan, AppPaths.root());
        Label componentsTitle = new Label("What " + plan.edition() + " installs");
        componentsTitle.getStyleClass().add("label");
        list.getChildren().add(componentsTitle);
        for (String component : plan.componentTotals().keySet()) {
            list.getChildren().add(componentCard(plan, installer, component));
        }

        totalLabel.setText("Total: " + summaryFor(plan));
        bar.setVisible(busy);
        if (installButton != null) installButton.setDisable(busy);
        if (verifyButton != null) verifyButton.setDisable(busy);
        if (busy) installStateLabel();
    }

    private void installStateLabel() {
        if (progressLabel.getText() == null || progressLabel.getText().isEmpty()) progressLabel.setText("Working...");
    }

    /** The total the user is agreeing to, with the optional part shown separately instead of folded in silently. */
    private String summaryFor(InstallPlan plan) {
        long optional = plan.optionalBytes();
        long declinedOptional = 0;
        for (InstallPlan.Step s : plan.steps()) if (s.optional && declined.contains(s.component)) declinedOptional += s.bytes;
        long required = plan.totalBytes();
        long included = optional - declinedOptional;
        if (optional == 0) return String.format("%.2f GB", required / 1_000_000_000.0);
        if (included == 0) {
            return String.format("%.2f GB, with %.2f GB of optional components left out",
                    required / 1_000_000_000.0, optional / 1_000_000_000.0);
        }
        return String.format("%.2f GB plus %.2f GB optional = %.2f GB", required / 1_000_000_000.0,
                included / 1_000_000_000.0, (required + included) / 1_000_000_000.0);
    }

    private Region editionCard(EditionRegistry.Edition e) {
        InstallPlan p = InstallPlan.forEdition(e.id, RuntimeCatalog.platformId(), false);
        boolean active = e.id.equals(editionId);
        VBox box = new VBox(4);
        box.getStyleClass().add("card");
        box.setPrefWidth(320);
        HBox.setHgrow(box, Priority.ALWAYS);
        Label name = new Label(e.name + (active ? "  (chosen)" : ""));
        name.getStyleClass().add("label");
        Label tagline = new Label(e.tagline);
        tagline.getStyleClass().add("dim");
        tagline.setWrapText(true);
        Label size = new Label(p.summary());
        size.getStyleClass().add("label");
        Label detail = new Label(e.limit);
        detail.getStyleClass().add("dim");
        detail.setWrapText(true);
        Button choose = new Button(active ? "Chosen" : "Choose " + e.name);
        choose.setDisable(active || busy);
        choose.setOnAction(ev -> {
            editionId = e.id;
            App.editions.setActive(e.id);
            App.settings.setQuiet("edition.active", e.id);
            App.settings.save();
            declined.clear();
            refresh();
        });
        box.getChildren().addAll(name, tagline, size, detail, choose);
        return box;
    }

    private Region componentCard(InstallPlan plan, Installer installer, String component) {
        VBox box = new VBox(4);
        box.getStyleClass().add("card");
        List<InstallPlan.Step> steps = new java.util.ArrayList<InstallPlan.Step>();
        boolean optional = true;
        boolean available = true;
        int installed = 0;
        for (InstallPlan.Step s : plan.steps()) {
            if (!s.component.equals(component)) continue;
            steps.add(s);
            optional = optional && s.optional;
            available = available && s.available;
            if (installer.isInstalled(s)) installed++;
        }
        String nice = "core".equals(component) ? "Core" : "image-generation".equals(component)
                ? "Image generation" : "voice-output".equals(component) ? "Egyptian voice" : component;
        Label name = new Label(nice + "  " + Util.humanBytes(plan.bytesFor(component))
                + (optional ? "  (optional)" : ""));
        name.getStyleClass().add("label");
        Label state = new Label(installed == steps.size() ? "Installed"
                : installed == 0 ? "Not installed" : installed + " of " + steps.size() + " files installed");
        state.getStyleClass().add("dim");
        box.getChildren().addAll(name, state);
        for (InstallPlan.Step s : steps) {
            Label line = new Label("   " + s.label + "  " + s.sizeLabel() + "  " + s.license
                    + (s.available ? "" : "  -  not downloadable yet"));
            line.getStyleClass().add("dim");
            line.setWrapText(true);
            box.getChildren().add(line);
        }
        if (!available) {
            Label why = new Label("   This component cannot be downloaded yet: the piece that is missing is described "
                    + "in the plan and in the blockers document.");
            why.getStyleClass().add("dim");
            why.setWrapText(true);
            box.getChildren().add(why);
        }
        if (optional) {
            CheckBox include = new CheckBox(I18n.t("Include this component"));
            include.setSelected(!declined.contains(component));
            include.setOnAction(ev -> {
                if (include.isSelected()) declined.remove(component);
                else declined.add(component);
                refresh();
            });
            box.getChildren().add(include);
        }
        return box;
    }

    private void startInstall(InstallPlan plan) {
        if (busy) return;
        busy = true;
        bar.setProgress(0);
        progressLabel.setText("Starting...");
        refresh();
        final Installer installer = new Installer(plan, AppPaths.root());
        final Set<String> declinedNow = new LinkedHashSet<String>(declined);
        Thread t = new Thread(() -> {
            Installer.Result result = installer.run(declinedNow,
                    (file, done, total, speed) -> Platform.runLater(() -> {
                        bar.setProgress(total <= 0 ? 0 : (double) done / total);
                        progressLabel.setText(file + "  " + Util.humanBytes(done) + " of " + Util.humanBytes(total));
                    }),
                    new Downloader.Control(),
                    (step, phase, fraction) -> Platform.runLater(() -> progressLabel.setText(step.label + ": " + phase)));
            Platform.runLater(() -> {
                busy = false;
                progressLabel.setText((result.ok ? "Finished. " : "Stopped. ") + result.summary()
                        + (result.error == null ? "" : "  -  " + result.error));
                com.ryxo.ai.core.Notifications.record(result.ok ? "install" : "install-failed",
                        result.ok ? plan.edition() + " installed" : "Install stopped", result.summary());
                refresh();
            });
        }, "ryxo-install");
        t.setDaemon(true);
        t.start();
    }

    private void startVerify(InstallPlan plan) {
        if (busy) return;
        busy = true;
        progressLabel.setText("Checking every installed component against its recorded hash...");
        refresh();
        final Installer installer = new Installer(plan, AppPaths.root());
        Thread t = new Thread(() -> {
            final List<String> bad = installer.verifyInstalled();
            Platform.runLater(() -> {
                busy = false;
                progressLabel.setText(bad.isEmpty() ? "All installed components match their recorded hash."
                        : bad.size() + " component(s) no longer match: " + String.join(", ", bad));
                refresh();
            });
        }, "ryxo-verify");
        t.setDaemon(true);
        t.start();
    }
}
