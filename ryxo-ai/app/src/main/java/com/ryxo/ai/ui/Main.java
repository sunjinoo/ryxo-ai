package com.ryxo.ai.ui;

import com.ryxo.ai.chat.Conversation;
import com.ryxo.ai.chat.Message;
import com.ryxo.ai.core.I18n;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.NodeOrientation;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.MenuButton;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.TextArea;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.util.ArrayList;
import java.util.List;

/** Main window: conversations on the left, the chat with Lisa in the middle, machine state along the bottom. */
public final class Main extends Application {

    private final VBox transcript = new VBox(10);

    { transcript.setPadding(new Insets(14)); }
    private final ListView<Conversation> conversationList = new ListView<Conversation>();
    /** True while the list is showing the archive instead of the live conversations. */
    private boolean showingArchived = false;
    private Button archiveToggle;
    private Conversation current;
    private Label status;
    private BorderPane root;
    private Region chatNode;
    private Region modelsNode;
    private Page modelsPage;
    private Page memoryPage;
    private Page voicePage;
    private Page setupPage;
    private Region setupNode;
    private Region wizardNode;
    private Page documentsPage;
    private Page knowledgePage;
    private Page workflowsPage;
    private Page extensionsPage;
    private Page imagesPage;
    private Page permissionsPage;
    private Page notificationsPage;
    private Region notificationsNode;
    private Label editionBadge;
    private Page codingPage;
    private Region codingNode;
    private boolean installMode;
    private Label statusEdition;
    private Region imagesNode;
    private Region permissionsNode;
    private Region documentsNode;
    private Region knowledgeNode;
    private Region workflowsNode;
    private Region extensionsNode;
    private Region voiceNode;
    private Region memoryNode;
    private Scene scene;
    private Stage stage;
    private TextArea input;
    private Region sidebarNode;
    private SettingsPanel settingsPanel;
    private Region settingsNode;
    private boolean settingsOpen;

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        // A window that never appears used to leave nothing behind: launched through javaw there is no console to
        // print to, so a start-up failure looked like a program that simply did nothing. The failure is written to a
        // file beside the log now, and the stage it died in is the last line of the log.
        try {
            startUi(stage);
        } catch (Throwable t) {
            com.ryxo.ai.core.Log.error("startup", "start-up failed in " + t.getClass().getName() + ": " + t.getMessage(), t);
            writeStartupFailure(t);
            throw t;
        }
    }

    /** Writes why the window never opened, where a person can find it without a console. */
    private static void writeStartupFailure(Throwable t) {
        try {
            java.io.StringWriter sw = new java.io.StringWriter();
            t.printStackTrace(new java.io.PrintWriter(sw));
            java.nio.file.Path dir;
            try {
                dir = com.ryxo.ai.core.AppPaths.logs();
            } catch (Throwable ignored) {
                dir = java.nio.file.Paths.get(System.getProperty("user.home", "."), "RYXO AI");
            }
            java.nio.file.Files.createDirectories(dir);
            java.nio.file.Files.write(dir.resolve("startup-failure.txt"),
                    (java.time.LocalDateTime.now() + System.lineSeparator() + sw).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
            // Nothing else can be done here: the application is already not starting.
        }
    }

    private void startUi(Stage stage) {
        // "--install" is the installer entry point: the setup wizard opens whatever state the profile is in, so a
        // second run of the installer is a real re-install and not a silent no-op.
        installMode = getParameters().getRaw().contains("--install");
        long t0 = System.currentTimeMillis();
        com.ryxo.ai.core.Log.info("startup", "stage: boot");
        App.boot(getParameters().getRaw().toArray(new String[0]));
        com.ryxo.ai.core.Log.info("startup", "boot took " + (System.currentTimeMillis() - t0) + " ms");
        I18n.load(App.settings.getString("language.ui", "ar"));

        t0 = System.currentTimeMillis();
        com.ryxo.ai.core.Log.info("startup", "stage: buildUi");
        buildUi();
        com.ryxo.ai.core.Log.info("startup", "buildUi took " + (System.currentTimeMillis() - t0) + " ms");
        App.settings.addListener(() -> javafx.application.Platform.runLater(this::refreshEditionChrome));

        followModelState();
        refreshShellStatus();
        scene = new Scene(root, 1180, 760);
        Theme.apply(scene, skin(), accent());
        settingsPanel = new SettingsPanel(scene, this::applyTheme, this::rebuildUi);
        commands = new com.ryxo.ai.tools.CommandRunner(App.settings, App.memory, App.voice,
                App.editions, () -> com.ryxo.ai.core.AiStatus.of(App.engines, App.modelManager));
        settingsNode = settingsPanel.build();
        // The settings column is taller than the window once the link section lists files. As a plain column it was
        // laid out past the bottom edge, where the files the other app left could not be reached or clicked.
        ScrollPane settingsScroll = new ScrollPane(settingsNode);
        settingsScroll.setFitToWidth(true);
        settingsScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        settingsScroll.setStyle("-fx-background:transparent;-fx-background-color:transparent;");
        settingsNode = settingsScroll;
        stage.setTitle(installMode ? I18n.t("shell.installerTitle") : "RYXO AI - " + editionLabel());
        stage.setScene(scene);
        // The smallest size the window allows is the size at which the whole sidebar still fits: thirteen nav items,
        // the new conversation button, the conversation list and the status line. Below that a person could scroll to
        // the last item but would not see it, and a test looking for it would report it outside the window.
        stage.setMinWidth(980);
        stage.setMinHeight(700);
        long showStart = System.currentTimeMillis();
        stage.show();
        com.ryxo.ai.core.Log.info("startup", "stage: window shown, show took "
                + (System.currentTimeMillis() - showStart) + " ms");
        boolean firstRun = installMode
                || (!App.settings.getBool("firstRun.done", false) && App.modelManager.installedBytes() == 0);
        if (firstRun) {
            root.setCenter(wizardNode);
        } else {
            show(App.settings.getString("ui.page", "chat"));
        }
        if (App.settings.getBool("ui.settingsOpen", false)) toggleSettings();

        List<Conversation> all = App.conversations.list(false);
        open(all.isEmpty() ? App.chat.newConversation() : all.get(0));
        refreshList();
        App.engines.prepareAsync(
                () -> Platform.runLater(() -> {
                    // The bar says the state in a few words. The engine's own description carries a path and a
                    // version and used to run off the end of the bar, so it goes to the log where it can be read.
                    status.setText(com.ryxo.ai.chat.Persona.t("readyShort"));
                    com.ryxo.ai.core.Log.info("engine", App.engines.describe());
                }),
                err -> Platform.runLater(() -> {
                    status.setText(err != null && err.toLowerCase().contains("no model is active")
                            ? I18n.t("engine.noModel") : err);
                    // "No model is active" is the normal state before anything is installed, not a failure worth a
                    // notification; only a real start-up failure is recorded.
                    if (err != null && !err.toLowerCase().contains("no model is active")) {
                        com.ryxo.ai.core.Notifications.record("engine", "The engine could not start", err);
                    }
                }));
    }

    /** Everything the window is made of, so it can be built again when the language changes. */
    private void buildUi() {
        if (root == null) root = new BorderPane();
        chatNode = chatArea();
        modelsPage = Pages.create("com.ryxo.ai.ui.ModelsPage");
        modelsNode = Pages.node(modelsPage);
        memoryPage = Pages.create("com.ryxo.ai.ui.MemoryPage");
        memoryNode = Pages.node(memoryPage);
        voicePage = Pages.create("com.ryxo.ai.ui.VoicePage");
        voiceNode = Pages.node(voicePage);
        setupPage = Pages.create("com.ryxo.ai.ui.SetupPage");
        setupNode = Pages.node(setupPage);
        documentsPage = Pages.create("com.ryxo.ai.ui.DocumentsPage");
        documentsNode = Pages.node(documentsPage);
        knowledgePage = Pages.create("com.ryxo.ai.ui.KnowledgePage");
        knowledgeNode = Pages.node(knowledgePage);
        codingPage = Pages.create("com.ryxo.ai.ui.CodingPage");
        codingNode = Pages.node(codingPage);
        workflowsPage = Pages.create("com.ryxo.ai.ui.WorkflowsPage");
        workflowsNode = Pages.node(workflowsPage);
        extensionsPage = Pages.create("com.ryxo.ai.ui.ExtensionsPage");
        extensionsNode = Pages.node(extensionsPage);
        imagesPage = Pages.create("com.ryxo.ai.ui.ImagesPage");
        imagesNode = Pages.node(imagesPage);
        permissionsPage = Pages.create("com.ryxo.ai.ui.PermissionsPage");
        permissionsNode = Pages.node(permissionsPage);
        notificationsPage = Pages.create("com.ryxo.ai.ui.NotificationsPage");
        notificationsNode = Pages.node(notificationsPage);
        wizardNode = new Wizard().build(() -> {
            // The wizard has just installed the edition: pick the engine up and start it, so the user lands in a
            // working chat rather than a window that says no model is active.
            App.modelManager.autoSelectIfNone("lite".equals(App.editions.activeId()) ? "compact" : "large");
            show("chat");
            App.engines.prepareAsync(
                    () -> Platform.runLater(() -> {
                    // The bar says the state in a few words. The engine's own description carries a path and a
                    // version and used to run off the end of the bar, so it goes to the log where it can be read.
                    status.setText(com.ryxo.ai.chat.Persona.t("readyShort"));
                    com.ryxo.ai.core.Log.info("engine", App.engines.describe());
                }),
                    err -> Platform.runLater(() -> {
                    status.setText(err != null && err.toLowerCase().contains("no model is active")
                            ? I18n.t("engine.noModel") : err);
                    // "No model is active" is the normal state before anything is installed, not a failure worth a
                    // notification; only a real start-up failure is recorded.
                    if (err != null && !err.toLowerCase().contains("no model is active")) {
                        com.ryxo.ai.core.Notifications.record("engine", "The engine could not start", err);
                    }
                }));
        });
        root.setLeft(sidebar());
        root.setCenter(chatNode);
        root.setBottom(statusBar());
        installDragAndDrop(root);
        if (I18n.isRtl()) root.setNodeOrientation(NodeOrientation.RIGHT_TO_LEFT);
    }

    /** The catalogue changed: build the window again so no label keeps the old language. */
    /**
     * A new language means a new window. Rebuilding the parts in place left the conversation list without a width,
     * so the app opens itself again instead: same command, same data folder, new language.
     */
    private void rebuildUi() {
        String javaBin = ProcessHandle.current().info().command().orElse(null);
        java.util.List<String> args = ProcessHandle.current().info().arguments()
                .map(a -> java.util.Arrays.asList(a)).orElse(null);
        if (javaBin != null && args != null) {
            java.util.List<String> command = new java.util.ArrayList<String>();
            command.add(javaBin);
            command.addAll(args);
            try {
                new ProcessBuilder(command).inheritIO().start();
                javafx.application.Platform.exit();
                return;
            } catch (Exception e) {
                com.ryxo.ai.core.Log.warn("ui", "could not reopen the window: " + e.getMessage());
            }
        }
        if (status != null) status.setText(I18n.t("settings.restartNeeded"));
    }

    private Region sidebar() {
        VBox side = new VBox(8);
        side.getStyleClass().add("sidebar");
        side.setPrefWidth(260);

        Label brand = new Label("RYXO AI");
        brand.getStyleClass().add("brand");
        editionBadge = new Label(editionLabel());
        Label edition = editionBadge;
        if (editionBadge != null) editionBadge.setTooltip(new javafx.scene.control.Tooltip(identityNote()));
        edition.getStyleClass().add("dim");

        Button fresh = new Button("+ " + I18n.t("shell.newConversation"));
        fresh.getStyleClass().add("primary");
        fresh.setMaxWidth(Double.MAX_VALUE);
        fresh.setOnAction(e -> {
            Conversation c = App.chat.newConversation();
            refreshList();
            open(c);
        });

        archiveToggle = new Button();
        archiveToggle.getStyleClass().add("nav");
        archiveToggle.setMaxWidth(Double.MAX_VALUE);
        archiveToggle.setOnAction(e -> { showingArchived = !showingArchived; refreshList(); });
        archiveToggle.setVisible(false);
        archiveToggle.setManaged(false);

        conversationList.setCellFactory(v -> new ListCell<Conversation>() {
            @Override protected void updateItem(Conversation c, boolean empty) {
                super.updateItem(c, empty);
                setContextMenu(null);
                if (empty || c == null) { setText(null); setGraphic(null); return; }
                Label name = new Label(rowTitle(c));
                // A long name, or a name with a folder tag after it, used to push the row's own menu button out of the
                // sidebar. The label now gives up width first, so the button is always there, and a name too long for
                // the column wraps onto a second line instead of ending in an ellipsis: a conversation is told apart by
                // its name, not by its first few words.
                name.setMinWidth(0);
                name.setMaxWidth(Double.MAX_VALUE);
                name.setWrapText(true);
                Bidi.apply(name, rowTitle(c));
                HBox.setHgrow(name, Priority.ALWAYS);
                // The glyph is a label, and the row itself answers the click. A button here took the click and then
                // never ran its action, so the button was there to look at and did nothing when it was pressed.
                // A menu button, so JavaFX opens the menu itself on the press, the same way it opens the right-click
                // menu. Calling show() from a handler put the menu up and took it down again in the same moment.
                MenuButton more = new MenuButton("\u22EF");
                more.getStyleClass().add("convmenu");
                more.setMinWidth(Region.USE_PREF_SIZE);
                more.getItems().setAll(rowMenu(c));
                // The folder tag is its own label so it keeps its place: the name gives up width first, the tag
                // never does, and the menu button stays where it can be clicked.
                String folder = rowFolder(c);
                HBox row;
                if (folder.isEmpty()) {
                    row = new HBox(4, name, more);
                } else {
                    // The folder goes under the name, not beside it: in a column this narrow a tag on the same line
                    // cut the name down to "Store listing c...". The name keeps the full width and the tag sits
                    // below it, where a long name cannot squeeze it out either.
                    Label tag = new Label(folder);
                    tag.getStyleClass().addAll("dim", "convtagn");
                    tag.setMinWidth(Region.USE_PREF_SIZE);
                    Bidi.apply(tag, folder);
                    VBox lines = new VBox(1, name, tag);
                    lines.setMinWidth(0);
                    HBox.setHgrow(lines, Priority.ALWAYS);
                    row = new HBox(4, lines, more);
                }
                row.setAlignment(Pos.CENTER_LEFT);
                // The row is tied to the width of the cell. Without this the row grew to fit the longest name and the
                // menu button was pushed past the edge of the sidebar, out of sight and out of reach.
                row.setMinWidth(0);
                row.maxWidthProperty().bind(widthProperty().subtract(20));
                // A click on the menu glyph at the end of the row opens the same menu a right click does.
                setText(null);
                setGraphic(row);
                setContextMenu(new ContextMenu(rowMenu(c).toArray(new MenuItem[0])));
            }
        });
        conversationList.getSelectionModel().selectedItemProperty().addListener((obs, was, is) -> {
            if (is != null) open(is);
        });
        VBox.setVgrow(conversationList, Priority.ALWAYS);

        Label mic = new Label(I18n.t(canListen() ? "shell.micReady" : "shell.micUnavailable"));
        mic.getStyleClass().add("dim");
        mic.setVisible(canListen());
        mic.setManaged(canListen());
        Button navChat = new Button(I18n.t("nav.chat"));
        navChat.getStyleClass().add("nav");
        navChat.setMaxWidth(Double.MAX_VALUE);
        navChat.setOnAction(e -> show("chat"));
        Button navVoice = new Button(I18n.t("nav.voice"));
        navVoice.getStyleClass().add("nav");
        navVoice.setMaxWidth(Double.MAX_VALUE);
        navVoice.setOnAction(e -> show("voice"));
        Button navMemory = new Button(I18n.t("nav.memory"));
        navMemory.getStyleClass().add("nav");
        navMemory.setMaxWidth(Double.MAX_VALUE);
        navMemory.setOnAction(e -> show("memory"));
        Button navSetup = new Button(I18n.t("nav.setup"));
        navSetup.getStyleClass().add("nav");
        navSetup.setMaxWidth(Double.MAX_VALUE);
        navSetup.setOnAction(e -> show("setup"));
        Button navDocs = new Button(I18n.t("nav.documents"));
        navDocs.getStyleClass().add("nav");
        navDocs.setMaxWidth(Double.MAX_VALUE);
        navDocs.setOnAction(e -> show("documents"));
        Button navCode = new Button(I18n.t("nav.code"));
        navCode.getStyleClass().add("nav");
        navCode.setMaxWidth(Double.MAX_VALUE);
        navCode.setOnAction(e -> show("code"));
        Button navKb = new Button(I18n.t("nav.knowledge"));
        navKb.getStyleClass().add("nav");
        navKb.setMaxWidth(Double.MAX_VALUE);
        navKb.setOnAction(e -> show("knowledge"));
        Button navFlows = new Button(I18n.t("nav.workflows"));
        navFlows.getStyleClass().add("nav");
        navFlows.setMaxWidth(Double.MAX_VALUE);
        navFlows.setOnAction(e -> show("workflows"));
        Button navExt = new Button(I18n.t("nav.extensions"));
        navExt.getStyleClass().add("nav");
        navExt.setMaxWidth(Double.MAX_VALUE);
        navExt.setOnAction(e -> show("extensions"));
        Button navImages = new Button(I18n.t("nav.images"));
        navImages.getStyleClass().add("nav");
        navImages.setMaxWidth(Double.MAX_VALUE);
        navImages.setOnAction(e -> show("images"));
        Button navPerms = new Button(I18n.t("nav.permissions"));
        navPerms.getStyleClass().add("nav");
        navPerms.setMaxWidth(Double.MAX_VALUE);
        navPerms.setOnAction(e -> show("permissions"));
        Button navNotes = new Button(I18n.t("nav.notifications"));
        navNotes.getStyleClass().add("nav");
        navNotes.setMaxWidth(Double.MAX_VALUE);
        navNotes.setOnAction(e -> show("notifications"));
        Button navModels = new Button(I18n.t("nav.models"));
        navModels.getStyleClass().add("nav");
        navModels.setMaxWidth(Double.MAX_VALUE);
        navModels.setOnAction(e -> show("models"));
        Button collapse = new Button("<<");
        collapse.setAccessibleText(I18n.t("shell.collapseSidebar"));
        collapse.setAccessibleRole(javafx.scene.AccessibleRole.BUTTON);
        collapse.getStyleClass().add("button");
        collapse.setOnAction(e -> toggleSidebar());
        Button gear = new Button(I18n.t("shell.settings"));
        gear.getStyleClass().add("button");
        gear.setOnAction(e -> toggleSettings());
        HBox tools = new HBox(6, collapse, gear);
        List<Button> navs = new java.util.ArrayList<Button>();
        navs.add(navChat);
        // A nav button exists only when the page behind it is in this build, so an edition that leaves a page out of
        // its package shows no button that would open nothing.
        addNavIf(navs, navVoice, voiceNode);
        addNavIf(navs, navMemory, memoryNode);
        addNavIf(navs, navSetup, setupNode);
        addNavIf(navs, navDocs, documentsNode);
        addNavIf(navs, navKb, knowledgeNode);
        addNavIf(navs, navCode, codingNode);
        addNavIf(navs, navFlows, workflowsNode);
        addNavIf(navs, navExt, extensionsNode);
        addNavIf(navs, navImages, imagesNode);
        addNavIf(navs, navPerms, permissionsNode);
        addNavIf(navs, navNotes, notificationsNode);
        navs.add(navModels);
        // Thirteen nav items stacked at full height did not fit the window at its default size: the last of them was
        // laid out below the bottom edge, where a person on a 1080p screen could not click it and a test could not
        // even find it. Short rows in a tight column fit without scrolling, at the default size, on every edition.
        // Two equal columns of tight rows, so the whole nav fits above the conversation list at the default window
        // size. Only the padding is tightened, and inline so it wins over the theme's roomier padding: setting a pref
        // height instead clipped every label to nothing, because the theme's padding was taller than the height.
        javafx.scene.layout.GridPane navGrid = new javafx.scene.layout.GridPane();
        navGrid.setHgap(4);
        navGrid.setVgap(2);
        navGrid.setMaxWidth(Double.MAX_VALUE);
        for (int c = 0; c < 2; c++) {
            javafx.scene.layout.ColumnConstraints cc = new javafx.scene.layout.ColumnConstraints();
            cc.setPercentWidth(50);
            cc.setHgrow(Priority.ALWAYS);
            cc.setFillWidth(true);
            navGrid.getColumnConstraints().add(cc);
        }
        for (int i = 0; i < navs.size(); i++) {
            Button b = navs.get(i);
            b.setMaxWidth(Double.MAX_VALUE);
            b.setStyle("-fx-padding:2 8 2 8;");
            javafx.scene.layout.GridPane.setHgrow(b, Priority.ALWAYS);
            navGrid.add(b, i % 2, i / 2);
        }
        conversationList.setMinHeight(70);
        side.getChildren().addAll(brand, edition, tools, navGrid, fresh, archiveToggle, conversationList, mic);
        // The sidebar is taller than the window at its default size. As a plain column it forced the whole window to
        // that height, and the bottom of the window - the composer and the status bar - was laid out past the edge,
        // where nobody could reach it. In a scroll pane the column can be taller than the window and scroll instead.
        ScrollPane sideScroll = new ScrollPane(side);
        sideScroll.setFitToWidth(true);
        sideScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        sideScroll.setMinWidth(0);
        sideScroll.setPrefWidth(268);
        sideScroll.setStyle("-fx-background:transparent;-fx-background-color:transparent;");
        sidebarNode = sideScroll;
        return sideScroll;
    }

    private Region chatArea() {
        ScrollPane scroll = new ScrollPane(transcript);
        scroll.setFitToWidth(true);
        // The conversation must be able to get narrower than its longest message, or it pushes the list off the window.
        scroll.setMinWidth(0);
        transcript.setMinWidth(0);
        scroll.setStyle("-fx-background:transparent;-fx-background-color:transparent;");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        input = new TextArea();
        input.setMinWidth(120);
        // The box asks for what this edition can do: no voice means no invitation to record one.
        input.setPromptText(canListen()
                ? com.ryxo.ai.chat.Persona.t("prompt")
                : I18n.t("shell.promptNoVoice"));
        input.setPrefRowCount(2);
        input.setWrapText(true);

        Button send = new Button(I18n.t("shell.send"));
        send.setMinWidth(70);
        send.getStyleClass().add("primary");
        send.setOnAction(e -> {
            String text = input.getText();
            if (text == null || text.trim().isEmpty()) return;
            // The composer is cleared only when the question was actually taken. A refusal leaves the words where they
            // are, so a person who typed something either gets an answer or keeps their question.
            if (sendMessage(text.trim())) input.clear();
        });
        input.setOnKeyPressed(ev -> {
            if (ev.getCode() == KeyCode.ENTER && !ev.isShiftDown()) {
                ev.consume();
                send.fire();
            }
        });

        Button mic = new Button(I18n.t("shell.voiceNote"));
        mic.setMinWidth(96);
        // No voice in this edition means no microphone button at all, rather than a button that cannot work.
        mic.setVisible(canListen());
        mic.setManaged(canListen());
        mic.setDisable(!canListen());
        if (canListen()) {
            mic.setOnAction(e -> App.voice.listenOnce(
                    text -> Platform.runLater(() -> input.appendText(text)),
                    err -> Platform.runLater(() -> status.setText(err))));
        }

        Button image = new Button(I18n.t("shell.image"));
        image.setMinWidth(70);
        image.setOnAction(e -> status.setText(App.images.message()));
        // The images page is the capability. An edition without it gets no button that only reports why it cannot
        // draw: that is a control for a capability the edition does not carry.
        boolean hasImages = imagesPage != null;
        image.setVisible(hasImages);
        image.setManaged(hasImages);

        Button attach = new Button(I18n.t("shell.attach"));
        attach.setMinWidth(76);
        attach.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            java.io.File f = fc.showOpenDialog(null);
            if (f == null) return;
            try {
                String text = com.ryxo.ai.core.Util.readText(f.toPath());
                if (text.length() > 20000) text = text.substring(0, 20000);
                input.appendText("\n\n" + f.getName() + ":\n" + text);
            } catch (Exception ex) {
                input.appendText("\n\n[" + f.getAbsolutePath() + "]");
                status.setText(I18n.t("chat.notTextFile"));
            }
        });

        javafx.scene.control.ToggleButton speakMode = new javafx.scene.control.ToggleButton(I18n.t("chat.speakMode"));
        speakMode.setSelected(App.settings.getBool("voice.speakReplies", false));
        // Without a voice these two controls have nothing behind them, so they are not shown at all.
        speakMode.setVisible(canSpeak());
        speakMode.setManaged(canSpeak());
        speakMode.setDisable(!canSpeak());
        if (!canSpeak()) speakMode.setTooltip(new javafx.scene.control.Tooltip(speechReason()));
        speakMode.setOnAction(e -> App.settings.set("voice.speakReplies", speakMode.isSelected()));

        Button stopSay = new Button(I18n.t("chat.stopSpeaking"));
        stopSay.setVisible(canSpeak());
        stopSay.setManaged(canSpeak());
        stopSay.setDisable(true);
        stopSay.setOnAction(e -> {
            if (App.voice != null) App.voice.stopSpeaking();
        });
        javafx.animation.Timeline watching = new javafx.animation.Timeline(new javafx.animation.KeyFrame(
                javafx.util.Duration.millis(400), e -> stopSay.setDisable(!isSpeaking() && pendingCount() == 0)));
        watching.setCycleCount(javafx.animation.Animation.INDEFINITE);
        watching.play();

        speakMode.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        stopSay.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        HBox speechRow = new HBox(8, speakMode, stopSay);
        // The row itself goes, not only its two controls: an empty row leaves a grey band above the box.
        speechRow.setVisible(canSpeak());
        speechRow.setManaged(canSpeak());
        speechRow.setPadding(new Insets(10, 10, 0, 10));
        speechRow.setAlignment(Pos.CENTER_LEFT);

        HBox row = new HBox(8, input, mic, image, attach, send);
        row.setPadding(new Insets(10));
        row.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(input, Priority.ALWAYS);

        BorderPane area = new BorderPane(scroll);
        area.setBottom(new VBox(speechRow, row));
        return area;
    }

    /**
     * The bottom line says what the machine is doing, so it has to follow the machine. It used to be written once and
     * left: a model could be installed and answering on the Coding page while this line still said no model was
     * active, and two sentences on one window disagreed about whether the app worked.
     */
    private void followModelState() {
        com.ryxo.ai.core.EventBus.on(com.ryxo.ai.core.EventBus.MODEL_STATE, ignored ->
                Platform.runLater(this::refreshShellStatus));
        com.ryxo.ai.core.EventBus.on(com.ryxo.ai.core.EventBus.VOICE_STATE, ignored ->
                Platform.runLater(this::refreshShellStatus));
    }

    private void refreshShellStatus() {
        if (status == null) return;
        String sentence = com.ryxo.ai.core.AiStatus.of(App.engines, App.modelManager).sentence();
        status.setText(sentence);
        // Written down as well, so the line that is on screen can be checked against the log afterwards.
        com.ryxo.ai.core.Log.info("ui", "status line: " + sentence);
    }

    private Region statusBar() {
        status = new Label(I18n.t("shell.starting"));
        status.getStyleClass().add("dim");
        statusEdition = new Label(editionLabel() + "  |  " + I18n.t("shell.offline"));
        Label edition = statusEdition;
        edition.getStyleClass().add("dim");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox bar = new HBox(10, status, gap, edition);
        bar.getStyleClass().add("status");
        return bar;
    }

    private boolean isDark() {
        String mode = App.settings.getString("appearance.mode", "");
        if (!mode.isEmpty()) return "dark".equalsIgnoreCase(mode);
        return App.settings.getBool("appearance.dark", true);
    }

    /**
     * The edition on screen, and nothing more than that. Until the setup wizard has recorded a choice the app has no
     * edition, so the badge says so instead of naming the master build, which is not what a Lite download is.
     */
    private static String editionLabel() {
        com.ryxo.ai.core.ProductIdentity id = App.identity;
        if (id == null) return App.editions.active().name;
        // A signed record describes the build and decides which edition the whole application runs as. Without one the
        // owner's choice decides it, so the badge follows a choice made in Setup instead of naming, until the next
        // restart, the edition the application happened to boot with.
        if (id.source == com.ryxo.ai.core.ProductIdentity.Source.RECORD) {
            return I18n.t("shell.edition", "name", id.editionName);
        }
        String chosen = App.editions.nameOf(App.editions.activeId());
        return I18n.t("shell.edition", "name", chosen == null || chosen.isEmpty() ? id.editionName : chosen);
    }

    /** Where the edition answer came from, so a fallback is never presented as the build's own word. */
    private static String identityNote() {
        com.ryxo.ai.core.ProductIdentity id = App.identity;
        if (id == null) return "";
        String path = id.recordPath == null ? "" : id.recordPath.toString();
        return I18n.t(id.noteKey, "path", path);
    }

    /** Empty means the skin's own accent; a stored hex is the owner overriding it. */
    private String accent() { return App.settings.getString("appearance.accent", ""); }

    /** The skin on screen: the owner's choice, or the one their dark/light setting implies. */
    private Skins.Skin skin() {
        String id = App.settings.getString("appearance.skin", "");
        return id.isEmpty() ? Skins.forMode(isDark()) : Skins.byId(id);
    }

    private void applyTheme() { Theme.apply(scene, skin(), accent()); }

    /** The conversation list stays open by default; this folds it away so the workspace can grow. */
    private void toggleSidebar() {
        boolean showing = root.getLeft() != null;
        root.setLeft(showing ? null : sidebarNode);
        if (!showing) Theme.apply(scene, skin(), accent());
    }

    /** Settings open beside the conversation, never on top of it. */
    private void toggleSettings() {
        settingsOpen = !settingsOpen;
        App.settings.setQuiet("ui.settingsOpen", settingsOpen);
        if (settingsOpen) {
            settingsPanel.refresh();
            root.setRight(settingsNode);
        } else {
            root.setRight(null);
        }
    }

    /** Files can be dropped straight onto the window. */
    private void installDragAndDrop(Region area) {
        area.setOnDragOver(ev -> {
            if (ev.getDragboard().hasFiles()) ev.acceptTransferModes(javafx.scene.input.TransferMode.COPY);
            ev.consume();
        });
        area.setOnDragDropped(ev -> {
            boolean done = false;
            if (ev.getDragboard().hasFiles()) {
                for (java.io.File f : ev.getDragboard().getFiles()) {
                    try {
                        String text = com.ryxo.ai.core.Util.readText(f.toPath());
                        if (text.length() > 20000) text = text.substring(0, 20000);
                        input.appendText("\n\n" + f.getName() + ":\n" + text);
                    } catch (Exception ex) {
                        input.appendText("\n\n[" + f.getAbsolutePath() + "]");
                    }
                }
                done = true;
                status.setText(I18n.t("chat.droppedFile"));
            }
            ev.setDropCompleted(done);
            ev.consume();
        });
    }

    /** Switches the middle of the window. The page you were on is remembered between runs. */
    /** Adds a nav button only when the page behind it is in this build. */
    private void addNavIf(List<Button> navs, Button button, Region node) {
        if (node != null) navs.add(button);
    }

    private void addIfPresent(VBox side, Button button, Region node) {
        if (node != null) side.getChildren().add(button);
    }

    /** The voice is absent from a package that does not carry it, so every ask about it goes through these. */
    private boolean canSpeak() { return App.voice != null && App.voice.canSpeak(); }

    private String speechReason() { return App.voice == null ? I18n.t("voice.notInEdition") : App.voice.speechReason(); }

    private boolean canListen() { return App.voice != null && App.voice.canListen(); }

    private boolean isSpeaking() { return App.voice != null && App.voice.isSpeaking(); }

    private int pendingCount() { return App.voice == null ? 0 : App.voice.pendingCount(); }

    private void show(String page) {
        boolean models = "models".equals(page);
        boolean mem = "memory".equals(page);
        boolean voi = "voice".equals(page);
        boolean setup = "setup".equals(page);
        boolean docs = "documents".equals(page);
        boolean kb = "knowledge".equals(page);
        boolean code = "code".equals(page);
        boolean flows = "workflows".equals(page);
        boolean ext = "extensions".equals(page);
        boolean imgs = "images".equals(page);
        boolean perms = "permissions".equals(page);
        boolean notes = "notifications".equals(page);
        Region target = setup ? setupNode : docs ? documentsNode : kb ? knowledgeNode : code ? codingNode : flows ? workflowsNode
                : ext ? extensionsNode : imgs ? imagesNode : perms ? permissionsNode : notes ? notificationsNode
                : models ? modelsNode : mem ? memoryNode : voi ? voiceNode : chatNode;
        if (target == null) {
            // This edition does not carry that page: show chat rather than an empty window.
            page = "chat";
            target = chatNode;
        }
        root.setCenter(target);
        if (imgs) Pages.refresh(imagesPage);
        if (perms) Pages.refresh(permissionsPage);
        if (notes) Pages.refresh(notificationsPage);
        if (docs) Pages.refresh(documentsPage);
        if (kb) Pages.refresh(knowledgePage);
        if (code) Pages.refresh(codingPage);
        if (flows) Pages.refresh(workflowsPage);
        if (ext) Pages.refresh(extensionsPage);
        if (setup) Pages.refresh(setupPage);
        if (voi) Pages.refresh(voicePage);
        if (models) Pages.refresh(modelsPage);
        if (mem) Pages.refresh(memoryPage);
        App.settings.setQuiet("ui.page", page);
        refreshEditionChrome();
    }

    /**
     * The badge, the status bar and the window title all name the edition on screen. Choosing an edition in Setup
     * changes that name, so the three of them are refreshed together instead of waiting for the next page change or
     * a restart, which left the window calling itself Infinity while Lite was installed and running.
     */
    private void refreshEditionChrome() {
        String label = editionLabel();
        if (stage != null && !installMode) stage.setTitle("RYXO AI - " + label);
        if (editionBadge != null) editionBadge.setText(label);
        if (statusEdition != null) {
            statusEdition.setText(label + "  |  " + I18n.t("shell.offline"));
            statusEdition.setTooltip(new javafx.scene.control.Tooltip(identityNote()));
        }
    }

    private void refreshList() {
        List<Conversation> all = App.conversations.list(false);
        for (Conversation c : all) {
            if (com.ryxo.ai.chat.ConversationNaming.needsRenaming(c)) {
                c.title = com.ryxo.ai.chat.ConversationNaming.name(c);
                App.conversations.save(c);
            }
        }
        // The conversation list sits low in a long sidebar. Rebuilding it made the sidebar jump back to the top, so
        // the row the owner had just pinned or renamed slid out of view. Put the scroll position back afterwards.
        double keep = sidebarNode instanceof ScrollPane ? ((ScrollPane) sidebarNode).getVvalue() : -1;
        conversationList.getItems().setAll(showingArchived ? archived() : all);
        if (current != null) conversationList.getSelectionModel().select(current);
        if (keep >= 0) {
            final double v = keep;
            // Two passes. The list is emptied and refilled in one change, and the scroll pane clamps the first value
            // while the column is still short, so the position has to be set again after the layout pass. Without
            // the second pass the sidebar jumped back to the top after every rename, pin, folder or archive.
            Runnable restore = () -> { if (sidebarNode instanceof ScrollPane) ((ScrollPane) sidebarNode).setVvalue(v); };
            javafx.application.Platform.runLater(() -> {
                restore.run();
                javafx.application.Platform.runLater(restore);
            });
            // A dialog hands focus back to whatever held it before, which can be a nav button at the top of the
            // column; the scroll pane then scrolls up to show it. Keeping focus on the list leaves the owner looking
            // at the row they just acted on.
            if (!conversationList.getItems().isEmpty()) conversationList.requestFocus();
        }
        if (archiveToggle != null) {
            int n = archived().size();
            // The way back to the archive is offered only when there is something in it, so the sidebar carries no
            // button that opens an empty list.
            archiveToggle.setText(showingArchived ? I18n.t("conv.viewActive") : I18n.t("conv.viewArchived", "count", n));
            archiveToggle.setVisible(showingArchived || n > 0);
            archiveToggle.setManaged(showingArchived || n > 0);
        }
    }

    /** Conversations the owner archived. They are hidden from the list and never deleted. */
    private List<Conversation> archived() {
        List<Conversation> out = new ArrayList<Conversation>();
        for (Conversation c : App.conversations.list(true)) if (c.archived) out.add(c);
        return out;
    }

    /** A row's name, with the folder it is filed in, and a mark when it is pinned to the top. */
    private String rowTitle(Conversation c) {
        String t = c.displayTitle();
        if (c.pinned) t = "\u2022 " + t;
        return t;
    }

    /** The folder a conversation is filed in, or empty when it is not in one. */
    private String rowFolder(Conversation c) {
        if (c.folder == null || c.folder.trim().isEmpty()) return "";
        return I18n.t("conv.folderTag", "name", c.folder.trim());
    }

    /** Everything the owner can do to one conversation, on that conversation's row. */
    private List<MenuItem> rowMenu(Conversation c) {
        List<MenuItem> items = new ArrayList<MenuItem>();
        MenuItem rename = new MenuItem(I18n.t("conv.rename"));
        rename.setOnAction(e -> renameConversation(c));
        MenuItem pin = new MenuItem(I18n.t(c.pinned ? "conv.unpin" : "conv.pin"));
        pin.setOnAction(e -> { c.pinned = !c.pinned; App.conversations.save(c); refreshList(); });
        MenuItem folder = new MenuItem(I18n.t("conv.folder"));
        folder.setOnAction(e -> fileConversation(c));
        MenuItem archive = new MenuItem(I18n.t(c.archived ? "conv.unarchive" : "conv.archive"));
        archive.setOnAction(e -> {
            c.archived = !c.archived;
            App.conversations.save(c);
            refreshList();
            if (c.archived && !showingArchived && c == current) openFirstOrNew();
        });
        MenuItem delete = new MenuItem(I18n.t("conv.delete"));
        delete.setOnAction(e -> deleteConversation(c));
        items.add(rename);
        items.add(pin);
        items.add(folder);
        items.add(archive);
        items.add(new SeparatorMenuItem());
        items.add(delete);
        return items;
    }

    private void renameConversation(Conversation c) {
        TextInputDialog d = new TextInputDialog(c.title == null ? "" : c.title);
        d.setTitle(I18n.t("conv.renameTitle"));
        d.setHeaderText(null);
        d.setContentText(I18n.t("conv.nameLabel"));
        d.initOwner(stage);
        d.showAndWait().ifPresent(v -> {
            String t = v.trim();
            if (t.isEmpty()) return;
            c.title = t;
            c.renamed = true;
            App.conversations.save(c);
            refreshList();
        });
    }

    private void fileConversation(Conversation c) {
        TextInputDialog d = new TextInputDialog(c.folder == null ? "" : c.folder);
        d.setTitle(I18n.t("conv.folderTitle"));
        d.setHeaderText(null);
        d.setContentText(I18n.t("conv.folderLabel"));
        d.initOwner(stage);
        d.showAndWait().ifPresent(v -> {
            c.folder = v.trim();
            App.conversations.save(c);
            refreshList();
        });
    }

    private void deleteConversation(Conversation c) {
        Alert a = new Alert(Alert.AlertType.CONFIRMATION);
        a.setTitle(I18n.t("conv.deleteTitle"));
        a.setHeaderText(null);
        a.setContentText(I18n.t("conv.deleteConfirm", "title", c.displayTitle()));
        ButtonType yes = new ButtonType(I18n.t("conv.deleteAction"), ButtonBar.ButtonData.OK_DONE);
        a.getButtonTypes().setAll(yes, ButtonType.CANCEL);
        a.initOwner(stage);
        if (a.showAndWait().orElse(ButtonType.CANCEL) != yes) return;
        App.conversations.delete(c.id);
        if (c == current) {
            current = null;
            openFirstOrNew();
        }
        refreshList();
    }

    private void openFirstOrNew() {
        List<Conversation> left = App.conversations.list(false);
        if (left.isEmpty()) {
            open(App.chat.newConversation());
            refreshList();
        } else {
            open(left.get(0));
            conversationList.getSelectionModel().select(left.get(0));
        }
    }

    private void open(Conversation c) {
        current = c;
        transcript.getChildren().clear();
        for (Message m : c.messages) transcript.getChildren().add(bubble(m));
        if (c.messages.isEmpty()) {
            Label hello = new Label(com.ryxo.ai.chat.Persona.t("hello"));
            hello.getStyleClass().add("dim");
            transcript.getChildren().add(hello);
        }
    }

    /** One message: its words, every code block with its own copy control, and a copy control for all of it. */
    /** The pages the window really has: a command can only open one of these. */
    private static final java.util.List<String> PAGE_IDS = java.util.Arrays.asList("chat", "voice", "memory",
            "setup", "documents", "knowledge", "code", "workflows", "extensions", "images", "permissions",
            "notifications", "models");

    private com.ryxo.ai.tools.CommandRunner commands;

    private final com.ryxo.ai.tools.CommandRunner.Ui commandUi = new com.ryxo.ai.tools.CommandRunner.Ui() {
        @Override public void openPage(String pageId) { show(pageId); }
        @Override public void setLanguage(String language) { rebuildUi(); }
        @Override public void setTheme(boolean dark) { applyTheme(); }
        @Override public void newConversation() {
            Conversation c = App.chat.newConversation();
            refreshList();
            open(c);
        }
        @Override public String pageLabel(String pageId) { return I18n.t("nav." + pageId); }
        @Override public String currentPage() { return App.settings.getString("ui.page", "chat"); }
    };

    private Region bubble(Message m) {
        boolean user = "user".equals(m.role);
        VBox box = new VBox(6);
        box.getStyleClass().add(user ? "bubble-user" : "bubble-lisa");
        box.setMaxWidth(760);
        box.setMinWidth(0);

        Label who = Bidi.apply(new Label(user ? I18n.t("chat.you") : com.ryxo.ai.chat.Persona.name()), m.text);
        who.getStyleClass().add("dim");
        Button copyAll = new Button(I18n.t("Copy"));
        copyAll.getStyleClass().add("button");
        copyAll.setOnAction(e -> copy(m.text));
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox head = new HBox(8, who, gap);
        if (!user) {
            Button say = new Button(I18n.t("chat.speak"));
            say.getStyleClass().add("button");
            say.setVisible(canSpeak());
            say.setManaged(canSpeak());
            say.setDisable(!canSpeak());
            if (!canSpeak()) say.setTooltip(new javafx.scene.control.Tooltip(speechReason()));
            if (canSpeak()) say.setOnAction(e -> App.voice.say(m.text));
            head.getChildren().add(say);
        }
        head.getChildren().add(copyAll);
        head.setAlignment(Pos.CENTER_LEFT);
        box.getChildren().add(head);

        String[] parts = m.text.split("```");
        for (int i = 0; i < parts.length; i++) {
            String piece = parts[i];
            if (piece.trim().isEmpty()) continue;
            if (i % 2 == 1) {
                int nl = piece.indexOf('\n');
                String code = nl >= 0 ? piece.substring(nl + 1) : piece;
                Label codeLabel = Bidi.apply(new Label(code), code);
                codeLabel.getStyleClass().add("code");
                codeLabel.setWrapText(true);
                Button copyCode = new Button(I18n.t("Copy code"));
                copyCode.getStyleClass().add("button");
                final String codeText = code;
                copyCode.setOnAction(e -> copy(codeText));
                box.getChildren().addAll(codeLabel, copyCode);
            } else {
                Label text = Bidi.apply(new Label(piece.trim()), piece);
                text.getStyleClass().add("label");
                text.setWrapText(true);
                box.getChildren().add(text);
            }
        }
        HBox holder = new HBox(box);
        holder.setAlignment(user ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        return holder;
    }

    /**
     * Queues each finished sentence of an answer as it streams in, so a long reply is heard while it is still being
     * written rather than after it ends. A comma does not end a sentence; a full stop, a question mark and a line
     * break do.
     */
    private static void speakFinishedSentences(String full, int[] spoken, boolean enabled) {
        if (!enabled || full == null) return;
        int from = Math.min(spoken[0], full.length());
        for (int i = from; i < full.length(); i++) {
            char c = full.charAt(i);
            if (c == '.' || c == '!' || c == '?' || c == '\n' || c == '\u061F' || c == '\u3002') {
                String piece = full.substring(from, i + 1).trim();
                if (piece.length() > 1 && App.voice != null) App.voice.say(piece);
                from = i + 1;
            }
        }
        spoken[0] = from;
    }

    private void copy(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text == null ? "" : text);
        Clipboard.getSystemClipboard().setContent(content);
        status.setText(I18n.t("chat.copied", "n", String.valueOf(text == null ? 0 : text.length())));
    }

    /** Runs the action and keeps the exchange in the conversation, the same as any other turn. */
    private void runCommand(Conversation c, String text, com.ryxo.ai.tools.Commands.Match match) {
        Message said = Message.user(text);
        c.messages.add(said);
        transcript.getChildren().add(bubble(said));
        com.ryxo.ai.tools.CommandRunner.Outcome out = commands.run(match, commandUi);
        String reply = I18n.t(out.key, out.values);
        Message answer = Message.assistant(reply, "command");
        c.messages.add(answer);
        App.conversations.save(c);
        transcript.getChildren().add(bubble(answer));
        // The bubble stays behind on the chat page, and a page command moves the user to another page, so the answer
        // also goes to the status bar: a command that worked must never look like nothing happened.
        status.setText(reply);
        refreshList();
    }

    /** True when the question was taken: answered, or handled by the application itself. */
    private boolean sendMessage(String text) {
        final Conversation c = current;
        // One guard for every way in - the button, Enter, and a command - and it runs before anything is drawn, so a
        // refused question never becomes an unanswered bubble in the transcript.
        if (App.chat != null && App.chat.busy()) {
            status.setText(com.ryxo.ai.chat.Persona.t("busy"));
            return false;
        }
        // A sentence the application can carry out itself is answered here, by the application, and never sent to
        // the model to be talked about. Anything unrecognised goes to the assistant untouched.
        com.ryxo.ai.tools.Commands.Match match = com.ryxo.ai.tools.Commands.parse(text, PAGE_IDS);
        if (match != null && commands != null) {
            runCommand(c, text, match);
            return true;
        }
        transcript.getChildren().add(bubble(Message.user(text)));
        final Label pending = new Label("");
        pending.getStyleClass().add("label");
        pending.setWrapText(true);
        transcript.getChildren().add(pending);
        status.setText(com.ryxo.ai.chat.Persona.t("thinking"));
        final boolean speakOn = App.settings.getBool("voice.speakReplies", false) && canSpeak();
        final int[] spoken = {0};
        App.chat.send(c, text, new com.ryxo.ai.chat.ChatService.Stream() {
            @Override public void onToken(String piece) {
                Platform.runLater(() -> {
                    pending.setText(pending.getText() + piece);
                    speakFinishedSentences(pending.getText(), spoken, speakOn);
                });
            }

            @Override public void onDone(Message assistant, com.ryxo.ai.chat.ContextBuilder.Context context) {
                Platform.runLater(() -> {
                    if (speakOn) {
                        String rest = assistant.text.length() > spoken[0]
                                ? assistant.text.substring(Math.min(spoken[0], assistant.text.length())).trim() : "";
                        if (!rest.isEmpty() && App.voice != null) App.voice.say(rest);
                    }
                    transcript.getChildren().remove(pending);
                    transcript.getChildren().add(bubble(assistant));
                    status.setText(I18n.t("chat.ready"));
                    refreshList();
                });
            }

            @Override public void onError(String message) {
                Platform.runLater(() -> {
                    transcript.getChildren().remove(pending);
                    status.setText(message);
                });
            }
        });
        return true;
    }
}
