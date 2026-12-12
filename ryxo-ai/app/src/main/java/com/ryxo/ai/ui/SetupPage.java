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
public final class SetupPage implements Page {

    private final VBox list = new VBox(12);
    private final VBox footer = new VBox(6);
    private final Label totalLabel = new Label();
    private Button installButton;
    private Button verifyButton;
    private final Label progressLabel = new Label();
    private final ProgressBar bar = new ProgressBar(0);
    private final Set<String> declined = new LinkedHashSet<String>();
    /** True once the optional components have been switched off, so a later plan() does not switch them back on. */
    private boolean seeded;
    private volatile boolean busy;
    private String editionId = App.editions.activeId();

    public Region build() {
        list.setPadding(new Insets(12, 16, 12, 16));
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
        InstallPlan plan = InstallPlan.forEdition(editionId, RuntimeCatalog.platformId(), false);
        if (!seeded) {
            // Every optional component starts switched off: the page promises that only what is agreed to is
            // downloaded, and the image component alone is 1.78 GB.
            declined.addAll(com.ryxo.ai.install.SetupDefaults.initiallyDeclined(plan));
            seeded = true;
        }
        return plan;
    }

    public void refresh() {
        list.getChildren().clear();
        Label title = new Label(I18n.t("Set up RYXO AI"));
        title.getStyleClass().add("brand");
        Region sub = Paragraph.of(I18n.t("setup.sub", "size", String.valueOf(Math.round(InstallPlan.APP_BYTES / 1_000_000.0))), "dim");
        list.getChildren().addAll(title, sub);

        HBox editions = new HBox(10);
        for (EditionRegistry.Edition e : App.editions.all()) editions.getChildren().add(editionCard(e));
        list.getChildren().add(editions);
        for (EditionRegistry.Edition e : App.editions.all()) {
            InstallPlan ep = InstallPlan.forEdition(e.id, RuntimeCatalog.platformId(), false);
            String pending = ep.pendingGb(e.name);
            if (pending.isEmpty()) continue;
            list.getChildren().add(Paragraph.of(pending, "dim"));
        }

        InstallPlan plan = plan();
        Installer installer = new Installer(plan, AppPaths.root());
        Label componentsTitle = new Label(I18n.t("setup.whatInstalls", "edition", plan.edition()));
        componentsTitle.getStyleClass().add("label");
        list.getChildren().add(componentsTitle);
        for (String component : plan.componentTotals().keySet()) {
            list.getChildren().add(componentCard(plan, installer, component));
        }

        totalLabel.setText(I18n.t("setup.total", "summary", summaryFor(plan)));
        bar.setVisible(busy);
        if (installButton != null) installButton.setDisable(busy);
        if (verifyButton != null) verifyButton.setDisable(busy);
        if (busy) installStateLabel();
    }

    private void installStateLabel() {
        if (progressLabel.getText() == null || progressLabel.getText().isEmpty()) progressLabel.setText(I18n.t("setup.working"));
    }

    /** The total the user is agreeing to, with the optional part shown separately instead of folded in silently. */
    private String summaryFor(InstallPlan plan) {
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

    /** Sizes are shown to two places, in the unit the plan itself uses. */
    private static String gb(long bytes) {
        return String.format("%.2f", bytes / 1_000_000_000.0);
    }

    private Region editionCard(EditionRegistry.Edition e) {
        InstallPlan p = InstallPlan.forEdition(e.id, RuntimeCatalog.platformId(), false);
        boolean active = e.id.equals(editionId);
        // No tagline on the card: the two size lines and the limit text carry the card, and the tagline was the
        // line that pushed the button past the bottom of the window.
        VBox box = new VBox(2);
        box.getStyleClass().add("card");
        box.setPrefWidth(320);
        HBox.setHgrow(box, Priority.ALWAYS);
        Label name = new Label(e.name);
        name.getStyleClass().add("label");
        // Two figures, each saying what it measures: what the components cost to download, and what the edition
        // occupies once they are in place. The second is secondary, and it wraps rather than ending in an ellipsis.
        Label size = new Label(p.totalGb());
        size.getStyleClass().add("label");
        size.setWrapText(true);
        size.setMaxWidth(Double.MAX_VALUE);
        // Authored lines: a wrapped Arabic label lays its own lines out on top of each other inside a card.
        Region disk = Paragraph.of(p.diskGb(), "dim");
        Region detail = Paragraph.of(I18n.or("editions." + e.id + ".limit", e.limit), "dim");
        Button choose = new Button(active ? I18n.t("setup.chosenButton") : I18n.t("setup.choose", "name", e.name));
        choose.setDisable(active || busy);
        choose.setOnAction(ev -> {
            editionId = e.id;
            App.editions.setActive(e.id);
            App.settings.set("edition.active", e.id);
            App.settings.save();
            declined.clear();
            refresh();
        });
        box.getChildren().addAll(name, size, disk);
        box.getChildren().addAll(detail, choose);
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
        String nice = "core".equals(component) ? I18n.t("setup.compCore") : "image-generation".equals(component)
                ? I18n.t("setup.compImages") : "voice-output".equals(component) ? I18n.t("setup.compVoice") : component;
        Label name = new Label(nice + "  " + Util.humanBytes(plan.bytesFor(component)) + "  "
                + I18n.t("size.download") + (optional ? "  " + I18n.t("setup.optional") : ""));
        name.getStyleClass().add("label");
        Label state = new Label(installed == steps.size() ? I18n.t("setup.installed")
                : installed == 0 ? I18n.t("setup.notInstalled")
                : I18n.t("setup.filesInstalled", "done", installed, "total", steps.size()));
        state.getStyleClass().add("dim");
        box.getChildren().addAll(name, state);
        for (InstallPlan.Step s : steps) {
            Label line = new Label("   " + s.label + "  " + s.sizeLabel() + "  " + s.license
                    + (s.available ? "" : "  -  " + I18n.t("setup.notDownloadable")));
            line.getStyleClass().add("dim");
            line.setWrapText(true);
            box.getChildren().add(line);
        }
        if (!available) {
            Label why = new Label("   " + I18n.t("setup.why"));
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
        progressLabel.setText(I18n.t("setup.starting"));
        refresh();
        final Installer installer = new Installer(plan, AppPaths.root());
        final Set<String> declinedNow = new LinkedHashSet<String>(declined);
        Thread t = new Thread(() -> {
            Installer.Result result = installer.run(declinedNow,
                    (file, done, total, speed) -> Platform.runLater(() -> {
                        bar.setProgress(total <= 0 ? 0 : (double) done / total);
                        progressLabel.setText(I18n.t("setup.progress", "file", file, "done", Util.humanBytes(done), "total", Util.humanBytes(total)));
                    }),
                    new Downloader.Control(),
                    (step, phase, fraction) -> Platform.runLater(() -> progressLabel.setText(I18n.t("setup.phase", "step", step.label, "phase", phase))));
            Platform.runLater(() -> {
                busy = false;
                progressLabel.setText(I18n.t(result.ok ? "setup.resultDone" : "setup.resultStopped", "summary", result.summary())
                        + (result.error == null ? "" : "  -  " + result.error));
                com.ryxo.ai.core.Notifications.record(result.ok ? "install" : "install-failed",
                        result.ok ? I18n.t("setup.notifyInstalled", "edition", plan.edition()) : I18n.t("setup.notifyStopped"),
                        result.summary());
                refresh();
            });
        }, "ryxo-install");
        t.setDaemon(true);
        t.start();
    }

    private void startVerify(InstallPlan plan) {
        if (busy) return;
        busy = true;
        progressLabel.setText(I18n.t("setup.verifyRunning"));
        refresh();
        final Installer installer = new Installer(plan, AppPaths.root());
        Thread t = new Thread(() -> {
            final List<String> bad = installer.verifyInstalled();
            Platform.runLater(() -> {
                busy = false;
                progressLabel.setText(bad.isEmpty() ? I18n.t("setup.verifyClean")
                        : I18n.t("setup.verifyBad", "count", bad.size(), "list", String.join(", ", bad)));
                refresh();
            });
        }, "ryxo-verify");
        t.setDaemon(true);
        t.start();
    }
}
