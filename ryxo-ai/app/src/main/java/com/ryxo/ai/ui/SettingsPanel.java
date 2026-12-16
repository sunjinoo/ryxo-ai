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
        // A settings column needs room for its own words: at 320 px the labels wrapped onto three lines and the
        // pickers looked squeezed. It also scrolls now, because the list of sections is taller than a window.
        box.setPrefWidth(420);
        box.setMinWidth(360);
        box.setMaxWidth(470);
        box.setSpacing(14);
        box.setPadding(new Insets(18));
        refresh();
        javafx.scene.control.ScrollPane scroll = new javafx.scene.control.ScrollPane(box);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(javafx.scene.control.ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("panel-scroll");
        return scroll;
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
            // The switch still works: it moves to the default skin of the side it lands on, and keeps a skin that
            // already matches, so the two controls never disagree about what is on screen.
            Skins.Skin now = currentSkin();
            if (now.dark != dark.isSelected()) {
                Skins.Skin next = Skins.forMode(dark.isSelected());
                App.settings.set("appearance.skin", next.id);
                App.settings.set("appearance.accent", "");
            }
            onThemeChange.run();
            refresh();
        });

        // Five names in a row were cut to "Day...", "Midn...", "Obsi..." in the settings column, so each skin gets
        // its own line and its name in full.
        javafx.scene.layout.VBox skins = new javafx.scene.layout.VBox(4);
        Skins.Skin chosen = currentSkin();
        for (Skins.Skin k : Skins.ALL) {
            Button b = new Button(I18n.or("skin." + k.id, k.name));
            b.setMaxWidth(Double.MAX_VALUE);
            b.setAlignment(Pos.CENTER_LEFT);
            b.setStyle("-fx-background-color:" + k.card + ";-fx-text-fill:" + k.text + ";-fx-border-color:"
                    + (k.id.equals(chosen.id) ? k.accent : k.line) + ";-fx-border-radius:8;-fx-background-radius:8;");
            b.setOnAction(e -> {
                App.settings.set("appearance.skin", k.id);
                App.settings.set("appearance.dark", k.dark);
                App.settings.set("appearance.mode", k.dark ? "dark" : "light");
                // A skin carries its own accent; an older accent choice would otherwise repaint over it.
                App.settings.set("appearance.accent", "");
                onThemeChange.run();
                refresh();
            });
            skins.getChildren().add(b);
        }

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

        ComboBox<String> density = new ComboBox<String>();
        density.getItems().addAll(Appearance.DENSITIES);
        density.setValue(Appearance.density(App.settings));
        density.setOnAction(e -> {
            App.settings.set("appearance.density", density.getValue());
            onThemeChange.run();
        });

        ComboBox<String> motion = new ComboBox<String>();
        motion.getItems().addAll(Appearance.ANIMATIONS);
        motion.setValue(Appearance.animations(App.settings));
        motion.setOnAction(e -> {
            App.settings.set("appearance.animations", motion.getValue());
            App.settings.set("appearance.reducedMotion", "off".equals(motion.getValue()));
            onThemeChange.run();
        });

        javafx.scene.control.Slider textSize = new javafx.scene.control.Slider(0.8, 1.4, Appearance.fontScale(App.settings));
        textSize.setShowTickLabels(true);
        textSize.setMajorTickUnit(0.2);
        textSize.setBlockIncrement(0.1);
        textSize.setOnMouseReleased(e -> {
            App.settings.set("appearance.fontScale", Math.round(textSize.getValue() * 100) / 100.0);
            onThemeChange.run();
        });

        Button chooseBackground = new Button(I18n.or("appearance.background.choose", "Choose a background image"));
        chooseBackground.setOnAction(e -> {
            javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
            fc.setTitle(I18n.or("appearance.background.choose", "Choose a background image"));
            fc.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("Images",
                    "*.png", "*.jpg", "*.jpeg", "*.gif", "*.bmp"));
            java.io.File f = fc.showOpenDialog(scene.getWindow());
            if (f != null) {
                App.settings.set("appearance.background", f.getAbsolutePath());
                onThemeChange.run();
                refresh();
            }
        });
        Button clearBackground = new Button(I18n.or("appearance.background.clear", "Use the skin background"));
        clearBackground.setOnAction(e -> {
            App.settings.set("appearance.background", "");
            onThemeChange.run();
            refresh();
        });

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

        Button transcribeFile = new Button(I18n.or("voice.transcribeFile", "Transcribe an audio file"));
        Label transcribeResult = new Label();
        transcribeResult.setWrapText(true);
        transcribeResult.getStyleClass().add("dim");
        transcribeFile.setOnAction(e -> {
            javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
            fc.setTitle(I18n.or("voice.transcribeFile", "Transcribe an audio file"));
            fc.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("Audio",
                    "*.wav", "*.mp3", "*.m4a", "*.ogg", "*.flac", "*.aac"));
            java.io.File f = fc.showOpenDialog(scene.getWindow());
            if (f == null) return;
            transcribeResult.setText(I18n.or("voice.transcribing", "Transcribing, this can take a while on a long file"));
            final java.nio.file.Path file = f.toPath();
            final String spokenLanguage = App.settings.getString("language.stt", "auto");
            Thread worker = new Thread(() -> {
                com.ryxo.ai.voice.RecognitionEngine engine = com.ryxo.ai.voice.RecognitionEngine.detect(
                        com.ryxo.ai.core.AppPaths.runtimes(), com.ryxo.ai.core.AppPaths.models());
                final com.ryxo.ai.voice.AudioFileTranscriber.Result r =
                        com.ryxo.ai.voice.AudioFileTranscriber.transcribe(file, spokenLanguage, engine);
                javafx.application.Platform.runLater(() -> transcribeResult.setText(r.summary()));
            }, "transcribe-file");
            worker.setDaemon(true);
            worker.start();
        });

        // Everything that takes an input fills the column, so no control is a stub floating in the middle.
        for (javafx.scene.Node child : box.getChildren()) {
            if (child instanceof javafx.scene.control.Button) {
                javafx.scene.control.Button b = (javafx.scene.control.Button) child;
                b.setMaxWidth(Double.MAX_VALUE);
                b.setAlignment(Pos.CENTER_LEFT);
            } else if (child instanceof javafx.scene.control.ComboBox || child instanceof javafx.scene.control.Slider
                    || child instanceof javafx.scene.control.TextField || child instanceof javafx.scene.control.TextArea) {
                ((Region) child).setMaxWidth(Double.MAX_VALUE);
            }
        }
        box.getChildren().addAll(title,
                section(I18n.t("settings.appearance")), skins, dark, accents,
                section(I18n.or("appearance.more", "Density, motion and text size")), density, motion, textSize,
                chooseBackground, clearBackground,
                section(I18n.or("voice.title", "Voice")), transcribeFile, transcribeResult,
                section(I18n.t("settings.language")), language,
                section(I18n.t("settings.desktop")), linkBox(), section(I18n.or("personal.title", "Personalisation")), personalBox(), section(I18n.t("settings.about")), aboutBox());
    }

    /** The skin on screen, read the same way the window reads it, so the highlighted chip is the real one. */
    private static Skins.Skin currentSkin() {
        String id = App.settings.getString("appearance.skin", "");
        if (!id.isEmpty()) return Skins.byId(id);
        String mode = App.settings.getString("appearance.mode", "");
        boolean dark = mode.isEmpty() ? App.settings.getBool("appearance.dark", true) : "dark".equalsIgnoreCase(mode);
        return Skins.forMode(dark);
    }

    /** N-007: personalisation the user can see and switch off. Every control writes a setting and takes effect at once. */
    private javafx.scene.layout.VBox personalBox() {
        javafx.scene.layout.VBox v = new javafx.scene.layout.VBox(6);

        CheckBox on = new CheckBox(I18n.or("personal.enabled", "Personalisation"));
        on.setSelected(App.settings.getBool("personal.enabled", true));

        ComboBox<String> style = new ComboBox<String>();
        style.getItems().addAll(com.ryxo.ai.chat.Personalisation.STYLES);
        style.setValue(com.ryxo.ai.chat.Personalisation.style(App.settings));

        ComboBox<String> lang = new ComboBox<String>();
        lang.getItems().addAll(com.ryxo.ai.chat.Personalisation.LANGUAGES);
        lang.setValue(com.ryxo.ai.chat.Personalisation.language(App.settings));

        javafx.scene.control.TextArea instructions = new javafx.scene.control.TextArea(
                com.ryxo.ai.chat.Personalisation.instructions(App.settings));
        instructions.setPrefRowCount(3);
        instructions.setWrapText(true);
        instructions.setPromptText(I18n.or("personal.instructions.hint",
                "Standing instructions in your own words. They are sent with every message."));

        CheckBox useContext = new CheckBox(I18n.or("personal.useContext",
                "Use local context: memory, earlier conversations, approved sources"));
        useContext.setSelected(App.settings.getBool("personal.useContext", true));

        Label preview = new Label();
        preview.setWrapText(true);
        preview.getStyleClass().add("dim");

        Runnable save = () -> {
            App.settings.set("personal.enabled", on.isSelected());
            App.settings.set("personal.style", style.getValue());
            App.settings.set("personal.language", lang.getValue());
            App.settings.set("personal.useContext", useContext.isSelected());
            com.ryxo.ai.chat.Personalisation.apply(App.settings);
            preview.setText(com.ryxo.ai.chat.Personalisation.describe(App.settings));
            style.setDisable(!on.isSelected());
            lang.setDisable(!on.isSelected());
            instructions.setDisable(!on.isSelected());
        };
        on.setOnAction(e -> save.run());
        style.setOnAction(e -> save.run());
        lang.setOnAction(e -> save.run());
        useContext.setOnAction(e -> save.run());
        // The instructions are written when the field is left, not on every keystroke.
        instructions.focusedProperty().addListener((o, was, now) -> {
            if (!now) {
                App.settings.set("personal.instructions", instructions.getText());
                com.ryxo.ai.chat.Personalisation.apply(App.settings);
                preview.setText(com.ryxo.ai.chat.Personalisation.describe(App.settings));
            }
        });

        preview.setText(com.ryxo.ai.chat.Personalisation.describe(App.settings));
        style.setDisable(!on.isSelected());
        lang.setDisable(!on.isSelected());
        instructions.setDisable(!on.isSelected());

        v.getChildren().addAll(on, style, lang, instructions, useContext, preview);
        return v;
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
        Label state = new Label(found ? I18n.t("settings.linked", "path", saved) : I18n.t("settings.notFound"));
        state.getStyleClass().add("dim");
        state.setWrapText(true);
        Button choose = new Button(found ? I18n.t("settings.changeFolder") : I18n.t("Find it"));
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
        Region note = Paragraph.of(I18n.t("settings.note"), "dim");
        v.getChildren().addAll(state, choose, forget, note);
        return v;
    }

    private Region aboutBox() {
        VBox v = new VBox(4);
        Label version = new Label("RYXO AI " + App.VERSION);
        Label edition = new Label(com.ryxo.ai.core.I18n.t("shell.edition", "name", App.editions.active().name));
        Label maker = new Label(I18n.t("Mohamed.A.F"));
        for (Label l : new Label[]{version, edition, maker}) l.getStyleClass().add("dim");
        Region licence = Paragraph.of(I18n.t("settings.licence"), "dim");
        v.getChildren().addAll(version, edition, maker, licence);
        return v;
    }
}
