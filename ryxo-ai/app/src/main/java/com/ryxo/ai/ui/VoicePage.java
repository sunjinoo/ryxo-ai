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
    /**
     * What the last voice test said. Kept here, not only in a label, because the page rebuilds itself when a voice is
     * chosen: a message written into the label of the previous build was gone by the time anyone looked, which is how
     * a refusal turned into silence on Windows.
     */
    private String testMessage = "";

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

        // The eight voices: four women and four men, each one a separate recording with its own publisher, size and
        // licence. A voice is downloaded by name, and a voice that cannot read a language says so here rather than
        // being handed text it would turn into noise.
        VBox voices = card(I18n.t("voice.voices"));
        var piper = svc().voices();
        Label engineLine = new Label(I18n.t("voice.engine", "engine", svc().speech().mechanism()));
        engineLine.getStyleClass().add("dim");
        engineLine.setWrapText(true);
        voices.getChildren().add(engineLine);
        if (piper.runtime() != null && !piper.runtimeInstalled()) {
            var rt = piper.runtime();
            Label rtLine = new Label(I18n.t("voice.runtime.line", "version", rt.version,
                    "size", Util.humanBytes(rt.bytes), "licence", rt.license));
            rtLine.getStyleClass().add("dim");
            rtLine.setWrapText(true);
            Button getRt = new Button(I18n.t("voice.runtime.install"));
            getRt.setOnAction(e -> {
                getRt.setDisable(true);
                Thread t = new Thread(() -> {
                    piper.installRuntime((f, done, total, speed) -> Platform.runLater(() ->
                            getRt.setText(I18n.t("voice.downloading2", "done", Util.humanBytes(done)))));
                    Platform.runLater(this::refresh);
                }, "voice-runtime");
                t.setDaemon(true);
                t.start();
            });
            voices.getChildren().addAll(rtLine, getRt);
        }
        // A profile saved by an older build names a voice this build no longer has. It is replaced with the default
        // here, so the page never shows eight voices and none of them chosen.
        VoiceProfile chosenVoice = VoiceProfile.byId(App.settings.getString("voice.profile", VoiceProfile.defaultId()));
        if (chosenVoice == null) chosenVoice = VoiceProfile.byId(VoiceProfile.defaultId());
        final String chosenId = chosenVoice == null ? "" : chosenVoice.id;
        if (!chosenId.isEmpty() && !chosenId.equals(App.settings.getString("voice.profile", ""))) {
            App.settings.set("voice.profile", chosenId);
            com.ryxo.ai.chat.Persona.useVoiceProfile(chosenId);
        }
        for (VoiceProfile p : VoiceProfile.ALL) {
            boolean installed = piper.voiceInstalled(p);
            boolean chosen = p.id.equals(chosenId);
            Label name = new Label(p.name + "  " + p.nameAr);
            name.setMinWidth(160);
            name.setNodeOrientation(javafx.geometry.NodeOrientation.LEFT_TO_RIGHT);
            Label gender = fact(I18n.t(p.female() ? "voice.gender.female" : "voice.gender.male"));
            gender.setMinWidth(70);
            Label langs = fact(p.languagesText());
            langs.setMinWidth(110);
            Label size = fact(Util.humanBytes(p.bytes) + "  " + p.license);
            size.setMinWidth(110);
            Button act = new Button(installed ? (chosen ? I18n.t("voice.using") : I18n.t("voice.use"))
                    : I18n.t("voice.download"));
            act.setAccessibleText(p.name + " " + (installed ? I18n.t("voice.use") : I18n.t("voice.download")
                    + " " + Util.humanBytes(p.bytes) + " " + p.license));
            act.setDisable(chosen && installed);
            act.setMaxWidth(Region.USE_PREF_SIZE);
            final VoiceProfile voice = p;
            act.setOnAction(e -> {
                act.setDisable(true);
                if (piper.voiceInstalled(voice)) {
                    choose(voice);
                    return;
                }
                Thread t = new Thread(() -> {
                    boolean ok = piper.installVoice(voice, (f, done, total, speed) -> Platform.runLater(() ->
                            act.setText(I18n.t("voice.downloading2", "done", Util.humanBytes(done)))));
                    Platform.runLater(() -> {
                        if (ok) choose(voice);
                        else refresh();
                    });
                }, "voice-download");
                t.setDaemon(true);
                t.start();
            });
            HBox row = new HBox(8, name, gender, langs, size, act);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setNodeOrientation(javafx.geometry.NodeOrientation.LEFT_TO_RIGHT);
            voices.getChildren().add(row);
        }
        Label voicesNote = new Label(I18n.t("voice.voices.note"));
        voicesNote.getStyleClass().add("dim");
        voicesNote.setWrapText(true);
        Label testState = new Label(testMessage);
        testState.getStyleClass().add("dim");
        testState.setWrapText(true);
        Button testAr = new Button(I18n.t("voice.test.ar"));
        testAr.setDisable(!svc().canSpeak());
        testAr.setOnAction(e -> testSentence("ar", testState));
        Button testEn = new Button(I18n.t("voice.test.en"));
        testEn.setDisable(!svc().canSpeak());
        testEn.setOnAction(e -> testSentence("en", testState));
        HBox tests = new HBox(8, testAr, testEn);
        tests.setAlignment(Pos.CENTER_LEFT);
        Label testNote = new Label(I18n.t("voice.test.note"));
        testNote.getStyleClass().add("dim");
        testNote.setWrapText(true);
        // The answer to a test is written above the buttons, so it is on screen without scrolling to find it.
        voices.getChildren().addAll(voicesNote, testState, tests, testNote);
        // The Egyptian model: a second engine, one voice, kept because it is the only Egyptian one. It is optional and
        // says what it needs, and the eight voices above work without it.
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
        Region licenceRow = Paragraph.of(I18n.t("voice.licenceLine", "licence", models.manifest().license,
                "source", models.manifest().baseModel), "dim");
        Button install = new Button(models.installed() ? I18n.t("voice.verify") : I18n.t("voice.download"));
        // No Linux Python and torch on this platform means no Egyptian engine, so the button says so instead of
        // starting a 292.8 MB download that cannot run.
        install.setDisable(!models.supportedHere());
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
        if (!models.supportedHere()) {
            Region platformNote = Paragraph.of(I18n.t("voice.problem.platform",
                    "platform", com.ryxo.ai.engine.RuntimeCatalog.platformId()), "dim");
            speech.getChildren().add(platformNote);
        }
        Region speechLimit = Paragraph.of(I18n.t("voice.limit",
                "files", Util.humanBytes(models.manifest().totalBytes()),
                "runtime", Util.humanBytes(com.ryxo.ai.install.InstallPlan.PORTABLE_PYTHON_BYTES),
                "total", Util.humanBytes(models.manifest().totalBytes() + com.ryxo.ai.install.InstallPlan.PORTABLE_PYTHON_BYTES)), "dim");
        Region review = Paragraph.of(I18n.t("voice.engineReview"), "dim");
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

        list.getChildren().addAll(mic, out, playing, voices, speech, wake);
        restore(keep);
    }

    /** Selects a voice: it is what Lisa speaks with, and who she is follows it. */
    private void choose(VoiceProfile p) {
        App.settings.set("voice.profile", p.id);
        com.ryxo.ai.chat.Persona.useVoiceProfile(p.id);
        com.ryxo.ai.chat.Persona.set(p.persona);
        refresh();
        // The greeting is said in a language the chosen voice actually reads: an English voice asked for the Arabic
        // greeting would refuse it, and a selection that answers with silence looks broken.
        final VoiceProfile voice = p;
        final String language = p.reads("ar") ? "ar" : "en";
        final String line = language.equals("ar") ? "أهلاً بك. أنا ليزا."
                : "Hello. I am Lisa.";
        Thread t = new Thread(() -> {
            try {
                svc().voices().speak(line, voice, language);
            } catch (Exception ignored) {
                // The page already states why a voice cannot speak; a preview never replaces that with a dialog.
            }
        }, "ryxo-voice-preview");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Says one known sentence in Arabic or in English with the chosen voice, and states what it did. A voice that does
     * not read that language is refused in words on the page, with the reason, instead of making noise.
     */
    private void testSentence(String language, Label state) {
        VoiceProfile p = VoiceProfile.byId(App.settings.getString("voice.profile", VoiceProfile.defaultId()));
        String want = language.equals("ar") ? I18n.t("voice.test.arabic") : I18n.t("voice.test.english");
        if (p == null) {
            say(I18n.t("voice.test.none"), state);
            return;
        }
        if (!p.reads(language)) {
            VoiceProfile other = VoiceProfile.firstReading(language);
            say(I18n.t("voice.test.cannot", "name", p.name, "langs", p.languagesText(), "want", want)
                    + (other == null ? "" : " " + I18n.t("voice.test.tryInstead", "name", other.name)), state);
            com.ryxo.ai.core.Log.info("voice", "test refused: " + p.id + " reads " + p.languagesText()
                    + " only, the " + language + " sentence was not spoken");
            return;
        }
        if (!svc().voices().voiceInstalled(p)) {
            say(I18n.t("voice.test.notDownloaded", "name", p.name), state);
            return;
        }
        final String sentence = language.equals("ar")
                ? "أهلاً بك. أنا ليزا، وهذا اختبار للصوت العربي."
                : "Hello. I am Lisa, and this is a test of the English voice.";
        say(I18n.t("voice.test.working", "name", p.name, "want", want), state);
        Thread t = new Thread(() -> {
            String result;
            try {
                java.nio.file.Path wav = svc().voices().synthesize(sentence, p, language);
                result = I18n.t("voice.test.done", "name", p.name, "want", want, "file", wav.getFileName().toString());
                // The file is the evidence and it exists by now. Playback is a separate step: a machine with no
                // speaker must not turn a successful synthesis into "the test could not run".
                try {
                    com.ryxo.ai.voice.tts.AudioOut.play(wav, () -> true);
                } catch (Exception played) {
                    result = result + " " + I18n.t("voice.test.unplayed", "error", String.valueOf(played.getMessage()));
                }
            } catch (Exception ex) {
                result = I18n.t("voice.test.failed", "error", String.valueOf(ex.getMessage()));
            }
            String line = result;
            Platform.runLater(() -> say(line, state));
        }, "ryxo-voice-test");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Every press of a test button ends with a sentence on the page, whatever happened: it is kept for the next rebuild
     * as well, so a message cannot be lost because the page redrew under it.
     */
    private void say(String message, Label label) {
        testMessage = message == null ? "" : message;
        if (label != null) label.setText(testMessage);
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
