package com.ryxo.ai.ui;

import com.ryxo.ai.core.I18n;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;

import java.io.File;

/** Settings as a side panel, so the conversation stays where it is while you change something. */
public final class SettingsPanel {

    private final Scene scene;
    private final Runnable onThemeChange;
    private final Runnable onLanguageChange;
    private final VBox box = new VBox(12);

    public SettingsPanel(Scene scene, Runnable onThemeChange, Runnable onLanguageChange) {
        this.scene = scene;
        this.onThemeChange = onThemeChange;
        this.onLanguageChange = onLanguageChange;
    }

    public Region build() {
        box.getStyleClass().add("panel");
        box.setPrefWidth(320);
        box.setPadding(new Insets(14));
        refresh();
        return box;
    }

    public void refresh() {
        box.getChildren().clear();
        Label title = new Label(I18n.t("Settings"));
        title.getStyleClass().add("brand");

        CheckBox dark = new CheckBox(I18n.t("Dark mode"));
        dark.setSelected(App.settings.getBool("appearance.dark", true));
        dark.setOnAction(e -> {
            App.settings.set("appearance.dark", dark.isSelected());
            App.settings.set("appearance.mode", dark.isSelected() ? "dark" : "light");
            onThemeChange.run();
        });

        HBox accents = new HBox(6);
        accents.setAlignment(Pos.CENTER_LEFT);
        String current = Theme.accentHex(App.settings.getString("appearance.accent", Theme.ACCENT_BLUE));
        for (int i = 0; i < Theme.ACCENTS.length; i++) {
            final String hex = Theme.ACCENTS[i];
            Button b = new Button(Theme.ACCENT_NAMES[i]);
            b.setStyle("-fx-background-color:" + hex + ";-fx-text-fill:" + (i == 3 ? "#1a1205" : "white")
                    + ";-fx-background-radius:8;");
            if (hex.equalsIgnoreCase(current)) b.setStyle(b.getStyle() + "-fx-border-color:white;-fx-border-radius:8;");
            b.setOnAction(e -> {
                App.settings.set("appearance.accent", hex);
            App.settings.set("appearance.mode", App.settings.getBool("appearance.dark", true) ? "dark" : "light");
                onThemeChange.run();
                refresh();
            });
            accents.getChildren().add(b);
        }

        ComboBox<String> language = new ComboBox<String>();
        language.getItems().addAll(I18n.AVAILABLE);
        language.setValue(App.settings.getString("language.ui", "ar"));
        language.setOnAction(e -> {
            String lang = language.getValue();
            App.settings.set("language.ui", lang);
            I18n.load(lang);
            // Build the window again, so every label, button and page speaks the new language at once.
            javafx.application.Platform.runLater(onLanguageChange);
        });

        box.getChildren().addAll(title,
                section("Appearance"), dark, accents, section("Language"), language,
                section("RYXO Desktop"), linkBox(), section("About"), aboutBox());
    }

    private Label section(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("dim");
        return l;
    }

    /** Finds the desktop app by itself, remembers the choice, and can be undone at any time. */
    private Region linkBox() {
        VBox v = new VBox(6);
        String saved = App.settings.getString("link.desktopPath", "");
        boolean found = !saved.isEmpty() && new File(saved).exists();
        Label state = new Label(found ? "Linked to " + saved : "RYXO Desktop: not found on this machine");
        state.getStyleClass().add("dim");
        state.setWrapText(true);
        Button choose = new Button(found ? "Change folder" : "Find it");
        choose.getStyleClass().add("button");
        choose.setOnAction(e -> {
            DirectoryChooser dc = new DirectoryChooser();
            File f = dc.showDialog(scene.getWindow());
            if (f == null) return;
            App.settings.set("link.desktopPath", f.getAbsolutePath());
            refresh();
        });
        Button forget = new Button(I18n.t("Disconnect"));
        forget.getStyleClass().add("button");
        forget.setDisable(!found);
        forget.setOnAction(e -> {
            App.settings.set("link.desktopPath", "");
            refresh();
        });
        Label note = new Label("Optional. RYXO AI works on its own; linking only lets the two apps see each "
                + "other's files, and you can disconnect at any time.");
        note.getStyleClass().add("dim");
        note.setWrapText(true);
        v.getChildren().addAll(state, choose, forget, note);
        return v;
    }

    private Region aboutBox() {
        VBox v = new VBox(4);
        Label version = new Label("RYXO AI " + App.VERSION);
        Label edition = new Label(com.ryxo.ai.core.I18n.t("shell.edition", "name", App.editions.active().name));
        Label maker = new Label(I18n.t("Mohamed.A.F"));
        for (Label l : new Label[]{version, edition, maker}) l.getStyleClass().add("dim");
        Label licence = new Label("Runs fully offline. Engines and voices are separate downloads, each with its "
                + "own licence shown before you install it.");
        licence.getStyleClass().add("dim");
        licence.setWrapText(true);
        v.getChildren().addAll(version, edition, maker, licence);
        return v;
    }
}
