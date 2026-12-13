package com.ryxo.ai.ui;

import com.ryxo.ai.core.AppPaths;
import com.ryxo.ai.core.I18n;
import com.ryxo.ai.link.DesktopLink;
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
import javafx.stage.FileChooser;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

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
                section(I18n.t("settings.appearance")), skins, dark, accents,
                section(I18n.t("settings.language")), language,
                section(I18n.t("settings.desktop")), linkBox(), section(I18n.t("settings.about")), aboutBox());
    }

    /** The skin on screen, read the same way the window reads it, so the highlighted chip is the real one. */
    private static Skins.Skin currentSkin() {
        String id = App.settings.getString("appearance.skin", "");
        if (!id.isEmpty()) return Skins.byId(id);
        String mode = App.settings.getString("appearance.mode", "");
        boolean dark = mode.isEmpty() ? App.settings.getBool("appearance.dark", true) : "dark".equalsIgnoreCase(mode);
        return Skins.forMode(dark);
    }

    private Label section(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("dim");
        return l;
    }

    /**
     * The RYXO Desktop link, shown as what it is: the descriptor the other app wrote, the folders it shares, and the
     * files it has left for us. The descriptor is the primary source, so this works without anyone choosing a folder;
     * the picker is only an override for an unusual install.
     */
    private Region linkBox() {
        VBox v = new VBox(6);
        String chosen = App.settings.getString("link.desktopPath", "");
        DesktopLink.Result r = null;
        try {
            r = DesktopLink.discover(AppPaths.root(), chosen);
        } catch (Exception e) {
            com.ryxo.ai.core.Log.warn("link", "could not read the link: " + e.getMessage());
        }
        Label state = new Label(linkSentence(r));
        state.setWrapText(true);
        // Whether RYXO Desktop can actually reach this app right now, and if not, why not.
        Label bridgeLine = new Label(App.bridge == null
                ? I18n.t("link.bridge.none")
                : App.bridge.listening()
                        ? I18n.t("link.bridge.listening", "port", String.valueOf(com.ryxo.ai.link.BridgeServer.PORT))
                        : App.bridge.problem());
        bridgeLine.setWrapText(true);
        bridgeLine.getStyleClass().add("dim");
        Button search = new Button(I18n.t("link.search"));
        search.getStyleClass().add("button");
        search.setOnAction(e -> {
            DesktopLink.Result found = DesktopLink.search(AppPaths.root(), DesktopLink.appFolder());
            if (found.linked() && found.peer != null) {
                App.settings.set("link.desktopPath", found.peer.descriptor.getParent().toString());
            }
            refresh();
        });
        v.getChildren().addAll(search, state, bridgeLine);

        if (r != null && r.peer != null) {
            Label where = new Label(I18n.t("link.path", "path", r.peer.descriptor.toString()));
            where.getStyleClass().add("dim");
            where.setWrapText(true);
            v.getChildren().add(where);
        }

        if (r != null && r.linked()) {
            final DesktopLink.Peer peer = r.peer;
            List<Path> files = DesktopLink.outboxFiles(peer);
            Label count = new Label(files.isEmpty()
                    ? I18n.t("link.empty")
                    : I18n.t("link.count", "n", String.valueOf(files.size())));
            count.getStyleClass().add("dim");
            v.getChildren().add(count);
            int shown = 0;
            for (Path f : files) {
                if (shown++ >= 5) break;
                Button open = new Button(I18n.t("link.open", "name", f.getFileName().toString()));
                open.getStyleClass().add("button");
                open.setMaxWidth(Double.MAX_VALUE);
                open.setOnAction(e -> {
                    try {
                        App.documents.importFile(f);
                        state.setText(I18n.t("link.opened", "name", f.getFileName().toString()));
                    } catch (Exception ex) {
                        state.setText(I18n.t("link.openFailed", "name", f.getFileName().toString(),
                                "reason", String.valueOf(ex.getMessage())));
                    }
                });
                v.getChildren().add(open);
            }
            Button send = new Button(I18n.t("link.send", "product", productName(peer)));
            send.getStyleClass().add("button");
            send.setOnAction(e -> {
                FileChooser fc = new FileChooser();
                File f = fc.showOpenDialog(scene.getWindow());
                if (f == null) return;
                try {
                    Path landed = DesktopLink.send(peer, f.toPath());
                    state.setText(I18n.t("link.sent", "name", landed.getFileName().toString(),
                            "product", productName(peer)));
                    refresh();
                } catch (Exception ex) {
                    state.setText(I18n.t("link.sendFailed", "reason", String.valueOf(ex.getMessage())));
                }
            });
            v.getChildren().add(send);
        }

        Button choose = new Button(chosen.isEmpty() ? I18n.t("link.chooseFolder") : I18n.t("link.changeFolder"));
        choose.getStyleClass().add("button");
        choose.setDisable(r != null && r.linked());
        choose.setOnAction(e -> {
            DirectoryChooser dc = new DirectoryChooser();
            File f = dc.showDialog(scene.getWindow());
            if (f == null) return;
            App.settings.set("link.desktopPath", f.getAbsolutePath());
            refresh();
        });
        Button forget = new Button(I18n.t("Disconnect"));
        forget.getStyleClass().add("button");
        forget.setDisable(chosen.isEmpty());
        forget.setOnAction(e -> {
            App.settings.set("link.desktopPath", "");
            refresh();
        });
        HBox buttons = new HBox(8, choose, forget);
        buttons.setAlignment(Pos.CENTER_LEFT);
        v.getChildren().add(buttons);
        v.getChildren().add(Paragraph.of(I18n.t("settings.note"), "dim"));

        // Our own descriptor, so the other app can read us the same way we read it.
        try {
            // The edition is passed here too. Without it this write erased the edition App.boot had just recorded,
            // and the file the other app reads said the edition was unknown.
            DesktopLink.writeOwnForEdition(AppPaths.root(), App.VERSION,
                    App.editions == null ? "" : App.editions.activeId());
        } catch (Exception e) {
            com.ryxo.ai.core.Log.warn("link", "could not write our own descriptor: " + e.getMessage());
        }
        return v;
    }

    /** One sentence per state: three different failures, three different sentences, never one generic one. */
    private static String linkSentence(DesktopLink.Result r) {
        if (r == null) return I18n.t("link.notInstalled");
        switch (r.state) {
            case LINKED:
                return I18n.t("link.linked", "name", r.detail);
            case UNREADABLE:
                return I18n.t("link.unreadable", "path", r.detail);
            case TOO_NEW:
                return I18n.t("link.tooNew", "path", r.detail);
            case FOLDER_GONE:
                return I18n.t("link.folderGone", "path", r.detail);
            case NOT_INSTALLED:
            default:
                return I18n.t("link.notInstalled");
        }
    }

    private static String productName(DesktopLink.Peer peer) {
        return peer != null && !peer.product.isEmpty() ? peer.product : DesktopLink.PRODUCT_DESKTOP;
    }

    private Region aboutBox() {
        VBox v = new VBox(4);
        Label version = new Label("RYXO AI " + App.VERSION);
        Label edition = new Label(com.ryxo.ai.core.I18n.t("shell.edition", "name", App.editions.active().name));
        Label maker = new Label(I18n.t("Mohamed.A.F"));
        for (Label l : new Label[]{version, edition, maker}) l.getStyleClass().add("dim");
        Region licence = Paragraph.of(I18n.t("settings.licence"), "dim");
        v.getChildren().addAll(version, edition, maker, licence);
        // Which download this is. The version above is the application's own and never changes between releases.
        String release = com.ryxo.ai.core.PackagedEdition.releaseForThisBuild();
        if (!release.isEmpty()) {
            Label tag = new Label(I18n.t("settings.release", "tag", release));
            tag.getStyleClass().add("dim");
            v.getChildren().add(tag);
        }
        return v;
    }
}
