package com.ryxo.ai.ui;

import com.ryxo.ai.core.AppPaths;
import com.ryxo.ai.core.I18n;
import com.ryxo.ai.notes.NoteStore;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * N-004: the notes page. A list of notes on the left, the open note on the right: title, tags, sections, and the
 * buttons that save it, export it as Markdown, or delete it.
 *
 * <p>Nothing is kept only on screen: Save writes the note to the disk, and the list is read back from the store, so
 * what the page shows is what is actually stored.
 */
public final class NotesPage implements Page {

    private final NoteStore store = new NoteStore(AppPaths.root().resolve("notes"));
    private final VBox root = new VBox(10);
    private final ListView<NoteStore.Note> list = new ListView<NoteStore.Note>();
    private final TextField search = new TextField();
    private final TextField title = new TextField();
    private final TextField tags = new TextField();
    private final VBox sections = new VBox(6);
    private final Label status = new Label();

    private NoteStore.Note open;

    public Region build() {
        root.setPadding(new Insets(16));
        root.getStyleClass().add("page");

        Label heading = new Label(I18n.or("notes.title", "Notes"));
        heading.getStyleClass().add("brand");

        search.setPromptText(I18n.or("notes.search", "Search titles, text and tags"));
        search.textProperty().addListener((o, was, now) -> reload());

        Button create = new Button(I18n.or("notes.new", "New note"));
        create.getStyleClass().add("primary-button");
        create.setOnAction(e -> {
            try {
                NoteStore.Note n = store.create(I18n.or("notes.untitled", "Untitled note"));
                reload();
                select(n.id);
            } catch (Exception ex) {
                status.setText(String.valueOf(ex.getMessage()));
            }
        });

        list.setPrefWidth(240);
        list.getSelectionModel().selectedItemProperty().addListener((o, was, now) -> {
            if (now != null) openNote(now);
        });

        VBox left = new VBox(8, search, create, list);
        VBox.setVgrow(list, Priority.ALWAYS);

        title.setPromptText(I18n.or("notes.noteTitle", "Title"));
        tags.setPromptText(I18n.or("notes.tags", "Tags, separated by commas"));
        sections.setPadding(new Insets(4, 0, 4, 0));

        Button addSection = new Button(I18n.or("notes.addSection", "Add a section"));
        addSection.getStyleClass().add("ghost-button");
        addSection.setOnAction(e -> addSectionRow("", ""));

        Button save = new Button(I18n.or("notes.save", "Save"));
        save.getStyleClass().add("primary-button");
        save.setOnAction(e -> saveOpen());

        Button export = new Button(I18n.or("notes.export", "Export as Markdown"));
        export.getStyleClass().add("ghost-button");
        export.setOnAction(e -> exportOpen());

        Button delete = new Button(I18n.or("notes.delete", "Delete"));
        delete.getStyleClass().add("ghost-button");
        delete.setOnAction(e -> deleteOpen());

        status.getStyleClass().add("dim");
        status.setWrapText(true);

        HBox actions = new HBox(8, addSection, save, export, delete);
        VBox right = new VBox(8, title, tags, sections, actions, status);
        VBox.setVgrow(sections, Priority.ALWAYS);
        HBox.setHgrow(right, Priority.ALWAYS);

        HBox body = new HBox(14, left, right);
        VBox.setVgrow(body, Priority.ALWAYS);
        root.getChildren().addAll(heading, body);
        reload();
        // Open the most recently changed note, so the page is never a list next to an empty half.
        if (!list.getItems().isEmpty()) list.getSelectionModel().selectFirst();
        return root;
    }

    public void refresh() {
        reload();
    }

    /** Reads the notes back from the store, honouring the search field. */
    private void reload() {
        try {
            List<NoteStore.Note> found = store.search(search.getText());
            String keep = open == null ? null : open.id;
            list.setItems(FXCollections.observableArrayList(found));
            if (keep != null) select(keep);
        } catch (Exception e) {
            status.setText(String.valueOf(e.getMessage()));
        }
    }

    private void select(String id) {
        for (NoteStore.Note n : list.getItems()) {
            if (n.id.equals(id)) {
                list.getSelectionModel().select(n);
                return;
            }
        }
    }

    private void openNote(NoteStore.Note n) {
        open = n;
        title.setText(n.title);
        tags.setText(String.join(", ", n.tags));
        sections.getChildren().clear();
        for (NoteStore.Section s : n.sections) addSectionRow(s.heading, s.body);
        status.setText("");
    }

    private void addSectionRow(String headingText, String bodyText) {
        TextField heading = new TextField(headingText);
        heading.setPromptText(I18n.or("notes.sectionHeading", "Section heading"));
        TextArea body = new TextArea(bodyText);
        body.setWrapText(true);
        body.setPrefRowCount(4);
        VBox row = new VBox(4, heading, body);
        row.setUserData(new Object[]{heading, body});
        sections.getChildren().add(row);
    }

    private void saveOpen() {
        if (open == null) return;
        try {
            open.title = title.getText();
            open.tags.clear();
            for (String t : tags.getText().split(",")) {
                String v = t.trim();
                if (!v.isEmpty()) open.tags.add(v);
            }
            open.sections.clear();
            for (javafx.scene.Node n : sections.getChildren()) {
                Object[] parts = (Object[]) n.getUserData();
                TextField heading = (TextField) parts[0];
                TextArea body = (TextArea) parts[1];
                open.sections.add(new NoteStore.Section(heading.getText(), body.getText()));
            }
            store.save(open);
            status.setText(I18n.or("notes.saved", "Saved"));
            reload();
        } catch (Exception e) {
            status.setText(String.valueOf(e.getMessage()));
        }
    }

    private void exportOpen() {
        if (open == null) return;
        try {
            Path out = store.export(open, AppPaths.exports());
            status.setText(I18n.or("notes.exported", "Written to ") + out);
        } catch (Exception e) {
            status.setText(String.valueOf(e.getMessage()));
        }
    }

    private void deleteOpen() {
        if (open == null) return;
        try {
            store.delete(open.id);
            open = null;
            title.clear();
            tags.clear();
            sections.getChildren().clear();
            status.setText(I18n.or("notes.deleted", "Deleted"));
            reload();
        } catch (Exception e) {
            status.setText(String.valueOf(e.getMessage()));
        }
    }
}
