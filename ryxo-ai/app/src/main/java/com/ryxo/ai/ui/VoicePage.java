package com.ryxo.ai.ui;

import com.ryxo.ai.core.I18n;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.voice.VoiceProfile;
import javafx.application.Platform;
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

/** Voice in and voice out: the microphone, the six profiles, the Egyptian Arabic model, and the wake word. */
public final class VoicePage implements Page {

    /** The page and the voice are in the same package or in none: if this page is here, the service is too. */
    private com.ryxo.ai.voice.VoiceService svc() {
        return (com.ryxo.ai.voice.VoiceService) App.voice;
    }


    private final VBox list = new VBox(10);
    /** The scroller, so a rebuild puts the page back where the person left it. */
    private ScrollPane scroller;
    private final Label heard = new Label("");

    /** One fact per line: an Arabic label and its value, each in its own direction, never glued with separators. */
    private static Region pair(String label, String value) {
        HBox row = new HBox(8, fact(label), fact(value));
        row.setNodeOrientation(javafx.geometry.NodeOrientation.LEFT_TO_RIGHT);
        row.setAlignment(Pos.CENTER_RIGHT);
        row.setMaxWidth(Double.MAX_VALUE);
        return row;
    }

    /** One fact on one line, in the direction its own words run, so nothing has to be guessed from separators. */
    private static Label fact(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("dim");
        l.setWrapText(false);
        l.setTextAlignment(javafx.scene.text.TextAlignment.RIGHT);
        return l;
    }

    public Region build() {
        // A page margin at the bottom, so the last card's own edge is not flush with the window edge.
        list.setPadding(new Insets(16, 16, 36, 16));
        ScrollPane scroll = new ScrollPane(list);
        scroller = scroll;
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background:transparent;-fx-background-color:transparent;");
        refresh();
        return scroll;
    }

    public void refresh() {
        // A rebuild must not move the page: the thing just touched stays where it was.
        final double keep = scroller == null ? -1 : scroller.getVvalue();
        list.getChildren().clear();
        Label title = new Label(I18n.t("Voice"));
        title.getStyleClass().add("brand");
        list.getChildren().add(title);

        VBox mic = card(I18n.t("voice.microphone"));
        Label micState = new Label(svc().canListen()
                ? I18n.t("voice.ready", "status", svc().listenStatus())
                : I18n.t("voice.noMic"));
        micState.getStyleClass().add("dim");
        micState.setWrapText(true);
        Button tryMic = new Button(I18n.t("Record a voice note"));
        tryMic.setDisable(!svc().canListen());
        tryMic.setOnAction(e -> svc().listenOnce(
                text -> Platform.runLater(() -> heard.setText(I18n.t("voice.heard", "text", text))),
                err -> Platform.runLater(() -> heard.setText(err))));
        heard.getStyleClass().add("dim");
        heard.setWrapText(true);
        mic.getChildren().addAll(micState, tryMic, heard);

        // Who is speaking. One of the two is the voice this copy really has; the other says why it cannot be chosen
        // instead of offering a button that would change nothing.
        VBox who = card(I18n.t("voice.who"));
        String engineVoice = svc().speechPersona();
        String chosen = App.settings.getString("voice.persona", engineVoice);
        for (String id : new String[]{com.ryxo.ai.chat.Persona.FEMALE, com.ryxo.ai.chat.Persona.MALE}) {
            boolean has = id.equals(engineVoice);
            Button b = new Button(I18n.t("voice.who." + id) + (id.equals(chosen) ? "   " + I18n.t("voice.who.chosen") : ""));
            b.setMaxWidth(Double.MAX_VALUE);
            b.setDisable(!has);
            b.setOnAction(e -> {
                App.settings.set("voice.persona", id);
                com.ryxo.ai.chat.Persona.set(id);
                refresh();
            });
            who.getChildren().add(b);
        }
        Label whoNote = new Label(I18n.t("voice.who.note"));
        whoNote.getStyleClass().add("dim");
        whoNote.setWrapText(true);
        who.getChildren().add(whoNote);

        // Where the sound goes, and a button that proves it: a short tone written here and played through the
        // chosen device, so a switch is heard rather than assumed.
        VBox out = card(I18n.t("voice.device"));
        ComboBox<String> pickDevice = new ComboBox<String>();
        pickDevice.setAccessibleText(I18n.t("voice.outputDevice"));
        String defaultLabel = I18n.t("voice.device.default");
        pickDevice.getItems().add(defaultLabel);
        pickDevice.getItems().addAll(com.ryxo.ai.voice.tts.AudioOut.devices());
        String savedDevice = App.settings.getString("voice.device", "");
        pickDevice.setValue(savedDevice.isEmpty() ? defaultLabel : savedDevice);
        pickDevice.setMaxWidth(Double.MAX_VALUE);
        pickDevice.setNodeOrientation(javafx.geometry.NodeOrientation.LEFT_TO_RIGHT);
        Label outState = new Label("");
        outState.getStyleClass().add("dim");
        outState.setWrapText(true);
        pickDevice.setOnAction(e -> {
            String v = pickDevice.getValue();
            String name = (v == null || v.equals(defaultLabel)) ? "" : v;
            App.settings.set("voice.device", name);
            com.ryxo.ai.voice.tts.AudioOut.useDevice(name);
            outState.setText("");
        });
        Button tryOut = new Button(I18n.t("voice.device.try"));
        tryOut.setMaxWidth(Region.USE_PREF_SIZE);
        tryOut.setDisable(!com.ryxo.ai.voice.tts.AudioOut.available());
        tryOut.setOnAction(e -> {
            outState.setText(I18n.t("voice.device.playing"));
            Thread t = new Thread(() -> {
                String result;
                try {
                    java.nio.file.Path tone = java.nio.file.Files.createTempFile("ryxo-tone-", ".wav");
                    int rate = 24000;
                    int frames = rate / 2;
                    byte[] pcm = new byte[frames * 2];
                    for (int i = 0; i < frames; i++) {
                        short v = (short) (Math.sin(2 * Math.PI * 440 * i / (double) rate) * 6000);
                        pcm[i * 2] = (byte) (v & 0xff);
                        pcm[i * 2 + 1] = (byte) ((v >> 8) & 0xff);
                    }
                    try (java.io.ByteArrayInputStream bytes = new java.io.ByteArrayInputStream(pcm);
                         javax.sound.sampled.AudioInputStream ais = new javax.sound.sampled.AudioInputStream(bytes,
                                 new javax.sound.sampled.AudioFormat(rate, 16, 1, true, false), frames)) {
                        javax.sound.sampled.AudioSystem.write(ais,
                                javax.sound.sampled.AudioFileFormat.Type.WAVE, tone.toFile());
                    }
                    long written = com.ryxo.ai.voice.tts.AudioOut.play(tone, () -> true);
                    java.nio.file.Files.deleteIfExists(tone);
                    result = I18n.t("voice.device.played", "frames", String.valueOf(written));
                } catch (Exception ex) {
                    result = I18n.t("voice.device.failed", "error", String.valueOf(ex.getMessage()));
                }
                String line = result;
                Platform.runLater(() -> outState.setText(line));
            }, "ryxo-device-test");
            t.setDaemon(true);
            t.start();
        });
        Label outNote = new Label(I18n.t("voice.device.note"));
        outNote.getStyleClass().add("dim");
        outNote.setWrapText(true);
        out.getChildren().addAll(pickDevice, tryOut, outState, outNote);

        // Controls for speech while it plays: hold it, skip a sentence, stop it, and the silence between sentences.
        VBox playing = card(I18n.t("voice.playback"));
        Button hold = new Button(I18n.t(svc().speechPaused() ? "voice.playback.resume" : "voice.playback.pause"));
        hold.setDisable(!svc().isSpeaking() && !svc().speechPaused());
        hold.setOnAction(e -> {
            if (svc().speechPaused()) svc().resumeSpeaking(); else svc().pauseSpeaking();
            refresh();
        });
        Button skip = new Button(I18n.t("voice.playback.skip"));
        skip.setDisable(!svc().isSpeaking());
        skip.setOnAction(e -> svc().skipSentence());
        Button halt = new Button(I18n.t("voice.stop"));
        halt.setDisable(!svc().isSpeaking() && svc().pendingCount() == 0);
        halt.setOnAction(e -> {
            ((com.ryxo.ai.voice.VoiceService) App.voice).stopSpeaking();
            refresh();
        });
        HBox controls = new HBox(8, hold, skip, halt);
        controls.setAlignment(Pos.CENTER_LEFT);
        ComboBox<Integer> gap = new ComboBox<Integer>();
        gap.setAccessibleText(I18n.t("voice.gap"));
        gap.getItems().addAll(0, 120, 180, 300, 500);
        gap.setValue(svc().sentenceGap());
        gap.setConverter(new javafx.util.StringConverter<Integer>() {
            @Override public String toString(Integer ms) {
                return ms == null ? "" : (ms == 0 ? I18n.t("voice.playback.nogap") : ms + " ms");
            }

            @Override public Integer fromString(String s) { return null; }
        });
        gap.setOnAction(e -> {
            Integer ms = gap.getValue();
            if (ms != null) {
                App.settings.set("voice.sentenceGap", String.valueOf(ms));
                svc().setSentenceGap(ms);
            }
        });
        Label gapLabel = new Label(I18n.t("voice.playback.gap"));
        gapLabel.getStyleClass().add("dim");
        HBox gapRow = new HBox(8, gapLabel, gap);
        gapRow.setAlignment(Pos.CENTER_LEFT);
        Label playingNote = new Label(I18n.t("voice.playback.note", "count", String.valueOf(svc().pendingCount())));
        playingNote.getStyleClass().add("dim");
        playingNote.setWrapText(true);
        playing.getChildren().addAll(controls, gapRow, playingNote);

        VBox voices = card(com.ryxo.ai.chat.Persona.t("profiles"));
        ComboBox<VoiceProfile> pick = new ComboBox<VoiceProfile>();
        pick.setAccessibleText(I18n.t("voice.choose"));
        pick.getItems().addAll(VoiceProfile.ALL);
        String saved = App.settings.getString("voice.profile", VoiceProfile.defaultId());
        for (VoiceProfile p : VoiceProfile.ALL) if (p.id.equals(saved)) pick.setValue(p);
        pick.setConverter(new javafx.util.StringConverter<VoiceProfile>() {
            @Override public String toString(VoiceProfile p) {
                if (p == null) return "";
                String desc = I18n.or("voice.profile." + p.id + ".desc", p.description);
                return I18n.isRtl() ? p.nameAr + "  -  " + desc : p.name + "  (" + p.nameAr + ")  -  " + desc;
            }

            @Override public VoiceProfile fromString(String s) { return null; }
        });
        pick.setMaxWidth(Double.MAX_VALUE);
        pick.setNodeOrientation(javafx.geometry.NodeOrientation.LEFT_TO_RIGHT);
        pick.setOnAction(e -> {
            VoiceProfile p = pick.getValue();
            if (p != null) {
                App.settings.set("voice.profile", p.id);
                com.ryxo.ai.chat.Persona.useVoiceProfile(p.id);
                preview(com.ryxo.ai.chat.Persona.t("greetingAr"));
            }
        });
        Label voicesNote = new Label(I18n.t("voice.note"));
        voicesNote.getStyleClass().add("dim");
        voicesNote.setWrapText(true);
        voices.getChildren().addAll(pick, voicesNote);

        VBox speech = card(I18n.t("voice.speech"));
        speech.setAlignment(Pos.TOP_LEFT);
        var models = svc().speechModels();
        Label speechState = fact(models.installed() ? I18n.t("voice.stateInstalled") : I18n.t("voice.stateMissing"));
        HBox stateRow = new HBox(8, fact(I18n.t("voice.stateWord")), speechState);
        stateRow.setNodeOrientation(javafx.geometry.NodeOrientation.LEFT_TO_RIGHT);
        stateRow.setAlignment(Pos.CENTER_RIGHT);
        stateRow.setMaxWidth(Double.MAX_VALUE);
        Region problems = Paragraph.of(String.join("\n", models.verify()), "dim");
        Region filesRow = pair(I18n.t("voice.filesWord"), Util.humanBytes(models.manifest().totalBytes()));
        // Both sources named, with the label and the one thing the label cannot tell us.
        Region licenceRow = Paragraph.of(I18n.t("voice.licenceLine", "licence", models.manifest().license,
                "source", models.manifest().baseModel), "dim");
        Button install = new Button(models.installed() ? I18n.t("voice.verify") : I18n.t("voice.download"));
        install.setMaxWidth(Region.USE_PREF_SIZE);
        install.setOnAction(e -> {
            Thread t = new Thread(() -> {
                models.download((f, done, total, speed) -> Platform.runLater(() ->
                        speechState.setText(I18n.t("voice.downloading2", "done", Util.humanBytes(done)))));
                Platform.runLater(this::refresh);
            }, "voice-download");
            t.setDaemon(true);
            t.start();
        });
        Region speechLimit = Paragraph.of(I18n.t("voice.limit",
                "files", Util.humanBytes(models.manifest().totalBytes()),
                "runtime", Util.humanBytes(com.ryxo.ai.install.InstallPlan.PORTABLE_PYTHON_BYTES),
                "total", Util.humanBytes(models.manifest().totalBytes() + com.ryxo.ai.install.InstallPlan.PORTABLE_PYTHON_BYTES)), "dim");
        Region review = Paragraph.of(I18n.t("voice.engineReview"), "dim");
        // The licence and its provenance belong with the voice, not with the download, and the download card was
        // pushing them past its own bottom edge.
        voices.getChildren().add(licenceRow);
        speech.getChildren().addAll(review, stateRow, problems, filesRow, install, speechLimit);

        VBox wake = card(I18n.t("Wake word"));
        boolean canChoose = App.editions.active().has("wake-word-custom");
        TextField word = new TextField(App.settings.getString("voice.wakeWord", ""));
        word.setPromptText(String.join(" / ", App.personas.phrases()));
        word.setPrefWidth(180);
        word.setDisable(!canChoose);
        Button toggle = new Button(I18n.t(svc().wakeWordRunning() ? "voice.stop" : "voice.start"));
        toggle.setDisable(!canChoose);
        toggle.setOnAction(e -> {
            if (svc().wakeWordRunning()) {
                svc().stopWakeWord();
            } else {
                App.settings.set("voice.wakeWord", word.getText());
                String typed = word.getText() == null ? "" : word.getText().trim();
                java.util.List<String> phrases = typed.isEmpty()
                        ? App.personas.phrases() : java.util.List.of(typed);
                svc().startWakeWord(phrases, hit -> Platform.runLater(
                        () -> heard.setText(I18n.t("voice.wakeHeard") + "  " + hit.phrase)));
            }
            refresh();
        });
        Label wakeNote = new Label(I18n.t(canChoose ? "voice.wakeNoteOn" : "voice.wakeNoteOff"));
        wakeNote.getStyleClass().add("dim");
        wakeNote.setWrapText(true);
        Label wordLabel = new Label(I18n.t("Wake word:"));
        wordLabel.getStyleClass().add("dim");
        HBox wakeRow = new HBox(8, wordLabel, word, toggle);
        wakeRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(word, Priority.ALWAYS);
        wake.getChildren().addAll(wakeRow, wakeNote);

        list.getChildren().addAll(mic, who, out, playing, voices, speech, wake);
        restore(keep);
    }

    private void restore(double value) {
        if (value < 0 || scroller == null) return;
        javafx.application.Platform.runLater(() -> scroller.setVvalue(value));
    }

    /**
     * Speaks a fixed sentence as a preview of the chosen voice. A press is deliberate, so it waits for the spoken form
     * when the build carries one or a model is rewriting it, rather than playing the sentence as it is typed.
     */
    private static void preview(String line) {
        com.ryxo.ai.voice.SpokenText layer = App.spoken;
        Thread t = new Thread(() -> {
            String spoken = line;
            if (layer != null) {
                layer.request(line);
                spoken = layer.awaitSpoken(line, 20000);
            }
            String text = spoken;
            Platform.runLater(() -> ((com.ryxo.ai.voice.VoiceService) App.voice).speak(text));
        }, "ryxo-voice-preview");
        t.setDaemon(true);
        t.start();
    }

    private VBox card(String heading) {
        VBox box = new VBox(6);
        box.getStyleClass().add("card");
        box.setFillWidth(true);
        box.setMinHeight(Region.USE_PREF_SIZE);
        Label h = new Label(heading);
        h.getStyleClass().add("label");
        box.getChildren().add(h);
        return box;
    }
}
