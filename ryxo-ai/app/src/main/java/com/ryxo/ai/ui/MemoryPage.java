package com.ryxo.ai.ui;

import com.ryxo.ai.core.I18n;
import com.ryxo.ai.memory.MemoryStore;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * What Lisa remembers. One store for the whole app, so it travels between conversations, and every entry can be
 * read, edited or deleted here. Conversation transcripts stay separate and are not kept in this list.
 */
public final class MemoryPage implements Page {

    private final VBox list = new VBox(8);

    public Region build() {
        list.setPadding(new Insets(16));
        ScrollPane scroll = new ScrollPane(list);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background:transparent;-fx-background-color:transparent;");
        refresh();
        return scroll;
    }

    public void refresh() {
        list.getChildren().clear();
        Label title = new Label(I18n.t("Memory"));
        title.getStyleClass().add("brand");
        Region sub = Paragraph.of(I18n.t("mem.sub"), "dim");
        list.getChildren().addAll(title, sub, addRow());

        java.util.List<MemoryStore.Item> items = App.memory.all();
        if (items.isEmpty()) {
            Label none = new Label(I18n.t("Nothing remembered yet."));
            none.getStyleClass().add("dim");
            list.getChildren().add(none);
        }
        for (MemoryStore.Item item : items) list.getChildren().add(row(item));

        Button clear = new Button(I18n.t("Delete everything"));
        clear.getStyleClass().add("button");
        clear.setDisable(items.isEmpty());
        clear.setOnAction(e -> {
            javafx.scene.control.Alert ask = new javafx.scene.control.Alert(
                    javafx.scene.control.Alert.AlertType.CONFIRMATION,
                    I18n.t("mem.confirmBody", "count", App.memory.all().size()),
                    javafx.scene.control.ButtonType.CANCEL, javafx.scene.control.ButtonType.OK);
            ask.setHeaderText(I18n.t("Delete all memory"));
            ask.showAndWait().ifPresent(b -> {
                if (b == javafx.scene.control.ButtonType.OK) {
                    App.memory.clear();
                    refresh();
                }
            });
        });
        list.getChildren().add(clear);
    }

    private Region addRow() {
        TextField text = Bidi.apply(new TextField(), "Something Lisa should remember");
        text.setPromptText(I18n.t("Something Lisa should remember"));
        ComboBox<String> category = new ComboBox<String>();
        category.setAccessibleText(I18n.t("memory.category"));
        for (String c : MemoryStore.CATEGORIES) category.getItems().add(catLabel(c));
        category.setValue(catLabel(MemoryStore.FACT));
        Button add = new Button(I18n.t("Remember"));
        add.getStyleClass().add("primary");
        add.setOnAction(e -> {
            String value = text.getText();
            if (value == null || value.trim().isEmpty()) return;
            App.memory.add(value.trim(), storedCategory(category.getValue()), "added by hand");
            refresh();
        });
        // One action, so the three parts sit together on the page's starting side: field, then the selector, then the
        // button, with the empty space at the far end. The row hugs its content instead of stretching, and the field
        // has a width it can shrink from when the window narrows.
        text.setPrefWidth(420);
        text.setMaxWidth(420);
        HBox row = new HBox(8, text, category, add);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMaxWidth(Region.USE_PREF_SIZE);
        return row;
    }

    /** The stored category stays canonical; the screen shows it in the interface language. */
    private static String catLabel(String stored) {
        if (MemoryStore.PREFERENCE.equals(stored)) return I18n.t("mem.catPreference");
        if (MemoryStore.PROJECT.equals(stored)) return I18n.t("mem.catProject");
        if (MemoryStore.FACT.equals(stored)) return I18n.t("mem.catFact");
        return stored;
    }

    private static String storedCategory(String shown) {
        for (String c : MemoryStore.CATEGORIES) if (catLabel(c).equals(shown)) return c;
        return MemoryStore.FACT;
    }

    /** Says where an entry came from in words; internal ids stay out of the interface. */
    private static String sourceLabel(String source) {
        if (source == null || source.isEmpty()) return com.ryxo.ai.chat.Persona.t("byline");
        if (source.startsWith("added by hand")) return I18n.t("mem.byHand");
        return I18n.t("mem.fromChat");
    }

    /** Shows a date the way a person reads it, not the raw stored timestamp. */
    private static String prettyDate(String iso) {
        if (iso == null || iso.isEmpty()) return "";
        String s = iso.replace('T', ' ');
        int dot = s.indexOf('.');
        if (dot > 0) s = s.substring(0, dot);
        return s.length() > 16 ? s.substring(0, 16) : s;
    }

    private Region row(MemoryStore.Item item) {
        TextField text = Bidi.apply(new TextField(item.text), item.text);
        ComboBox<String> category = new ComboBox<String>();
        category.setAccessibleText(I18n.t("memory.category"));
        for (String c : MemoryStore.CATEGORIES) category.getItems().add(catLabel(c));
        category.setValue(catLabel(item.category));
        Button save = new Button(I18n.t("Save"));
        save.getStyleClass().add("button");
        save.setOnAction(e -> {
            App.memory.update(item.id, text.getText().trim(), storedCategory(category.getValue()));
            refresh();
        });
        Button delete = new Button(I18n.t("Delete"));
        delete.getStyleClass().add("button");
        delete.setOnAction(e -> {
            App.memory.delete(item.id);
            refresh();
        });
        Label meta = new Label(prettyDate(item.created) + "  |  " + sourceLabel(item.source));
        meta.getStyleClass().add("dim");
        VBox box = new VBox(6, new HBox(8, text, category, save, delete), meta);
        box.getStyleClass().add("card");
        HBox.setHgrow(text, Priority.ALWAYS);
        return box;
    }
}
