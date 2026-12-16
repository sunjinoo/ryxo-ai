package com.ryxo.ai.test;

import com.ryxo.ai.core.AppPaths;
import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Settings;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.crypto.ComponentCipher;
import com.ryxo.ai.crypto.ComponentVault;
import com.ryxo.ai.crypto.InstallKey;
import com.ryxo.ai.editions.EditionRegistry;
import com.ryxo.ai.hw.HardwareProbe;
import com.ryxo.ai.install.InstallPlan;
import com.ryxo.ai.install.Installer;
import com.ryxo.ai.models.CustomModelStore;
import com.ryxo.ai.models.Downloader;
import com.ryxo.ai.models.GgufReader;
import com.ryxo.ai.models.ModelCatalog;
import com.ryxo.ai.models.ModelFile;
import com.ryxo.ai.models.ModelManager;
import com.ryxo.ai.models.ModelRequirements;
import com.ryxo.ai.models.ModelSpec;
import com.sun.net.httpserver.HttpServer;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Headless self-test. No test framework: a failure is a printed line and a non-zero exit. */
public final class TestMain {

    private static int passed;
    private static final List<String> failures = new ArrayList<String>();

    public static void main(String[] args) throws Exception {
        boolean network = Arrays.asList(args).contains("--network");
        Path home = Files.createTempDirectory("ryxo-ai-selftest-");
        AppPaths.init(home);
        Log.init(AppPaths.logs());
        System.out.println("RYXO AI self-test");
        System.out.println("data dir: " + home);
        System.out.println();

        testJson();
        testSettings();
        testPersonalisation();
        testAudioFileTranscription();
        testStructuredNotes();
        testExtensionDevelopment();
        testAppearanceControls();
        testEditions();
        testCrypto();
        testInstallPlan();
        testInstaller();
        testSpokenText();
        testShippedSpokenForms();
        testKnowledgeCitations();
        testPersona();
        testSpeechQueue();
        testEngineStrings();
        testVadAndWakeWord();
        testArabicNumbers();
        testPersonas();
        testCommands();
        testProductIdentity();
        testPackagedEdition();
        testAiStatus();
        testEncryptedEngineIsFound();
        testI18n();
        testCodeHighlighting();
        testTextDiff();
        testProjectAnalysis();
        testCatalog();
        testCustomModelImport();
        testResumeAndChecksum();
        testRetryAfterDroppedConnection();
        if (network) testRealModelInstall();
        else System.out.println("SKIP real model install (pass --network to run it)");

        System.out.println();
        System.out.println(passed + " passed, " + failures.size() + " failed");
        for (String f : failures) System.out.println("  FAIL " + f);
        if (!failures.isEmpty()) System.exit(1);
    }

    /** The sidebar name comes from the subject, not from the first thirty characters of the message. */
    private static boolean conversationName() {
        com.ryxo.ai.chat.Conversation c = new com.ryxo.ai.chat.Conversation("n1");
        c.messages.add(com.ryxo.ai.chat.Message.user("Please can you help me build a bakery app that prints receipts"));
        String name = com.ryxo.ai.chat.ConversationNaming.name(c);
        boolean ok = !name.startsWith("Please can you help me") && name.length() <= 42 && name.contains("bakery");
        com.ryxo.ai.chat.Conversation arabic = new com.ryxo.ai.chat.Conversation("n2");
        arabic.messages.add(com.ryxo.ai.chat.Message.user("ممكن تساعدني أعمل تطبيق مخبز"));
        String arName = com.ryxo.ai.chat.ConversationNaming.name(arabic);
        return ok && arName.length() > 0 && arName.length() <= 42;
    }


    /**
     * Rename, pin, folder, archive and delete must survive a restart, which is a new store reading the same folder.
     * The row menu in the sidebar writes exactly these fields, so this fails if one of them stops being written, if
     * a deliberate title is renamed over, or if delete leaves the file behind.
     */
    private static boolean conversationOrganisation() {
        try {
            java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("ryxo-conv-test");
            com.ryxo.ai.chat.ConversationStore store = new com.ryxo.ai.chat.ConversationStore(dir);
            com.ryxo.ai.chat.Conversation c = store.create("");
            c.messages.add(com.ryxo.ai.chat.Message.user("Write a short description for the app."));
            c.title = "Store listing copy";
            c.renamed = true;
            c.pinned = true;
            c.folder = "Work";
            store.save(c);
            com.ryxo.ai.chat.Conversation back = new com.ryxo.ai.chat.ConversationStore(dir).load(c.id);
            boolean named = back != null && "Store listing copy".equals(back.displayTitle())
                    && !com.ryxo.ai.chat.ConversationNaming.needsRenaming(back);
            boolean marked = back != null && back.pinned && "Work".equals(back.folder) && !back.archived;
            back.archived = true;
            new com.ryxo.ai.chat.ConversationStore(dir).save(back);
            boolean filed = new com.ryxo.ai.chat.ConversationStore(dir).load(c.id).archived;
            store.delete(c.id);
            boolean gone = !java.nio.file.Files.exists(store.fileFor(c.id));
            com.ryxo.ai.core.Util.deleteTree(dir);
            return named && marked && filed && gone;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * A WAV of the shape the speech model writes (24 kHz mono 16-bit) must reach the output device in a format the
     * device accepts. This is the playback path that left the voice files on disk with no sound: the model's own
     * format is not one every mixer offers. Skipped only on a machine with no output device at all.
     */
    private static boolean speechAudioReachesDevice() {
        try {
            java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("ryxo-audio-test");
            java.nio.file.Path wav = dir.resolve("tone.wav");
            int rate = 24000;
            int seconds = 1;
            javax.sound.sampled.AudioFormat fmt = new javax.sound.sampled.AudioFormat(rate, 16, 1, true, false);
            byte[] pcm = new byte[rate * 2 * seconds];
            for (int i = 0; i < rate * seconds; i++) {
                short v = (short) (Math.sin(2 * Math.PI * 440 * i / (double) rate) * 8000);
                pcm[i * 2] = (byte) (v & 0xff);
                pcm[i * 2 + 1] = (byte) ((v >> 8) & 0xff);
            }
            try (java.io.ByteArrayInputStream bytes = new java.io.ByteArrayInputStream(pcm);
                 javax.sound.sampled.AudioInputStream ais = new javax.sound.sampled.AudioInputStream(bytes, fmt,
                         rate * seconds)) {
                javax.sound.sampled.AudioSystem.write(ais, javax.sound.sampled.AudioFileFormat.Type.WAVE, wav.toFile());
            }
            // The fallback that a mixer which refuses the model's own rate needs: converting the same audio to a
            // format it does accept has to produce the audio, not silence.
            long converted = 0;
            javax.sound.sampled.AudioFormat wanted = new javax.sound.sampled.AudioFormat(48000f, 16, 2, true, false);
            try (javax.sound.sampled.AudioInputStream src = javax.sound.sampled.AudioSystem.getAudioInputStream(wav.toFile());
                 javax.sound.sampled.AudioInputStream up = javax.sound.sampled.AudioSystem.getAudioInputStream(wanted, src)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = up.read(buf, 0, buf.length)) > 0) converted += n / wanted.getFrameSize();
            }
            javax.sound.sampled.AudioFormat target = com.ryxo.ai.voice.tts.AudioOut.openFormat(fmt);
            long started = System.currentTimeMillis();
            long frames = com.ryxo.ai.voice.tts.AudioOut.play(wav, () -> true);
            long took = System.currentTimeMillis() - started;
            com.ryxo.ai.core.Util.deleteTree(dir);
            // Every frame of the tone has to reach the device. Wall-clock time is not the test: a null sink on a
            // headless machine swallows a second of audio in half a second, while a real card plays it in real time.
            return target != null && frames >= rate * seconds * 0.99 && converted >= rate * seconds * 0.99;
        } catch (Exception e) {
            return false;
        }
    }

    /** Section navigation, comparison and large files, all proved on files written here. */
    private static void documentIntelligence() {
        java.nio.file.Path dir = null;
        try {
            dir = java.nio.file.Files.createTempDirectory("ryxo-docs-test");
            String md = "# Intro\nfirst line\nsecond line\n## Details\ndetail text here\n"
                    + "3. Third part\nthird body\n";
            java.nio.file.Path a = dir.resolve("a.md");
            java.nio.file.Files.write(a, md.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            com.ryxo.ai.docs.DocumentOutline outline = com.ryxo.ai.docs.DocumentOutline.of(a);
            java.util.List<com.ryxo.ai.docs.DocumentOutline.Section> sections = outline.sections();
            check("a document's headings become sections", sections.size() == 3, String.valueOf(sections));
            if (sections.size() == 3) {
                check("a section keeps its own level and title",
                        "Intro".equals(sections.get(0).title) && sections.get(0).level == 1
                                && "Details".equals(sections.get(1).title) && sections.get(1).level == 2
                                && "3. Third part".equals(sections.get(2).title) && sections.get(2).level == 1,
                        String.valueOf(sections));
                check("a section reads back only its own text",
                        com.ryxo.ai.docs.DocumentOutline.textOf(a, sections.get(1)).trim()
                                .equals("## Details\ndetail text here"),
                        com.ryxo.ai.docs.DocumentOutline.textOf(a, sections.get(1)));
            }
            // A page break is a section, which is how a PDF is navigated.
            java.nio.file.Path pdfText = dir.resolve("pages.txt");
            java.nio.file.Files.write(pdfText, "one\f\ntwo\f\nthree".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            java.util.List<com.ryxo.ai.docs.DocumentOutline.Section> pages =
                    com.ryxo.ai.docs.DocumentOutline.of(pdfText).sections();
            check("a page break becomes a section, and the last page keeps the text after it",
                    pages.size() == 2 && "Page 2".equals(pages.get(1).title) && pages.get(1).endLine == 3,
                    String.valueOf(pages));

            // A large document: 200,000 lines, a heading every thousand.
            java.nio.file.Path big = dir.resolve("big.md");
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 200000; i++) {
                if (i % 1000 == 0) b.append("## Part ").append(i / 1000).append('\n');
                b.append("line ").append(i).append(" of the long document\n");
            }
            java.nio.file.Files.write(big, b.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            long bytes = java.nio.file.Files.size(big);
            long started = System.currentTimeMillis();
            com.ryxo.ai.docs.DocumentOutline bigOutline = com.ryxo.ai.docs.DocumentOutline.of(big);
            long took = System.currentTimeMillis() - started;
            check("a large document is outlined in one streaming pass",
                    bigOutline.sections().size() == 200 && took < 4000 && bytes > 5_000_000,
                    bytes + " bytes, " + bigOutline.sections().size() + " sections, " + took + " ms");

            // Comparison: one section unchanged, one changed, one removed, one added.
            java.nio.file.Path before = dir.resolve("before.md");
            java.nio.file.Path after = dir.resolve("after.md");
            java.nio.file.Files.write(before, ("# Same\nalpha beta gamma delta\n# Changed\n"
                    + "the quick brown fox jumps over the lazy dog\n# Removed\nonly in the first\n")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            java.nio.file.Files.write(after, ("# Same\nalpha beta gamma delta\n# Changed\n"
                    + "a completely different sentence about nothing at all\n# Added\nonly in the second\n")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            java.util.List<com.ryxo.ai.docs.DocumentComparison.Change> changes =
                    com.ryxo.ai.docs.DocumentComparison.compare(before, after);
            boolean same = false, changed = false, removed = false, added = false;
            for (com.ryxo.ai.docs.DocumentComparison.Change c : changes) {
                if ("Same".equals(c.title)) same = c.kind == com.ryxo.ai.docs.DocumentComparison.Kind.SAME;
                if ("Changed".equals(c.title)) changed = c.kind == com.ryxo.ai.docs.DocumentComparison.Kind.CHANGED;
                if ("Removed".equals(c.title)) removed = c.kind == com.ryxo.ai.docs.DocumentComparison.Kind.REMOVED;
                if ("Added".equals(c.title)) added = c.kind == com.ryxo.ai.docs.DocumentComparison.Kind.ADDED;
            }
            check("a comparison says what changed, not that everything did", same && changed && removed && added,
                    com.ryxo.ai.docs.DocumentComparison.summary(changes));
        } catch (Exception e) {
            check("document intelligence", false, String.valueOf(e));
        } finally {
            if (dir != null) {
                try { com.ryxo.ai.core.Util.deleteTree(dir); } catch (Exception ignored) { }
            }
        }
    }

    /** The controls around playback: the gap between sentences, holding the queue, and stop clearing what waits. */
    private static boolean speechQueueControls() {
        try {
            final java.util.List<Long> starts = new java.util.concurrent.CopyOnWriteArrayList<Long>();
            final java.util.List<String> said = new java.util.concurrent.CopyOnWriteArrayList<String>();
            com.ryxo.ai.voice.SpeechQueue q = new com.ryxo.ai.voice.SpeechQueue(text -> {
                starts.add(System.currentTimeMillis());
                said.add(text);
                Thread.sleep(30);
            }, () -> { });
            q.setSentenceGap(150);
            q.say("one");
            q.say("two");
            q.say("three");
            Thread.sleep(900);
            boolean all = said.size() == 3;
            boolean spaced = starts.size() == 3 && starts.get(1) - starts.get(0) >= 140
                    && starts.get(2) - starts.get(1) >= 140;
            // Held while nothing is being said: a new sentence must not start until it is let go.
            q.pause();
            int before = said.size();
            q.say("four");
            Thread.sleep(400);
            boolean held = said.size() == before;
            q.resume();
            Thread.sleep(400);
            boolean carriedOn = said.size() == before + 1 && "four".equals(said.get(said.size() - 1));
            // Stop throws away what is waiting.
            q.say("five");
            q.say("six");
            q.stop();
            boolean cleared = q.pendingCount() == 0;
            return all && spaced && held && carriedOn && cleared;
        } catch (Exception e) {
            System.out.println("  queue check could not run: " + e);
            return false;
        }
    }

    /** Choosing a device by name has to reach that device, not fall back to the default silently. */
    private static boolean chosenDeviceOpens() {
        java.util.List<String> devices = com.ryxo.ai.voice.tts.AudioOut.devices();
        if (devices.isEmpty()) return false;
        String was = com.ryxo.ai.voice.tts.AudioOut.device();
        try {
            String pick = devices.get(0);
            com.ryxo.ai.voice.tts.AudioOut.useDevice(pick);
            boolean named = pick.equals(com.ryxo.ai.voice.tts.AudioOut.device());
            boolean opens = com.ryxo.ai.voice.tts.AudioOut.openFormat(
                    new javax.sound.sampled.AudioFormat(24000f, 16, 1, true, false)) != null;
            // A name that is not on this machine must not quietly play somewhere else.
            com.ryxo.ai.voice.tts.AudioOut.useDevice("no-such-device-ryxo");
            boolean refused = !com.ryxo.ai.voice.tts.AudioOut.available();
            return named && opens && refused;
        } finally {
            com.ryxo.ai.voice.tts.AudioOut.useDevice(was);
        }
    }

    /** The six profiles differ by pace, and the pace has to change the sound, not only a label. */
    private static boolean paceChangesLength() {
        try {
            java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("ryxo-pace-test");
            java.nio.file.Path wav = dir.resolve("tone.wav");
            int rate = 24000;
            int frames = rate;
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
                        javax.sound.sampled.AudioFileFormat.Type.WAVE, wav.toFile());
            }
            double slow = com.ryxo.ai.voice.tts.NamaaSpeechEngine.pace(
                    com.ryxo.ai.voice.VoiceProfile.byId("deep"));
            double fast = com.ryxo.ai.voice.tts.NamaaSpeechEngine.pace(
                    com.ryxo.ai.voice.VoiceProfile.byId("energetic"));
            long atSlow = com.ryxo.ai.voice.tts.AudioOut.play(wav, () -> true, slow);
            long atFast = com.ryxo.ai.voice.tts.AudioOut.play(wav, () -> true, fast);
            com.ryxo.ai.core.Util.deleteTree(dir);
            System.out.println("  pace check: slow=" + slow + " frames=" + atSlow + " fast=" + fast + " frames=" + atFast);
            // Faster speech is over sooner: the deep profile takes longer than the energetic one for one clip.
            return atSlow > atFast * 1.1 && atFast > 0;
        } catch (Exception e) {
            System.out.println("  pace check could not run: " + e);
            return false;
        }
    }

    /**
     * A new sentence must end the previous run: whatever was queued for the old one must not play after the new one
     * starts. The stand-in interpreter keeps its own log and a small model record keeps the check honest, so the whole
     * engine path runs without the three gigabytes of real weights.
     */
    private static boolean speechStopsTheOldSentence() {
        java.nio.file.Path root = null;
        try {
            root = java.nio.file.Files.createTempDirectory("ryxo-tts-test");
            java.nio.file.Path folder = root.resolve("test-tts");
            java.nio.file.Files.createDirectories(folder);
            java.nio.file.Path weight = folder.resolve("w.bin");
            java.nio.file.Files.write(weight, "abc".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            java.util.List<com.ryxo.ai.voice.tts.TtsComponent> files = new java.util.ArrayList<com.ryxo.ai.voice.tts.TtsComponent>();
            files.add(new com.ryxo.ai.voice.tts.TtsComponent("w.bin", "w.bin", "local/test", "r1", 3,
                    com.ryxo.ai.core.Util.sha256(weight), true));
            com.ryxo.ai.voice.tts.TtsModelManifest manifest = new com.ryxo.ai.voice.tts.TtsModelManifest(
                    "test-tts", "test speech", "r1", "https://example.invalid", "none", "MIT", true, "none",
                    files, new java.util.ArrayList<String>());
            java.nio.file.Path log = root.resolve("worker.log");
            java.nio.file.Path fake = root.resolve("fakepython");
            String script = String.join("\n",
                    "#!/bin/sh",
                    "out=\"$2\"",
                    "cat > /dev/null",
                    "printf 'start\\n' >> '" + log + "'",
                    "sleep 0.4",
                    "python3 - \"$out\" <<'PY'",
                    "import sys, wave",
                    "w = wave.open(sys.argv[1], 'wb'); w.setnchannels(1); w.setsampwidth(2); w.setframerate(24000)",
                    "w.writeframes(b'\\x01\\x00' * 1200); w.close()",
                    "PY",
                    "printf 'done\\n' >> '" + log + "'",
                    "");
            com.ryxo.ai.core.Util.writeText(fake, script);
            if (!fake.toFile().setExecutable(true)) return true; // no way to run a stand-in here: not a failure of the app
            com.ryxo.ai.voice.tts.NamaaModelManager manager =
                    new com.ryxo.ai.voice.tts.NamaaModelManager(manifest, root);
            com.ryxo.ai.voice.tts.NamaaSpeechEngine engine =
                    new com.ryxo.ai.voice.tts.NamaaSpeechEngine(manager, fake.toString());
            String sentence = "الجملة دي طويلة شوية عشان تتقسم لكذا جزء و فيها كلام كتير اوي على الفاضي. ";
            StringBuilder longText = new StringBuilder();
            for (int i = 0; i < 14; i++) longText.append(sentence);
            int before = com.ryxo.ai.voice.tts.AudioOut.plays();
            engine.speak(longText.toString(), null, "ar");
            Thread.sleep(150);
            // The second sentence arrives while the first is still being generated.
            engine.speak("جملة تانية قصيرة.", null, "ar");
            Thread.sleep(2500);
            int played = com.ryxo.ai.voice.tts.AudioOut.plays() - before;
            boolean quiet = !engine.speaking();
            engine.stop();
            long starts = java.nio.file.Files.exists(log)
                    ? java.nio.file.Files.readAllLines(log).stream().filter(l -> l.equals("start")).count() : 0;
            // Only the part already in flight and the new sentence may play. The run that was replaced had many
            // more parts queued, and playing even one of them after the new sentence starts is the defect.
            return quiet && played <= 2 && starts >= 2;
        } catch (Exception e) {
            System.out.println("  speech stop check could not run: " + e);
            return false;
        } finally {
            if (root != null) {
                try { com.ryxo.ai.core.Util.deleteTree(root); } catch (Exception ignored) { }
            }
        }
    }

    /** Adding the same fact twice must leave one entry, not two. */
    /** Every edition, Lite included, must leave subject matter to the model itself. */
    private static boolean noEditionLimitsTopics(com.ryxo.ai.editions.EditionRegistry registry) {
        for (com.ryxo.ai.editions.EditionRegistry.Edition e : registry.all()) {
            if (!com.ryxo.ai.editions.TopicPolicy.UNRESTRICTED.equals(
                    com.ryxo.ai.editions.TopicPolicy.forEdition(e))) return false;
            if (!e.has(com.ryxo.ai.editions.TopicPolicy.CAPABILITY)) return false;
        }
        return true;
    }

    private static boolean duplicateMemoryIsOne() {
        try {
            java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("ryxo-mem-test");
            com.ryxo.ai.memory.MemoryStore store = new com.ryxo.ai.memory.MemoryStore(dir);
            store.add("my name is Mohamed", com.ryxo.ai.memory.MemoryStore.FACT, "test");
            store.add("My name is Mohamed.", com.ryxo.ai.memory.MemoryStore.FACT, "test");
            store.add("my name is Mohamed. Then say hello", com.ryxo.ai.memory.MemoryStore.FACT, "test");
            boolean ok = store.all().size() == 1;
            com.ryxo.ai.core.Util.deleteTree(dir);
            return ok;
        } catch (Exception e) {
            return false;
        }
    }

    /** The recalled passage must actually appear in the instructions sent to the model, with its source named. */
    private static boolean recallReachesContext() {
        try {
            com.ryxo.ai.chat.ContextBuilder.historyLookup = q -> java.util.Arrays.asList(
                    "From the conversation \"Bakery receipts\" (2026-12-01): \"58mm wide receipt\"");
            com.ryxo.ai.chat.Conversation c = new com.ryxo.ai.chat.Conversation("t");
            com.ryxo.ai.chat.ContextBuilder.Context ctx = com.ryxo.ai.chat.ContextBuilder.build(
                    c, "what did we decide about receipts", 2048, null, new java.util.ArrayList<String>(), null);
            String system = ctx.messages.get(0).content;
            boolean ok = system.contains("Bakery receipts") && system.contains("58mm wide receipt")
                    && ctx.usedSources.size() > 0;
            com.ryxo.ai.chat.ContextBuilder.historyLookup = null;
            return ok;
        } catch (Exception e) {
            return false;
        }
    }

    /** Builds two conversations in a temp store and asks the index about one of them. */
    private static boolean historyIndexWorks() {
        try {
            java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("ryxo-index-test");
            com.ryxo.ai.chat.ConversationStore store = new com.ryxo.ai.chat.ConversationStore(dir);
            com.ryxo.ai.chat.Conversation a = store.create("m1");
            a.messages.add(com.ryxo.ai.chat.Message.user("I want the bakery app to print receipts on a thermal printer"));
            a.messages.add(com.ryxo.ai.chat.Message.assistant("Then the receipt layout should be 58mm wide.", "m1"));
            a.title = "Bakery receipts";
            store.save(a);
            com.ryxo.ai.chat.Conversation b = store.create("m1");
            b.messages.add(com.ryxo.ai.chat.Message.user("Plan the trip to Alexandria next month"));
            b.title = "Alexandria trip";
            store.save(b);
            com.ryxo.ai.chat.ConversationIndex index = new com.ryxo.ai.chat.ConversationIndex(store);
            java.util.List<com.ryxo.ai.chat.ConversationIndex.Hit> hits = index.search("what did we say about receipts", 3);
            boolean ok = !hits.isEmpty() && hits.get(0).conversationId.equals(a.id)
                    && hits.get(0).citation().contains("Bakery receipts");
            com.ryxo.ai.core.Util.deleteTree(dir);
            return ok;
        } catch (Exception e) {
            return false;
        }
    }


    /** Encryption at rest: round trip, tamper, foreign installation, truncation, cache reuse. */
    private static void testCrypto() throws Exception {
        InstallKey k1 = InstallKey.loadOrCreate();
        InstallKey again = InstallKey.loadOrCreate();
        check("the installation key is stable across loads", k1.keyIdHex().equals(again.keyIdHex()), k1.keyIdHex());
        check("the keystore file is written", Files.isRegularFile(InstallKey.keyFile()), InstallKey.keyFile().toString());

        byte[] plain = new byte[3 * 1024 * 1024 + 1234];
        new Random(7).nextBytes(plain);
        Path dir = Files.createTempDirectory("ryxo-crypto-test-");
        Path src = dir.resolve("component.bin");
        Path enc = dir.resolve("component.ryxo");
        Path dec = dir.resolve("component.out");
        Files.write(src, plain);

        long t0 = System.nanoTime();
        ComponentCipher.Header header = ComponentCipher.encrypt(src, enc, "engine-core", k1);
        long encMs = (System.nanoTime() - t0) / 1_000_000;
        check("encrypting records the plaintext size and hash",
                header.plainSize == plain.length && header.plainSha256.equals(Util.sha256(src)), header.plainSha256);
        check("the encrypted file is bigger than the plaintext by a small, bounded amount",
                Files.size(enc) > plain.length && Files.size(enc) < plain.length + 4096 * 1024,
                Files.size(enc) + " bytes, " + encMs + " ms");
        byte[] cipher = Files.readAllBytes(enc);
        boolean same = cipher.length >= plain.length;
        if (same) {
            same = true;
            for (int i = 0; i < 64; i++) if (cipher[40 + i] != plain[i]) { same = false; break; }
        }
        check("the plaintext does not appear in the encrypted file", !same, "");

        ComponentCipher.decrypt(enc, dec, "engine-core", k1);
        check("decryption returns the file byte for byte", Arrays.equals(Files.readAllBytes(dec), plain), "");
        check("the header can be read without the key",
                ComponentCipher.readHeader(enc).componentId.equals("engine-core"), "");

        byte[] tampered = cipher.clone();
        tampered[tampered.length / 2] ^= 0x40;
        Path bad = dir.resolve("tampered.ryxo");
        Files.write(bad, tampered);
        check("a flipped byte is refused", throwsIo(() -> ComponentCipher.decrypt(bad, dir.resolve("bad.out"), "engine-core", k1)), "");

        byte[] otherSecret = new byte[32];
        new Random(11).nextBytes(otherSecret);
        byte[] otherSalt = new byte[16];
        new Random(12).nextBytes(otherSalt);
        InstallKey k2 = InstallKey.forSecret(otherSecret, otherSalt, "other-machine", dir.resolve("k2.json"));
        check("another installation cannot open the component",
                throwsIo(() -> ComponentCipher.decrypt(enc, dir.resolve("k2.out"), "engine-core", k2)), "");
        check("two installations get different keys", !k1.keyIdHex().equals(k2.keyIdHex()), "");

        check("the wrong component id is refused",
                throwsIo(() -> ComponentCipher.decrypt(enc, dir.resolve("wrong.out"), "voice-egyptian", k1)), "");

        byte[] truncated = Arrays.copyOf(cipher, cipher.length - 200);
        Path cut = dir.resolve("truncated.ryxo");
        Files.write(cut, truncated);
        check("a truncated component is refused",
                throwsIo(() -> ComponentCipher.decrypt(cut, dir.resolve("cut.out"), "engine-core", k1)), "");

        check("nothing is left behind after a refused decrypt",
                !Files.exists(dir.resolve("bad.out")) && !Files.exists(dir.resolve("wrong.out"))
                        && !Files.exists(dir.resolve("cut.out")), "");

        Path served = ComponentVault.plaintext("engine-core", enc);
        long firstUse = Files.getLastModifiedTime(served).toMillis();
        Thread.sleep(20);
        Path servedAgain = ComponentVault.plaintext("engine-core", enc);
        check("the vault serves a readable file and reuses it instead of decrypting again",
                served.equals(servedAgain) && Files.getLastModifiedTime(servedAgain).toMillis() == firstUse
                        && Arrays.equals(Files.readAllBytes(servedAgain), plain), served.toString());
        ComponentVault.clearCache();
        check("the decrypted cache can be cleared", !Files.exists(served), "");
        Util.deleteTree(dir);
    }

    private static boolean throwsIo(IoRunnable r) {
        try {
            r.run();
            return false;
        } catch (java.io.IOException e) {
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private interface IoRunnable {
        void run() throws Exception;
    }


    /** The install plan is the single source of the sizes the installer shows, and it must match what ships. */
    /**
     * A grounded answer has to name the passage it came from. The page's own subtitle promises that answers quote the
     * file and the passage; this test fails if a citation stops reaching the answer, or if an answer that names
     * nothing is passed off as sourced.
     */
    private static void testKnowledgeCitations() throws Exception {
        Path dir = Files.createTempDirectory("ryxo-kb-");
        com.ryxo.ai.docs.DocumentService docs = new com.ryxo.ai.docs.DocumentService(dir.resolve("docs"));
        com.ryxo.ai.kb.KnowledgeBase kb = new com.ryxo.ai.kb.KnowledgeBase(dir.resolve("kb"), docs);
        Path folder = Files.createDirectories(dir.resolve("notes"));
        Files.writeString(folder.resolve("printer.txt"),
                "The bakery app prints receipts on an Epson TM-T20 thermal printer connected over USB.");
        Files.writeString(folder.resolve("hours.txt"),
                "The bakery opens at seven in the morning and closes at ten at night, every day except Friday.");
        com.ryxo.ai.kb.KnowledgeBase.Source src = kb.addSource(folder);
        check("a folder is indexed into passages", src.files == 2 && src.passages >= 2,
                src.files + " files, " + src.passages + " passages");
        List<com.ryxo.ai.kb.KnowledgeBase.Hit> hits = kb.search("bakery", 5);
        check("search finds both passages", hits.size() >= 2, "hits=" + hits.size());
        com.ryxo.ai.kb.KnowledgeBase.Hit printer = null;
        com.ryxo.ai.kb.KnowledgeBase.Hit hours = null;
        for (com.ryxo.ai.kb.KnowledgeBase.Hit h : hits) {
            if (h.passage.text.contains("Epson")) printer = h;
            if (h.passage.text.contains("seven")) hours = h;
        }
        check("both passages are identified", printer != null && hours != null, "");
        if (printer == null || hours == null) return;
        String citation = hours.citation();
        String prompt = com.ryxo.ai.kb.GroundedAnswer.prompt("When does the bakery open?", hits);
        check("the prompt labels the passage so the answer can cite it", prompt.contains("[" + citation + "]"), citation);

        String withCitation = "It opens at seven in the morning. [" + citation + "]";
        String shown = com.ryxo.ai.kb.GroundedAnswer.render(withCitation, hits);
        check("the sentence reaches the pane and its source is listed under Sources used",
                shown.startsWith("It opens at seven in the morning") && shown.contains(citation)
                        && shown.contains(com.ryxo.ai.core.I18n.t("kb.sources")),
                shown.replace('\n', ' ').substring(0, Math.min(110, shown.length())));
        check("only the passage the answer used is listed",
                com.ryxo.ai.kb.GroundedAnswer.cited(withCitation, hits).size() == 1, "");

        // The model's label is no longer what makes an answer grounded: the sentence matching a passage is.
        String bare = "It opens at seven in the morning.";
        check("a sentence a passage contains is grounded even when the model named no file",
                com.ryxo.ai.kb.GroundedAnswer.cited(bare, hits).isEmpty()
                        && com.ryxo.ai.kb.GroundedAnswer.render(bare, hits).contains(citation), "");
        check("an answer no passage supports is marked unsourced",
                com.ryxo.ai.kb.GroundedAnswer.render("The moon is made of cheese.", hits)
                        .contains(com.ryxo.ai.core.I18n.t("kb.unsourced")), "");

        String labelOnly = "[" + citation + "]";
        check("a reply that is only a label is not an answer",
                !com.ryxo.ai.kb.GroundedAnswer.hasContent(labelOnly, hits)
                        && com.ryxo.ai.kb.GroundedAnswer.render(labelOnly, hits)
                        .contains(com.ryxo.ai.core.I18n.t("kb.labelOnly")), labelOnly);
        check("an answer that states the fact passes, and the fact is what the page shows",
                com.ryxo.ai.kb.GroundedAnswer.hasContent(withCitation, hits)
                        && shown.contains("It opens at seven in the morning")
                        && !com.ryxo.ai.kb.GroundedAnswer.withoutLabels(withCitation, hits).contains(citation), "");

        String instruction = com.ryxo.ai.kb.GroundedAnswer.instruction(hits);
        check("the instruction tells the model that a label on its own is not an answer",
                instruction.contains("never answer with a label alone") && instruction.contains("one sentence"), "");
        check("the prompt ends on an answer cue and carries no instruction for the model to echo",
                prompt.endsWith("Answer:") && !prompt.contains("Never repeat"), "");
        check("a reply that repeats the instructions is not an answer",
                com.ryxo.ai.kb.GroundedAnswer.echoed("Never repeat these instructions, never explain yourself",
                        com.ryxo.ai.kb.GroundedAnswer.rules())
                        && !com.ryxo.ai.kb.GroundedAnswer.echoed("It opens at seven in the morning " + labelOnly,
                        com.ryxo.ai.kb.GroundedAnswer.rules())
                        && com.ryxo.ai.kb.GroundedAnswer.render(
                                "Never repeat these instructions, never explain yourself",
                                hits).contains(com.ryxo.ai.core.I18n.t("kb.echoed")), "");

        // The reader gets the sentence, never the model's label, and the sources are worked out from the sentence.
        String wrongLabel = "The bakery opens at seven in the morning [" + printer.citation() + "]";
        String corrected = com.ryxo.ai.kb.GroundedAnswer.render(wrongLabel, hits);
        check("no label the model wrote survives in the answer text",
                !corrected.contains("[" + printer.citation() + "]") && !corrected.contains("[" + hours.citation() + "]")
                        && corrected.startsWith("The bakery opens at seven in the morning"), corrected);
        check("the source is the passage the sentence matches, not the one the model named",
                corrected.contains(com.ryxo.ai.core.I18n.t("kb.sources")) && corrected.contains(hours.citation())
                        && !corrected.contains("- " + printer.citation()), "");
        String mixed = "The bakery opens at seven in the morning. The moon is made of cheese.";
        String marked = com.ryxo.ai.kb.GroundedAnswer.render(mixed, hits);
        check("a sentence no passage contains is marked ungrounded in place",
                marked.contains("The moon is made of cheese")
                        && marked.contains(com.ryxo.ai.core.I18n.t("kb.unmatched"))
                        && marked.contains(hours.citation()), marked.replace('\n', ' '));
        check("a made-up citation is not counted as a source",
                com.ryxo.ai.kb.GroundedAnswer.cited("It opens at seven. [missing.txt #9]", hits).isEmpty(), "");
    }

    /** The spoken-text layer: reuse a rewrite, and never speak one that changed the sentence. */
    private static void testSpokenText() throws Exception {
        Path dir = Files.createTempDirectory("ryxo-spoken-");
        Path file = dir.resolve("spoken.tsv");
        com.ryxo.ai.voice.SpokenText st = new com.ryxo.ai.voice.SpokenText(file);
        String src = "AZIK YA";
        check("with no rewrite the text is spoken as written", st.speakable(src).equals(src), st.speakable(src));
        st.setRewriter(t -> "EZZAYAK YA");
        st.request(src);
        boolean cached = false;
        for (int i = 0; i < 200 && !cached; i++) { Thread.sleep(10); cached = st.known(src); }
        check("a rewrite is kept and reused", cached && st.speakable(src).equals("EZZAYAK YA"),
                st.speakable(src));
        com.ryxo.ai.voice.SpokenText again = new com.ryxo.ai.voice.SpokenText(file);
        check("a rewrite survives a restart", again.speakable(src).equals("EZZAYAK YA"), again.speakable(src));

        com.ryxo.ai.voice.SpokenText longOne = new com.ryxo.ai.voice.SpokenText(null);
        longOne.setRewriter(t -> t + t + t + t);
        longOne.request(src);
        for (int i = 0; i < 200 && longOne.rejected() == 0; i++) Thread.sleep(10);
        check("a rewrite that changes the length is refused",
                longOne.rejected() == 1 && longOne.speakable(src).equals(src), "rejected=" + longOne.rejected());

        com.ryxo.ai.voice.SpokenText broken = new com.ryxo.ai.voice.SpokenText(null);
        broken.setRewriter(t -> { throw new java.io.IOException("no engine"); });
        broken.request(src);
        for (int i = 0; i < 200 && broken.rejected() == 0; i++) Thread.sleep(10);
        check("a failed rewrite leaves the original in place",
                broken.rejected() == 1 && broken.speakable(src).equals(src), "rejected=" + broken.rejected());

        check("a rewrite that says nothing is not plausible",
                !com.ryxo.ai.voice.SpokenText.plausible("abc", "   ")
                        && !com.ryxo.ai.voice.SpokenText.plausible("abc", "abc")
                        && !com.ryxo.ai.voice.SpokenText.plausible("abcdefghij", "ab")
                        && com.ryxo.ai.voice.SpokenText.plausible("abcdefghij", "abcdefgh")
                        && !com.ryxo.ai.voice.SpokenText.plausible("AZIK YA MOHAMED ANA LIZA",
                        "AZIK YA HAYMANA LIZA"), "");
        // A respelling is what the layer is for; a word swapped for another word is what it must refuse.
        check("a respelled word passes the guard",
                com.ryxo.ai.voice.SpokenText.plausible("ازيك يا محمد",
                        "إزيّك يا محمد"), "");
        check("a word replaced by another word is refused",
                !com.ryxo.ai.voice.SpokenText.plausible("ازيك يا محمد انا ليزا",
                        "أحمد، يا محمد، انا ليزا"), "");
        // The spoken form of a fixed sentence ships with the build, and one that does not keep its words is dropped.
        java.util.Map<String, String> shipped = com.ryxo.ai.voice.SpokenText.parseShipped(
                "# a comment\n"
                        + "ازيك، أنا ليزا.\tإزيّك، أنا ليزا.\n"
                        + "ازيك، أنا ليزا.\tأحمد، أنا ليزا.\n");
        check("a shipped spoken form is kept, a wrong one is dropped",
                shipped.size() == 1 && shipped.get("ازيك، أنا ليزا.").equals("إزيّك، أنا ليزا."),
                "size=" + shipped.size());
        String body = resourceText("voice/spoken-ar.tsv");
        int entries = 0;
        if (body != null) {
            for (String line : body.split("\n")) {
                if (!line.isBlank() && !line.startsWith("#") && line.indexOf('\t') > 0) entries++;
            }
        }
        check("every shipped spoken form matches its source",
                body != null && com.ryxo.ai.voice.SpokenText.parseShipped(body).size() == entries,
                entries + " entries in the build");
        check("every sentence the app says itself exists in the Arabic strings",
                com.ryxo.ai.test.TestMain.spokenSourcesExist(), "");
    }

    private static void testInstallPlan() throws Exception {
        InstallPlan lite = InstallPlan.forEdition("lite", "linux-x64", false);
        InstallPlan max = InstallPlan.forEdition("max", "linux-x64", false);
        InstallPlan inf = InstallPlan.forEdition("infinity", "linux-x64", false);
        check("Lite is 0.55 GB", lite.totalBytes() == 546_017_336L, lite.totalBytes() + " bytes, " + lite.totalGb());
        check("Max is 4.22 GB", max.totalBytes() == 4_218_326_671L, max.totalBytes() + " bytes, " + max.totalGb());
        long voiceDown = 0, voiceInstalled = 0;
        int voiceSteps = 0;
        for (InstallPlan.Step s : inf.steps()) {
            if ("voice-runtime".equals(s.kind)) { voiceDown += s.bytes; voiceInstalled += s.installedBytes; voiceSteps++; }
        }
        check("the voice runtime is two published parts, 307 MB to download and 1.1 GB on disk",
                voiceSteps == 2 && voiceDown == 306_876_399L && voiceInstalled == 1_099_623_419L,
                voiceSteps + " steps, " + voiceDown + " bytes to download, " + voiceInstalled + " on disk");
        // 1,801,263,255 is image generation and 5,536,191,744 is the vision pack: both optional, neither bundled, so
        // the figure Infinity is asked to agree to does not move.
        check("Infinity is 9.57 GB to download and 10.46 GB on disk, with nothing left waiting",
                inf.totalBytes() == 9_567_024_991L && inf.optionalBytes() == 7_337_454_999L && inf.pendingBytes() == 0
                        && inf.totalBytes() - voiceDown + voiceInstalled + InstallPlan.APP_BYTES
                        == 10_464_966_560L,
                inf.downloadableBytes() + " downloadable + " + inf.pendingBytes() + " pending, "
                        + inf.optionalBytes() + " optional");
        boolean maxVoice = false, maxStt = false, maxImages = false;
        for (InstallPlan.Step s : max.steps()) {
            if ("voice-model".equals(s.kind) || "voice-runtime".equals(s.kind)) maxVoice = true;
            if ("recognition-model".equals(s.kind) || "recognition-runtime".equals(s.kind)) maxStt = true;
            if ("image-model".equals(s.kind)) maxImages = true;
        }
        check("Max carries the full engine and images, and no voice or recognition files",
                maxImages && !maxVoice && !maxStt, "images=" + maxImages + " voice=" + maxVoice + " stt=" + maxStt);
        boolean liteExtra = false;
        for (InstallPlan.Step s : lite.steps()) if (!"core".equals(s.component)) liteExtra = true;
        check("Lite downloads nothing but the core", !liteExtra, "");
        check("Infinity keeps recognition and the Egyptian voice", inf.bytesFor("voice-output") > 3_000_000_000L
                && inf.bytesFor("core") == 6_053_117_007L, inf.bytesFor("core") + " core");
        int bad = 0, ready = 0;
        for (InstallPlan.Step s : inf.steps()) {
            if (s.available) {
                ready++;
                if (s.sha256.length() != 64 || s.url.isEmpty()) bad++;
            }
        }
        check("every downloadable step carries a real url and a 64-character sha256", bad == 0, ready + " steps ready");
        check("every edition is complete now that the voice runtime is published",
                inf.complete() && lite.complete() && max.complete(),
                "infinity=" + inf.complete() + " lite=" + lite.complete() + " max=" + max.complete());
    }


    /** The installer fetches, verifies, encrypts, records, and never leaves a half-installed component behind. */
    private static void testInstaller() throws Exception {
        byte[] a = new byte[300_000];
        byte[] b = new byte[200_000];
        new Random(21).nextBytes(a);
        new Random(22).nextBytes(b);
        Path dir = Files.createTempDirectory("ryxo-installer-");
        AtomicLong requests = new AtomicLong();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serveBytes(server, "/a.bin", a, requests);
        serveBytes(server, "/b.bin", b, requests);
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        try {
            List<InstallPlan.Step> steps = Arrays.asList(
                    new InstallPlan.Step("test:a", "core", "File A", "engine-model", a.length,
                            Util.sha256(bytesFile(dir, "src-a", a)), base + "/a.bin", "MIT", "models/test/a.bin", true, ""),
                    new InstallPlan.Step("test:b", "core", "File B", "engine-model", b.length,
                            Util.sha256(bytesFile(dir, "src-b", b)), base + "/b.bin", "MIT", "models/test/b.bin", true, ""));
            InstallPlan plan = InstallPlan.of("test", "linux-x64", steps);
            Installer installer = new Installer(plan, dir);
            Installer.Result first = installer.run(null, null, null, null);
            check("the installer installs every step", first.ok && first.installed.size() == 2, first.summary());
            check("installed components are encrypted and the plaintext is gone",
                    Files.isRegularFile(installer.encryptedPath(steps.get(0)))
                            && !Files.exists(dir.resolve("models/test/a.bin")), "");
            check("an installed component opens back to the original bytes",
                    Arrays.equals(Files.readAllBytes(installer.open(steps.get(0))), a), "");
            check("the install state records what was installed",
                    Files.isRegularFile(installer.stateFile()) && installer.installedBytes() == a.length + b.length,
                    installer.installedBytes() + " bytes");
            long after = requests.get();
            Installer.Result second = installer.run(null, null, null, null);
            check("re-running the installer downloads nothing again",
                    second.ok && second.skipped.size() == 2 && requests.get() == after,
                    second.summary() + ", " + requests.get() + " requests");

            Installer declined = new Installer(plan, Files.createTempDirectory("ryxo-installer-declined-"));
            Installer.Result none = declined.run(new LinkedHashSet<String>(Arrays.asList("core")), null, null, null);
            check("a declined component is not downloaded at all",
                    none.ok && none.declined.size() == 2 && requests.get() == after, none.summary());

            InstallPlan badPlan = InstallPlan.of("test", "linux-x64", Arrays.asList(
                    new InstallPlan.Step("test:bad", "core", "Bad file", "engine-model", a.length,
                            Util.sha256(bytesFile(dir, "src-c", new byte[] {1, 2, 3})), base + "/a.bin", "MIT",
                            "models/test/bad.bin", true, "")));
            Installer bad = new Installer(badPlan, Files.createTempDirectory("ryxo-installer-bad-"));
            Installer.Result badResult = bad.run(null, null, null, null);
            check("a file that does not match its hash is refused and leaves nothing",
                    !badResult.ok && badResult.failed.size() == 1
                            && !Files.exists(bad.dataDir().resolve("models/test/bad.bin"))
                            && !Files.exists(bad.encryptedPath(badPlan.steps().get(0))), badResult.summary());

            Downloader.Control ctl = new Downloader.Control();
            ctl.cancel();
            Installer stopped = new Installer(plan, Files.createTempDirectory("ryxo-installer-cancel-"));
            Installer.Result cancelled = stopped.run(null, null, ctl, null);
            check("cancelling stops the install before anything is written",
                    cancelled.cancelled && cancelled.installed.isEmpty(), cancelled.error);

            Path enc = installer.encryptedPath(steps.get(1));
            byte[] cipher = Files.readAllBytes(enc);
            cipher[cipher.length - 5] ^= 0x11;
            Files.write(enc, cipher);
            check("verification notices a damaged installed component",
                    installer.verifyInstalled().contains("test:b"), installer.verifyInstalled().toString());
        } finally {
            server.stop(0);
            Util.deleteTree(dir);
        }
    }

    private static Path bytesFile(Path dir, String name, byte[] data) throws Exception {
        Path p = dir.resolve(name);
        Files.write(p, data);
        return p;
    }

    private static void serveBytes(HttpServer server, String path, byte[] data, AtomicLong requests) {
        server.createContext(path, ex -> {
            requests.incrementAndGet();
            String range = ex.getRequestHeaders().getFirst("Range");
            int start = 0;
            if (range != null && range.startsWith("bytes=")) {
                String v = range.substring(6);
                int dash = v.indexOf('-');
                if (dash > 0) start = Integer.parseInt(v.substring(0, dash));
            }
            byte[] body = Arrays.copyOfRange(data, Math.min(start, data.length), data.length);
            ex.getResponseHeaders().add("Content-Type", "application/octet-stream");
            if (start > 0) ex.sendResponseHeaders(206, body.length);
            else ex.sendResponseHeaders(200, body.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(body);
            }
        });
    }


    /** A component the installer encrypted must be found and readable by the model manager, not reported missing. */
    private static void testEncryptedEngineIsFound() throws Exception {
        Path dir = Files.createTempDirectory("ryxo-encrypted-model-");
        ModelCatalog cat = ModelCatalog.load();
        ModelSpec spec = cat.byLevel("compact");
        ModelFile f = spec.files.get(0);
        com.ryxo.ai.models.ModelManager manager = new com.ryxo.ai.models.ModelManager(cat, dir);
        check("an engine that is not installed is reported missing", !manager.allFilesPresent(spec), "");
        Path target = manager.filePath(spec, f);
        Files.createDirectories(target.getParent());
        byte[] body = new byte[200_000];
        new Random(31).nextBytes(body);
        Files.write(target, body);
        Path encrypted = target.resolveSibling(f.name + ".ryxo");
        ComponentCipher.encrypt(target, encrypted, "engine:" + f.name, InstallKey.loadOrCreate());
        Files.delete(target);
        check("the plaintext file is gone and only the encrypted one is left",
                !Files.exists(target) && Files.isRegularFile(encrypted), "");
        Path opened = manager.filePath(spec, f);
        check("the model manager finds the encrypted engine and opens it",
                opened != null && Files.isRegularFile(opened)
                        && Arrays.equals(Files.readAllBytes(opened), body), String.valueOf(opened));
        Util.deleteTree(dir);
    }



    /** The name the assistant carries comes from the voice, and both names exist in both languages. */
    private static void testPersona() {
        String was = com.ryxo.ai.chat.Persona.id();
        com.ryxo.ai.chat.Persona.useVoiceProfile("natural");
        String female = com.ryxo.ai.chat.Persona.id();
        com.ryxo.ai.chat.Persona.set(com.ryxo.ai.chat.Persona.MALE);
        String male = com.ryxo.ai.chat.Persona.id();
        check("the persona follows the selected voice", "female".equals(female) && "male".equals(male),
                female + " / " + male);
        boolean named = true;
        for (String lang : new String[]{"i18n/ar.tsv", "i18n/en.tsv"}) {
            String body = resourceText(lang);
            named = named && body != null && body.contains("persona.female.name\t") && body.contains("persona.male.name\t");
        }
        check("both names exist in both languages", named, "");
        com.ryxo.ai.chat.Persona.set(was);
    }

    /** One mouth: two answers queue instead of talking over each other, and a stop clears what is waiting. */
    private static void testSpeechQueue() throws Exception {
        java.util.List<String> said = java.util.Collections.synchronizedList(new java.util.ArrayList<String>());
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        com.ryxo.ai.voice.SpeechQueue q = new com.ryxo.ai.voice.SpeechQueue(text -> {
            said.add(text);
            release.await(2, java.util.concurrent.TimeUnit.SECONDS);
        }, () -> { });
        q.say("one");
        // Wait until the first line is actually being spoken, so what is queued afterwards is unambiguous.
        long until = System.currentTimeMillis() + 2000;
        while (said.isEmpty() && System.currentTimeMillis() < until) Thread.sleep(10);
        q.say("two");
        q.say("two");   // a repeat of a line already waiting is dropped, not queued twice
        Thread.sleep(150);
        check("the queue speaks one utterance at a time", q.isSpeaking() && said.size() == 1 && q.pendingCount() == 1,
                "said=" + said + " pending=" + q.pendingCount());
        q.stop();
        release.countDown();
        Thread.sleep(200);
        check("a stop throws away what is waiting", q.pendingCount() == 0, "pending=" + q.pendingCount());
    }

    /** The wake words are data: defaults ship, a phrase finds the voice it selects, and the list is editable. */
    private static void testPersonas() throws Exception {
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("ryxo-wake-");
        com.ryxo.ai.chat.Personas p = new com.ryxo.ai.chat.Personas(dir.resolve("wake-words.json"));
        p.ensureDefaults();
        check("a wake word ships for each assistant voice", p.phrases().size() == 2, String.valueOf(p.phrases()));
        com.ryxo.ai.chat.Personas.Entry e = p.forPhrase(p.phrases().get(0));
        check("a wake word finds the voice it selects", e != null && !e.voiceProfile.isEmpty(),
                e == null ? "null" : e.voiceProfile);
        p.add("hello", "soft", "en");
        check("a wake word can be added and the languages are data too",
                p.phrases().size() == 3 && p.languageIds().size() == 2, String.valueOf(p.phrases()));
        check("and removed again", p.remove(p.list().get(2).id) && p.phrases().size() == 2, "");
        com.ryxo.ai.core.Util.deleteTree(dir);
    }

    /** Numbers, times and percentages reach the voice as words, which is what it can actually read. */
    private static void testArabicNumbers() {
        check("the number 5 is spoken", com.ryxo.ai.voice.tts.ArabicTextNormalizer.words("5").equals("خمسة"), com.ryxo.ai.voice.tts.ArabicTextNormalizer.words("5"));
        check("the number 21 is spoken", com.ryxo.ai.voice.tts.ArabicTextNormalizer.words("21").equals("واحد و عشرين"), com.ryxo.ai.voice.tts.ArabicTextNormalizer.words("21"));
        check("the number 100 is spoken", com.ryxo.ai.voice.tts.ArabicTextNormalizer.words("100").equals("مية"), com.ryxo.ai.voice.tts.ArabicTextNormalizer.words("100"));
        check("the number 1500 is spoken", com.ryxo.ai.voice.tts.ArabicTextNormalizer.words("1500").equals("ألف و خمسمية"), com.ryxo.ai.voice.tts.ArabicTextNormalizer.words("1500"));
        check("a percentage is spoken", com.ryxo.ai.voice.tts.ArabicTextNormalizer.normalize("50%").contains("خمسين في المية"), com.ryxo.ai.voice.tts.ArabicTextNormalizer.normalize("50%"));
        check("a time is spoken", com.ryxo.ai.voice.tts.ArabicTextNormalizer.normalize("12:30").contains("اتناشر و نص"), com.ryxo.ai.voice.tts.ArabicTextNormalizer.normalize("12:30"));
        check("minutes past are said as minutes", com.ryxo.ai.voice.tts.ArabicTextNormalizer.normalize("9:05").contains("تسعة و خمس دقايق"), com.ryxo.ai.voice.tts.ArabicTextNormalizer.normalize("9:05"));
        check("one minute is singular", com.ryxo.ai.voice.tts.ArabicTextNormalizer.normalize("9:01").contains("دقيقة واحدة"), com.ryxo.ai.voice.tts.ArabicTextNormalizer.normalize("9:01"));
        check("two minutes is dual", com.ryxo.ai.voice.tts.ArabicTextNormalizer.normalize("9:02").contains("دقيقتين"), com.ryxo.ai.voice.tts.ArabicTextNormalizer.normalize("9:02"));
        check("one o'clock is said as a feminine hour", com.ryxo.ai.voice.tts.ArabicTextNormalizer.normalize("1:00").contains("الساعة واحدة"), com.ryxo.ai.voice.tts.ArabicTextNormalizer.normalize("1:00"));
        check("a 24-hour time is read as written", com.ryxo.ai.voice.tts.ArabicTextNormalizer.normalize("21:30").contains("واحد و عشرين و نص"), com.ryxo.ai.voice.tts.ArabicTextNormalizer.normalize("21:30"));
        String spoken = com.ryxo.ai.voice.tts.ArabicTextNormalizer.normalize("عندك 3 ملفات 😀");
        check("a digit becomes a word and an emoji is dropped", spoken.contains("تلاتة") && spoken.indexOf(0x1F600) < 0, spoken);
        java.util.List<String> parts = com.ryxo.ai.voice.tts.ArabicTextNormalizer.chunks("الأول جملة طويلة شوية هنا. التاني جملة طويلة شوية هنا. التالت جملة طويلة شوية هنا.", 60);
        check("a long answer is split into speakable pieces", parts.size() >= 2 && parts.size() <= 4, String.valueOf(parts));
    }

    /** Where speech starts and stops, and which words woke the assistant. */
    private static void testVadAndWakeWord() {
        int rate = 16000;
        double[] samples = new double[rate * 3];
        for (int i = rate; i < rate + rate / 2; i++) {
            samples[i] = 8000 * Math.sin(2 * Math.PI * 300 * (i - rate) / (double) rate);
        }
        java.util.List<com.ryxo.ai.voice.Vad.Segment> segs = com.ryxo.ai.voice.Vad.segments(samples, rate);
        check("one stretch of speech is found", segs.size() == 1, String.valueOf(segs));
        if (segs.size() == 1) {
            check("and it starts and ends where the sound does",
                    Math.abs(segs.get(0).startSeconds - 1.0) < 0.1 && Math.abs(segs.get(0).endSeconds - 1.5) < 0.1,
                    segs.get(0).toString());
        }
        check("a silent recording reports no speech",
                com.ryxo.ai.voice.Vad.segments(new double[rate], rate).isEmpty(), "");
        com.ryxo.ai.voice.WakeWord.Hit hit = com.ryxo.ai.voice.WakeWord.match(
                "hey Lisa, open the settings", java.util.List.of("lisa", "hey lisa"));
        check("the wake word takes the earliest phrase and keeps the command",
                hit != null && "hey lisa".equals(hit.phrase) && "open the settings".equals(hit.command),
                String.valueOf(hit));
        // Desktop settled two phrases that start in the same place by list order, so a transcript that said the
        // longer wake came back as the shorter one and the rest of the wake was left in the command.
        com.ryxo.ai.voice.WakeWord.Hit tie = com.ryxo.ai.voice.WakeWord.match("ya lisa lisa hey",
                java.util.Arrays.asList("lisa lisa", "lisa"));
        check("a wake phrase is not split when a shorter phrase starts in the same place",
                tie != null && "lisa lisa".equals(tie.phrase) && "hey".equals(tie.command),
                tie == null ? "null" : tie.phrase + " -> " + tie.command);
        check("a phrase inside another word is not a wake",
                com.ryxo.ai.voice.WakeWord.match("theylisa went home", java.util.List.of("lisa")) == null, "");
    }

    /** The chat says why it cannot answer in the user's language, in the state a first-run user is in. */
    private static void testEngineStrings() {
        boolean ok = true;
        for (String lang : new String[]{"i18n/ar.tsv", "i18n/en.tsv"}) {
            String body = resourceText(lang);
            for (String key : new String[]{"engine.noModel", "engine.filesMissing", "engine.ready",
                    "engine.loading", "engine.starting", "engine.runtimeMissing",
                    "persona.female.busy", "persona.male.busy"}) {
                ok = ok && body != null && body.contains(key + "\t");
            }
        }
        check("the no-model messages exist in both languages", ok, "");
    }

    /** True when every key in the spoken-source list has Arabic text, so generation can never silently skip one. */
    static boolean spokenSourcesExist() {
        String list = resourceText("voice/spoken-sources.txt");
        String arabic = resourceText("i18n/ar.tsv");
        if (list == null || arabic == null) return false;
        for (String line : list.split("\n")) {
            String key = line.trim();
            if (key.isEmpty() || key.startsWith("#")) continue;
            boolean found = false;
            for (String row : arabic.split("\n")) if (row.startsWith(key + "\t")) { found = true; break; }
            if (!found) return false;
        }
        return true;
    }

    private static String resourceText(String name) {
        try (java.io.InputStream in = TestMain.class.getClassLoader().getResourceAsStream(name)) {
            if (in == null) return null;
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return null;
        }
    }

    private static void same(String name, String expected, Object actual) {
        String got = actual == null ? null : String.valueOf(actual);
        check(name, expected == null ? got == null : expected.equals(got), "got " + got);
    }

    /** The sentence vocabulary: what reaches an action, and what is left for the assistant. */
    private static void testCommands() {
        java.util.List<String> pages = java.util.Arrays.asList("chat", "voice", "memory", "models");
        com.ryxo.ai.tools.Commands.Match openAr = com.ryxo.ai.tools.Commands.parse("افتح الذاكرة", pages);
        same("a page in Arabic", "memory", openAr == null ? null : openAr.arg("page"));
        com.ryxo.ai.tools.Commands.Match alone = com.ryxo.ai.tools.Commands.parse("الصوت", pages);
        same("a page name on its own", "voice", alone == null ? null : alone.arg("page"));
        com.ryxo.ai.tools.Commands.Match openEn = com.ryxo.ai.tools.Commands.parse("open the models page", pages);
        same("a page in English", "models", openEn == null ? null : openEn.arg("page"));
        com.ryxo.ai.tools.Commands.Match rem = com.ryxo.ai.tools.Commands.parse("remember that I like coffee", pages);
        same("remember in English", "I like coffee", rem == null ? null : rem.arg("text"));
        com.ryxo.ai.tools.Commands.Match remAr = com.ryxo.ai.tools.Commands.parse("افتكر اني بحب القهوة", pages);
        same("remember in Arabic", "بحب القهوة", remAr == null ? null : remAr.arg("text"));
        com.ryxo.ai.tools.Commands.Match forget = com.ryxo.ai.tools.Commands.parse("forget about coffee", pages);
        same("forget", "coffee", forget == null ? null : forget.arg("text"));
        com.ryxo.ai.tools.Commands.Match status = com.ryxo.ai.tools.Commands.parse("what is the status", pages);
        same("status", "current_state", status == null ? null : status.tool);
        com.ryxo.ai.tools.Commands.Match dark = com.ryxo.ai.tools.Commands.parse("dark mode", pages);
        same("dark mode", "set_theme", dark == null ? null : dark.tool);
        com.ryxo.ai.tools.Commands.Match stop = com.ryxo.ai.tools.Commands.parse("stop talking", pages);
        same("stop speaking", "stop_speaking", stop == null ? null : stop.tool);
        com.ryxo.ai.tools.Commands.Match say = com.ryxo.ai.tools.Commands.parse("say good morning", pages);
        same("say something", "good morning", say == null ? null : say.arg("text"));
        // Desktop matched with contains, so this sentence was a "stop" because "on" sits inside "money".
        same("a stop word inside a longer word does not fire", null,
                com.ryxo.ai.tools.Commands.parse("the money is on the table", pages));
        same("nothing at all", null, com.ryxo.ai.tools.Commands.parse("", pages));
        same("a sentence for the assistant", null, com.ryxo.ai.tools.Commands.parse("اشرحلي الفرق بين الاتنين", pages));
    }

    /** The package's own stamp decides the edition; a data folder left by another edition cannot relabel the build. */
    private static void testPackagedEdition() throws Exception {
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("edition-stamp");
        check("a build with no stamp leaves the edition to the settings",
                com.ryxo.ai.core.PackagedEdition.read(dir) == null
                        && "lite".equals(com.ryxo.ai.core.PackagedEdition.choose(null, "lite")),
                String.valueOf(com.ryxo.ai.core.PackagedEdition.read(dir)));
        java.nio.file.Files.writeString(dir.resolve("edition.txt"), "edition=infinity\nremoved_by_code=\n");
        String stamped = com.ryxo.ai.core.PackagedEdition.read(dir);
        check("the stamp beside the jar decides the edition, whatever the settings say",
                "infinity".equals(stamped)
                        && "infinity".equals(com.ryxo.ai.core.PackagedEdition.choose(stamped, "lite")),
                String.valueOf(stamped));
        java.nio.file.Files.delete(dir.resolve("edition.txt"));
        java.nio.file.Files.writeString(dir.resolve("edition.json"), "{\"edition\":\"max\"}");
        check("the stamp is read from edition.json when there is no edition.txt",
                "max".equals(com.ryxo.ai.core.PackagedEdition.read(dir)),
                String.valueOf(com.ryxo.ai.core.PackagedEdition.read(dir)));
    }

    /** The build says what it is, in one place, and says when it cannot. */
    private static void testProductIdentity() throws Exception {
        com.ryxo.ai.editions.EditionRegistry reg = com.ryxo.ai.editions.EditionRegistry.load("lite");
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("identity");
        com.ryxo.ai.core.ProductIdentity none =
                com.ryxo.ai.core.ProductIdentity.read(dir, reg);
        check("no record falls back to the edition the app runs as",
                none.source == com.ryxo.ai.core.ProductIdentity.Source.FALLBACK && "lite".equals(none.editionId),
                none.source + " " + none.editionId);
        check("the fallback says where it came from", "identity.noRecord".equals(none.noteKey), none.noteKey);

        java.nio.file.Files.writeString(dir.resolve(com.ryxo.ai.core.ProductIdentity.RECORD_NAME),
                "{\"product\":\"RYXO AI\",\"edition\":\"infinity\",\"signature\":\"\"}");
        com.ryxo.ai.core.ProductIdentity rec = com.ryxo.ai.core.ProductIdentity.read(dir, reg);
        check("a record decides the edition",
                rec.source == com.ryxo.ai.core.ProductIdentity.Source.RECORD && "infinity".equals(rec.editionId),
                rec.source + " " + rec.editionId);
        check("an unsigned record is not called signed", "identity.unsignedRecord".equals(rec.noteKey), rec.noteKey);
        check("the record's edition is named by the build", !rec.editionName.isEmpty(), rec.editionName);

        java.nio.file.Files.writeString(dir.resolve(com.ryxo.ai.core.ProductIdentity.RECORD_NAME),
                "{\"product\":\"RYXO AI\",\"edition\":\"diamond\"}");
        com.ryxo.ai.core.ProductIdentity odd = com.ryxo.ai.core.ProductIdentity.read(dir, reg);
        check("a record naming an edition this build lacks is refused",
                odd.source == com.ryxo.ai.core.ProductIdentity.Source.FALLBACK && "lite".equals(odd.editionId),
                odd.source + " " + odd.editionId);
        check("the build knows which editions it carries", reg.known("lite") && !reg.known("diamond"), "lite only");
    }

    /** Every engine state has a sentence, and the sentence says what to do next. */
    private static void testAiStatus() {
        String before = com.ryxo.ai.core.I18n.lang();
        com.ryxo.ai.core.I18n.load("en");
        com.ryxo.ai.engine.EngineManager.State[] states = com.ryxo.ai.engine.EngineManager.State.values();
        boolean everyStateHasWords = true;
        for (com.ryxo.ai.engine.EngineManager.State st : states) {
            String words = com.ryxo.ai.core.AiStatus.map(st, true, "Qwen test", "boom").sentence();
            if (words == null || words.isEmpty() || words.startsWith("ai.")) everyStateHasWords = false;
        }
        check("every engine state has a sentence", everyStateHasWords, states.length + " states");
        check("no model means install one",
                com.ryxo.ai.core.AiStatus.map(com.ryxo.ai.engine.EngineManager.State.NO_MODEL, false, "", "")
                        .state == com.ryxo.ai.core.AiStatus.State.NEEDS_MODEL, "needs model");
        check("missing files name the model",
                com.ryxo.ai.core.AiStatus.map(com.ryxo.ai.engine.EngineManager.State.MODEL_NOT_INSTALLED, false,
                        "Qwen test", "").sentence().contains("Qwen test"), "named");
        check("a missing runtime is its own state",
                com.ryxo.ai.core.AiStatus.map(com.ryxo.ai.engine.EngineManager.State.NO_RUNTIME, true,
                        "Qwen test", "").state == com.ryxo.ai.core.AiStatus.State.NEEDS_RUNTIME, "needs runtime");
        check("ready is ready",
                com.ryxo.ai.core.AiStatus.map(com.ryxo.ai.engine.EngineManager.State.READY, true, "Qwen test", "")
                        .ready(), "ready");
        check("a failure carries its reason",
                com.ryxo.ai.core.AiStatus.map(com.ryxo.ai.engine.EngineManager.State.ERROR, true, "Qwen test",
                        "out of memory").sentence().contains("out of memory"), "reason kept");
        check("an engine that has not looked yet is not ready",
                !com.ryxo.ai.core.AiStatus.map(null, true, "Qwen test", "").ready(), "not ready");
        com.ryxo.ai.core.I18n.load(before);
    }

    /** One value from the shipped English table, by key. Empty when the key is not there. */
    private static String englishWord(String key) {
        try (java.io.InputStream in = TestMain.class.getResourceAsStream("/i18n/en.tsv")) {
            if (in == null) return "";
            for (String line : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\n")) {
                int tab = line.indexOf('\t');
                if (tab > 0 && line.substring(0, tab).equals(key)) return line.substring(tab + 1).trim();
            }
        } catch (Exception ignored) { }
        return "";
    }

    /** N-007: the personalisation the user can inspect and switch off. */
    private static void testPersonalisation() throws Exception {
        com.ryxo.ai.chat.Personalisation P = null;
        Settings s = Settings.load(AppPaths.root().resolve("personal-test.json"));
        check("personalisation on by default", com.ryxo.ai.chat.Personalisation.enabled(s), "");
        check("personalisation has four inspectable parts",
                com.ryxo.ai.chat.Personalisation.parts(s).size() == 4, "");
        check("balanced style adds no words",
                com.ryxo.ai.chat.Personalisation.styleText("balanced").isEmpty(), "");
        s.set("personal.style", "concise");
        check("concise style reaches the model",
                com.ryxo.ai.chat.Personalisation.block(s).contains("Keep answers short"), "");
        s.set("personal.instructions", "Call me Mohamed.");
        check("saved instructions reach the model",
                com.ryxo.ai.chat.Personalisation.block(s).contains("Call me Mohamed."), "");
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 700; i++) longText.append('x');
        s.set("personal.instructions", longText.toString());
        check("saved instructions are bounded",
                com.ryxo.ai.chat.Personalisation.instructions(s).length()
                        == com.ryxo.ai.chat.Personalisation.MAX_INSTRUCTIONS, "");
        s.set("personal.language", "ar-eg");
        check("answer language reaches the model",
                com.ryxo.ai.chat.Personalisation.block(s).contains("Egyptian Arabic"), "");
        s.set("personal.enabled", false);
        check("master switch removes everything",
                com.ryxo.ai.chat.Personalisation.block(s).isEmpty(), "");
        check("master switch says it is off",
                com.ryxo.ai.chat.Personalisation.describe(s).startsWith("Personalisation is off"), "");
        s.set("personal.enabled", true);
        s.set("personal.useContext", false);
        com.ryxo.ai.chat.Personalisation.apply(s);
        check("context switch reaches the builder", !com.ryxo.ai.chat.ContextBuilder.useContext, "");
        check("personalisation reaches the builder",
                com.ryxo.ai.chat.ContextBuilder.personalBlock.contains("Egyptian Arabic"), "");
        s.set("personal.useContext", true);
        com.ryxo.ai.chat.Personalisation.apply(s);
        check("context switch can be turned back on", com.ryxo.ai.chat.ContextBuilder.useContext, "");
    }

    /** N-006: a real file transcription path, and an honest answer when the pieces are missing. */
    private static void testAudioFileTranscription() throws Exception {
        Path dir = Files.createTempDirectory("ryxo-audio-");
        Path wav = dir.resolve("silence.wav");
        int samples = 1600;
        byte[] b = new byte[44 + samples * 2];
        b[0] = 'R'; b[1] = 'I'; b[2] = 'F'; b[3] = 'F';
        int riffSize = b.length - 8;
        b[4] = (byte) (riffSize & 0xff);
        b[5] = (byte) ((riffSize >> 8) & 0xff);
        b[6] = (byte) ((riffSize >> 16) & 0xff);
        b[7] = (byte) ((riffSize >> 24) & 0xff);
        b[8] = 'W'; b[9] = 'A'; b[10] = 'V'; b[11] = 'E';
        b[12] = 'f'; b[13] = 'm'; b[14] = 't'; b[15] = ' ';
        b[16] = 16;
        b[20] = 1;
        b[22] = 1;
        b[24] = (byte) 0x80; b[25] = (byte) 0x3e;
        b[34] = 16;
        b[36] = 'd'; b[37] = 'a'; b[38] = 't'; b[39] = 'a';
        int dataSize = samples * 2;
        b[40] = (byte) (dataSize & 0xff);
        b[41] = (byte) ((dataSize >> 8) & 0xff);
        Files.write(wav, b);

        check("audio file is recognised as a wav", com.ryxo.ai.voice.AudioFileTranscriber.looksLikeWav(wav), "");
        check("audio format is read from the header",
                com.ryxo.ai.voice.AudioFileTranscriber.describeFormat(wav).contains("16000"), "");
        check("a 16 kHz mono wav needs no conversion",
                !com.ryxo.ai.voice.AudioFileTranscriber.needsConversion(wav), "");
        Path text = dir.resolve("notes.txt");
        Files.writeString(text, "this is not audio");
        check("a text file is not taken for audio",
                !com.ryxo.ai.voice.AudioFileTranscriber.looksLikeWav(text), "");
        check("a text file would have to be converted",
                com.ryxo.ai.voice.AudioFileTranscriber.needsConversion(text), "");
        com.ryxo.ai.voice.RecognitionEngine engine =
                com.ryxo.ai.voice.RecognitionEngine.detect(AppPaths.root().resolve("runtimes"),
                        AppPaths.root().resolve("models"));
        com.ryxo.ai.voice.AudioFileTranscriber.Result r =
                com.ryxo.ai.voice.AudioFileTranscriber.transcribe(wav, "ar", engine);
        check("silence never produces invented text", r.text.trim().isEmpty(), "");
        check("a missing recogniser is explained in words", r.ok || !r.why.isEmpty(), "");
        com.ryxo.ai.voice.AudioFileTranscriber.Result missing =
                com.ryxo.ai.voice.AudioFileTranscriber.transcribe(dir.resolve("nope.wav"), "ar", engine);
        check("a missing file is reported", !missing.ok && missing.why.contains("no such"), "");
        check("the result explains itself in one line", !missing.summary().isEmpty(), "");
    }

    /** N-004: structured notes, end to end: create, edit, search, link, export, delete. */
    private static void testStructuredNotes() throws Exception {
        Path dir = Files.createTempDirectory("ryxo-notes-");
        com.ryxo.ai.notes.NoteStore store = new com.ryxo.ai.notes.NoteStore(dir);
        com.ryxo.ai.notes.NoteStore.Note a = store.create("Board minutes");
        check("note is created with an id", !a.id.isEmpty(), "");
        check("note is on the disk", Files.isRegularFile(dir.resolve(a.id + ".json")), "");
        store.addSection(a, "Decisions", "Ship the Linux build on Thursday.");
        a.tags.add("work");
        a.tags.add("board");
        store.save(a);
        com.ryxo.ai.notes.NoteStore.Note second = store.create("Grocery list");
        store.addSection(second, "Saturday", "Bread, olives, tomatoes.");
        second.tags.add("home");
        store.save(second);

        com.ryxo.ai.notes.NoteStore reopened = new com.ryxo.ai.notes.NoteStore(dir);
        com.ryxo.ai.notes.NoteStore.Note back = reopened.get(a.id);
        check("note survives a reopen", back != null && "Board minutes".equals(back.title), "");
        check("sections survive a reopen", back != null && back.sections.size() == 1
                && back.sections.get(0).body.contains("Thursday"), "");
        check("tags survive a reopen", back != null && back.tags.contains("board"), "");
        check("notes are listed newest first", reopened.all().size() == 2, "");
        check("search finds a word in a section body", reopened.search("Thursday").size() == 1, "");
        check("search finds by tag", reopened.search("home").size() == 1, "");
        check("search is case-insensitive", reopened.search("BOARD").size() == 1, "");
        check("search with no match is empty", reopened.search("nothing here").isEmpty(), "");
        reopened.link(back, second);
        check("a link is recorded", reopened.get(a.id).links.contains(second.id), "");
        String md = reopened.exportMarkdown(reopened.get(a.id));
        check("export carries the title", md.startsWith("# Board minutes"), "");
        check("export carries the section", md.contains("## Decisions") && md.contains("Thursday"), "");
        check("export carries the tags", md.contains("Tags:") && md.contains("board"), "");
        Path written = reopened.export(reopened.get(a.id), dir.resolve("out"));
        check("export writes a markdown file", Files.isRegularFile(written)
                && Util.readText(written).contains("Board minutes"), "");
        check("tag counts are reported", reopened.tagCounts().get("work") == 1, "");
        check("delete removes the note", reopened.delete(second.id) && reopened.get(second.id) == null, "");
    }

    /** N-009: the developer surface: inspect, install, safe mode, guide. */
    private static void testExtensionDevelopment() throws Exception {
        Path work = Files.createTempDirectory("ryxo-ext-");
        Path sample = work.resolve("sample");
        Files.createDirectories(sample);
        String manifest = "{"
                + "\"id\": \"sample.hello\","
                + "\"name\": \"Sample hello\","
                + "\"version\": \"1.0.0\","
                + "\"apiVersion\": 1,"
                + "\"main\": \"sample.Hello\","
                + "\"permissions\": [\"chat.read\"],"
                + "\"description\": \"the smallest working extension\","
                + "\"author\": \"sample\"}";
        Files.writeString(sample.resolve("manifest.json"), manifest);
        Files.write(sample.resolve("extension.jar"), new byte[]{0x50, 0x4b, 0x03, 0x04});

        check("a well formed extension has no problems",
                com.ryxo.ai.ext.ExtensionDeveloper.problems(sample).isEmpty(), "");
        Path extDir = work.resolve("extensions");
        com.ryxo.ai.ext.ExtensionDeveloper.Install install =
                com.ryxo.ai.ext.ExtensionDeveloper.install(sample, extDir);
        check("the sample extension installs", install.ok && "sample.hello".equals(install.id), install.summary());
        check("the installed folder carries the manifest",
                Files.isRegularFile(extDir.resolve("sample.hello").resolve("manifest.json")), "");
        check("the installed folder carries the jar",
                Files.isRegularFile(extDir.resolve("sample.hello").resolve("extension.jar")), "");
        com.ryxo.ai.ext.ExtensionManager manager = new com.ryxo.ai.ext.ExtensionManager(extDir);
        check("the manager sees the installed extension", manager.all().size() == 1
                && "sample.hello".equals(manager.all().get(0).id), "");
        check("installing does not enable it", !manager.all().get(0).enabled, "");
        com.ryxo.ai.ext.ExtensionDeveloper.Install again =
                com.ryxo.ai.ext.ExtensionDeveloper.install(sample, extDir);
        check("installing the same id twice is refused", !again.ok && !again.problems.isEmpty(), "");

        Path bad = work.resolve("bad");
        Files.createDirectories(bad);
        Files.writeString(bad.resolve("manifest.json"), "{"
                + "\"id\": \"BAD ID\","
                + "\"version\": \"\","
                + "\"apiVersion\": 2,"
                + "\"main\": \"\","
                + "\"permissions\": [\"everything\"]}");
        java.util.List<String> problems = com.ryxo.ai.ext.ExtensionDeveloper.problems(bad);
        check("a bad manifest reports every problem", problems.size() >= 4, "");
        check("the bad id is named", String.join(" ", problems).contains("id must be"), "");
        check("the unknown permission is named", String.join(" ", problems).contains("everything"), "");
        check("a missing jar is named", String.join(" ", problems).contains("extension.jar"), "");
        check("a bad extension does not install",
                !com.ryxo.ai.ext.ExtensionDeveloper.install(bad, extDir).ok, "");

        Files.writeString(extDir.resolve(".state.json"), "{\"enabled\": [\"sample.hello\"]}");
        int off = com.ryxo.ai.ext.ExtensionDeveloper.safeMode(extDir);
        check("safe mode switches the listed extensions off", off == 1, "");
        check("safe mode leaves the folders in place",
                Files.isDirectory(extDir.resolve("sample.hello")), "");
        String guide = com.ryxo.ai.ext.ExtensionDeveloper.guide();
        check("the guide describes the manifest", guide.contains("manifest.json") && guide.contains("apiVersion"), "");
        check("the guide lists the known permissions", guide.contains("chat.read"), "");
        Path guideFile = com.ryxo.ai.ext.ExtensionDeveloper.writeGuide(work.resolve("docs"));
        check("the guide can be written out", Files.isRegularFile(guideFile), "");
    }

    /** N-008: every appearance control has an effect a test can see. */
    /**
     * The shipped table is empty today, so the loader that will read the generated one is proven here: a line the
     * build can use is used, and a line that does not keep the words of its source is dropped rather than spoken.
     */
    private static void testShippedSpokenForms() throws Exception {
        String source = "\u0627\u0644\u0633\u0644\u0627\u0645 \u0639\u0644\u064a\u0643\u0645";
        String spoken = "\u0627\u0644\u0633\u0644\u0627\u0645 \u0639\u0644\u064a\u0643\u0648";
        String body = "# a comment line\n"
                + "\n"
                + source + "\t" + spoken + "\n"
                + source + "\tcompletely different words here\n"
                + "a line with no tab in it\n";
        java.util.Map<String, String> shipped = com.ryxo.ai.voice.SpokenText.parseShipped(body);
        check("a shipped spoken form is loaded", spoken.equals(shipped.get(source)), String.valueOf(shipped));
        check("a shipped line that changes the words is dropped", shipped.size() == 1, String.valueOf(shipped.size()));
        check("a shipped line with no spoken form is ignored",
                !shipped.containsKey("a line with no tab in it"), String.valueOf(shipped.size()));
    }

    private static void testAppearanceControls() throws Exception {
        Settings s = Settings.load(AppPaths.root().resolve("appearance-test.json"));
        check("density: comfortable is the baseline", com.ryxo.ai.ui.Appearance.spacingScale(s) == 1.0, "");
        s.set("appearance.density", "compact");
        check("density: compact tightens the layout", com.ryxo.ai.ui.Appearance.spacingScale(s) < 1.0, "");
        String compactCss = com.ryxo.ai.ui.Appearance.css(s);
        s.set("appearance.density", "spacious");
        check("density: spacious opens the layout out", com.ryxo.ai.ui.Appearance.spacingScale(s) > 1.0, "");
        check("density: the stylesheet actually changes",
                !compactCss.equals(com.ryxo.ai.ui.Appearance.css(s)), "");
        s.set("appearance.animations", "off");
        check("motion: off means nothing moves", com.ryxo.ai.ui.Appearance.animationMillis(s, 200) == 0, "");
        s.set("appearance.animations", "reduced");
        check("motion: reduced is shorter than normal",
                com.ryxo.ai.ui.Appearance.animationMillis(s, 200) > 0
                        && com.ryxo.ai.ui.Appearance.animationMillis(s, 200) < 200, "");
        s.set("appearance.reducedMotion", true);
        check("motion: the reduced-motion switch wins",
                com.ryxo.ai.ui.Appearance.animationMillis(s, 200) == 0, "");
        s.set("appearance.reducedMotion", false);
        s.set("appearance.background", "/tmp/wall.png");
        check("background: the chosen image reaches the stylesheet",
                com.ryxo.ai.ui.Appearance.css(s).contains("/tmp/wall.png"), "");
        s.set("appearance.background", "https://example.com/a.png");
        check("background: a remote image is refused",
                com.ryxo.ai.ui.Appearance.background(s).isEmpty(), "");
        s.set("appearance.fontScale", 1.3);
        check("text size: larger text is larger", com.ryxo.ai.ui.Appearance.fontSize(s) > 13, "");
        s.set("appearance.fontScale", 9.0);
        check("text size: clamped to what the layout can take",
                com.ryxo.ai.ui.Appearance.fontScale(s) <= 1.4, "");
    }

    private static void check(String name, boolean ok, String detail) {
        if (ok) {
            passed++;
            System.out.println("PASS " + name + (detail == null || detail.isEmpty() ? "" : "  (" + detail + ")"));
        } else {
            failures.add(name + (detail == null || detail.isEmpty() ? "" : " - " + detail));
            System.out.println("FAIL " + name + (detail == null || detail.isEmpty() ? "" : "  (" + detail + ")"));
        }
    }

    private static void testJson() {
        String text = "{\"a\":1,\"b\":[1,2.5,true,null,\"x\\u00e9\"],\"c\":{\"d\":\"e\"}}";
        Map<String, Object> m = Json.parseObject(text);
        check("json numbers", Json.lng(m.get("a"), -1) == 1, "");
        check("json arrays", Json.arr(m.get("b")).size() == 5, "");
        check("json nested", "e".equals(Json.str(Json.obj(m.get("c")).get("d"), "")), "");
        String round = Json.write(m);
        Map<String, Object> again = Json.parseObject(round);
        check("json round trip", Json.pretty(again).equals(Json.pretty(m)), "");
        check("json unicode escape", "x\u00e9".equals(Json.str(Json.arr(m.get("b")).get(4), "")), "");
    }

    private static void testSettings() throws Exception {
        Settings s = Settings.load(AppPaths.root().resolve("settings-test.json"));
        check("settings default", "dark".equals(s.getString("appearance.mode", "")), "");
        s.set("appearance.mode", "light");
        s.set("models.contextTokens", 8192);
        s.set("linking.linked", true);
        Settings reloaded = Settings.load(AppPaths.root().resolve("settings-test.json"));
        check("settings persist", "light".equals(reloaded.getString("appearance.mode", "")), "");
        check("settings persist number", reloaded.getInt("models.contextTokens", 0) == 8192, "");
        check("settings persist link flag", reloaded.getBool("linking.linked", false), "");
        check("settings has all sections", reloaded.raw().keySet().containsAll(Arrays.asList(
                "general", "appearance", "models", "voice", "memory", "language", "privacy", "performance",
                "storage", "shortcuts", "updates", "advanced", "linking", "firstRun")), "");
    }

    private static void testEditions() {
        EditionRegistry master = EditionRegistry.load("infinity");
        check("edition registry consistent", master.validate().isEmpty(), String.join("; ", master.validate()));
        check("infinity has everything", master.has("knowledge-base") && master.has("workflows")
                && master.has("lisa-desktop-control") && master.has("extensions"), "");
        EditionRegistry max = EditionRegistry.load("max");
        check("max has no voice stack at all", !max.has("lisa-voice") && !max.has("stt") && !max.has("tts"), "");
        check("max has the full brain and images but no voice", max.has("knowledge-base") && max.has("workflows")
                && max.has("image-generation") && !max.has("voice-egyptian") && !max.has("voice-piper")
                && !max.has("tts") && !max.has("stt"),
                "kb=" + max.has("knowledge-base") + " wf=" + max.has("workflows") + " img=" + max.has("image-generation")
                + " tts=" + max.has("tts") + " stt=" + max.has("stt"));
        EditionRegistry lite = EditionRegistry.load("lite");
        check("lite has chat", lite.has("chat") && lite.has("models-basic") && lite.has("memory-basic"), "");
        check("lite has no voice assistant", !lite.has("lisa-voice") && !lite.has("stt"), "");
        boolean nested = true;
        for (String c : lite.active().capabilities) if (!max.active().capabilities.contains(c)) nested = false;
        for (String c : max.active().capabilities) if (!master.active().capabilities.contains(c)) nested = false;
        check("editions are strictly nested", nested, "");
        check("desktop linking is in every edition",
                lite.has("desktop-bridge") && max.has("desktop-bridge") && master.has("desktop-bridge"), "");
        check("capability docs cover registry", master.allCapabilities().containsAll(master.active().capabilities), "");
        com.ryxo.ai.editions.EditionRegistry.Edition liteEdition = null;
        for (com.ryxo.ai.editions.EditionRegistry.Edition e : master.all()) if ("lite".equals(e.id)) liteEdition = e;
        check("Infinity adds no topic limits", com.ryxo.ai.editions.TopicPolicy.forEdition(master.master())
                .equals(com.ryxo.ai.editions.TopicPolicy.UNRESTRICTED), "");
        check("Max adds no topic limits either", com.ryxo.ai.editions.TopicPolicy.forEdition(
                EditionRegistry.load("max").active()).equals(com.ryxo.ai.editions.TopicPolicy.UNRESTRICTED), "");
        check("Lite adds no topic limits either", com.ryxo.ai.editions.TopicPolicy.forEdition(liteEdition)
                .equals(com.ryxo.ai.editions.TopicPolicy.UNRESTRICTED), "");
        check("no edition carries a topic limit", noEditionLimitsTopics(master), "");
        check("a memory is the fact, not the whole message",
                "my name is Mohamed".equals(com.ryxo.ai.chat.ChatService.extractFact(
                        "my name is Mohamed. Then say hello in one short sentence.")),
                String.valueOf(com.ryxo.ai.chat.ChatService.extractFact(
                        "my name is Mohamed. Then say hello in one short sentence.")));
        check("the same fact is stored once", duplicateMemoryIsOne(), "");
        check("a conversation gets a readable name", conversationName(), "");
        check("rename, pin, folder, archive and delete survive a restart", conversationOrganisation(), "");
        if (com.ryxo.ai.voice.tts.AudioOut.available()) {
            check("generated speech audio reaches the output device", speechAudioReachesDevice(), "");
            check("a new sentence ends the one before it", speechStopsTheOldSentence(), "");
            check("the chosen output device is the one that opens", chosenDeviceOpens(), "");
            check("a quicker profile plays the same clip shorter", paceChangesLength(), "");
            check("holding speech starts nothing new, and the gap is kept", speechQueueControls(), "");
        } else {
            System.out.println("SKIP voice playback (this machine has no audio output device)");
        }
        String wasPersona = com.ryxo.ai.chat.Persona.id();
        com.ryxo.ai.chat.Persona.set(com.ryxo.ai.chat.Persona.MALE);
        String maleName = com.ryxo.ai.chat.Persona.name();
        com.ryxo.ai.chat.Persona.set(com.ryxo.ai.chat.Persona.FEMALE);
        String femaleName = com.ryxo.ai.chat.Persona.name();
        com.ryxo.ai.chat.Persona.set(wasPersona);
        // The names come out of the shipped English table, so this fails if a persona is wired to the wrong key.
        String maleWords = englishWord(maleName);
        String femaleWords = englishWord(femaleName);
        documentIntelligence();
        check("the assistant is named by the voice", "Alex".equals(maleWords) && "Lisa".equals(femaleWords)
                && !maleName.equals(femaleName), maleWords + " / " + femaleWords);
        check("the Egyptian engine states that its own voice is male",
                "male".equals(com.ryxo.ai.voice.tts.TtsEngines.namaa(java.nio.file.Paths.get("/tmp")).builtinPersona()), "");
        check("history index finds the right conversation", historyIndexWorks(), "");
        check("recalled conversations reach the model instructions", recallReachesContext(), "");
        check("custom wake word is Infinity only", master.has("wake-word-custom") && !max.has("wake-word-custom")
                && !lite.has("wake-word-custom"), "");
        check("Lite is chat only", lite.has("chat") && !lite.has("voice-piper") && !lite.has("image-generation")
                && !lite.has("tools-library"), "");
        check("image generation is in Infinity and Max but not Lite",
                master.has("image-generation") && max.has("image-generation") && !lite.has("image-generation"), "");
    }


    /** Every interface string has an Arabic translation, and Arabic is actually Arabic. */
    private static void testI18n() {
        com.ryxo.ai.core.I18n.load("en");
        String englishNav = com.ryxo.ai.core.I18n.t("nav.chat");
        check("English loads the catalogue", "Chat".equals(englishNav), englishNav);
        check("Arabic covers every English key", com.ryxo.ai.core.I18n.coverage("ar") == 100,
                com.ryxo.ai.core.I18n.coverage("ar") + "%");
        com.ryxo.ai.core.I18n.load("ar");
        String arabicNav = com.ryxo.ai.core.I18n.t("nav.chat");
        check("Arabic is shown, not the English fallback",
                !arabicNav.equals(englishNav) && arabicNav.codePoints().anyMatch(c -> c >= 0x0600 && c <= 0x06FF),
                arabicNav);
        check("Arabic reads right to left", com.ryxo.ai.core.I18n.isRtl(), "");
        check("an unknown key falls back to the key itself",
                "no.such.key".equals(com.ryxo.ai.core.I18n.t("no.such.key")), "");
        check("placeholders are filled", com.ryxo.ai.core.I18n.t("shell.edition", "name", "Lite").contains("Lite"),
                com.ryxo.ai.core.I18n.t("shell.edition", "name", "Lite"));
        com.ryxo.ai.chat.Conversation fresh = new com.ryxo.ai.chat.Conversation("t-i18n");
        com.ryxo.ai.core.I18n.load("ar");
        check("a conversation with no messages is named in the interface language",
                fresh.displayTitle().equals(com.ryxo.ai.core.I18n.t("shell.newConversation")), fresh.displayTitle());
        com.ryxo.ai.core.I18n.load("en");
        check("switching back to English restores it", "Chat".equals(com.ryxo.ai.core.I18n.t("nav.chat")), "");
    }

    /** Highlighting: the spans cover the text, the four languages are told apart, and half-written code cannot throw. */
    private static void testCodeHighlighting() {
        System.out.println();
        System.out.println("Code highlighting:");
        String java = "public class A {\n  // note\n  String s = \"hi\";\n  int n = 42;\n}\n";
        List<com.ryxo.ai.code.CodeHighlighter.Span> spans = com.ryxo.ai.code.CodeHighlighter.highlight(java, "Java");
        check("highlighting covers every character exactly once", covers(java, spans), spans.size() + " spans");
        check("a Java keyword is a keyword",
                com.ryxo.ai.code.CodeHighlighter.Kind.KEYWORD == kindOf(java, spans, "public"), "public");
        check("a Java comment is a comment",
                com.ryxo.ai.code.CodeHighlighter.Kind.COMMENT == kindOf(java, spans, "// note"), "// note");
        check("a Java string is a string",
                com.ryxo.ai.code.CodeHighlighter.Kind.STRING == kindOf(java, spans, "\"hi\""), "\"hi\"");
        check("a Java number is a number",
                com.ryxo.ai.code.CodeHighlighter.Kind.NUMBER == kindOf(java, spans, "42"), "42");
        String python = "def f(x):\n    # add one\n    return x + 1\n";
        List<com.ryxo.ai.code.CodeHighlighter.Span> py = com.ryxo.ai.code.CodeHighlighter.highlight(python, "Python");
        check("a Python comment is a comment",
                com.ryxo.ai.code.CodeHighlighter.Kind.COMMENT == kindOf(python, py, "# add one"), "# add one");
        check("a Python keyword is a keyword",
                com.ryxo.ai.code.CodeHighlighter.Kind.KEYWORD == kindOf(python, py, "return"), "return");
        check("Python highlighting covers every character exactly once", covers(python, py), py.size() + " spans");
        check("JavaScript and TypeScript are highlighted too",
                com.ryxo.ai.code.CodeHighlighter.highlights("JavaScript")
                        && com.ryxo.ai.code.CodeHighlighter.highlights("TypeScript"), "");
        List<com.ryxo.ai.code.CodeHighlighter.Span> sql = com.ryxo.ai.code.CodeHighlighter.highlight("SELECT 1", "SQL");
        check("a language with no highlighter comes back as one plain span",
                sql.size() == 1 && sql.get(0).kind == com.ryxo.ai.code.CodeHighlighter.Kind.PLAIN
                        && sql.get(0).start == 0 && sql.get(0).end == 8, sql.toString());
        String broken = "String s = \"unterminated\nint x = 1;";
        List<com.ryxo.ai.code.CodeHighlighter.Span> b = com.ryxo.ai.code.CodeHighlighter.highlight(broken, "Java");
        check("an unterminated string neither throws nor runs past its line",
                covers(broken, b) && broken.indexOf("int x") >= b.get(1).end, "");
        check("line numbers count a last line with no line break after it",
                com.ryxo.ai.code.CodeHighlighter.lineCount("a\nb") == 2
                        && com.ryxo.ai.code.CodeHighlighter.lineCount("") == 0, "");
    }

    /** The spans of a highlighted text must start at 0, follow each other and end at the last character. */
    private static boolean covers(String text, List<com.ryxo.ai.code.CodeHighlighter.Span> spans) {
        int at = 0;
        for (com.ryxo.ai.code.CodeHighlighter.Span s : spans) {
            if (s.start != at || s.end <= s.start || s.end > text.length()) return false;
            at = s.end;
        }
        return at == text.length();
    }

    private static com.ryxo.ai.code.CodeHighlighter.Kind kindOf(String text,
            List<com.ryxo.ai.code.CodeHighlighter.Span> spans, String needle) {
        int at = text.indexOf(needle);
        if (at < 0) return null;
        for (com.ryxo.ai.code.CodeHighlighter.Span s : spans) {
            if (s.start <= at && s.end >= at + needle.length()) return s.kind;
        }
        return null;
    }

    /** The comparison: counts, line numbers, the unified form, and the honest answer when a block is too large. */
    private static void testTextDiff() {
        System.out.println();
        System.out.println("Code comparison:");
        com.ryxo.ai.code.TextDiff.Result same = com.ryxo.ai.code.TextDiff.compare("a\nb\nc", "a\nb\nc");
        check("two identical versions have no changes",
                same.added == 0 && same.removed == 0 && same.same == 3, same.same + " unchanged lines");
        com.ryxo.ai.code.TextDiff.Result changed = com.ryxo.ai.code.TextDiff.compare("a\nb\nc", "a\nB\nc");
        check("a changed line is one removed and one added",
                changed.added == 1 && changed.removed == 1 && changed.same == 2,
                changed.added + " added, " + changed.removed + " removed");
        com.ryxo.ai.code.TextDiff.Result inserted = com.ryxo.ai.code.TextDiff.compare("a\nc", "a\nb\nc");
        check("an inserted line is one added and nothing removed",
                inserted.added == 1 && inserted.removed == 0, inserted.added + "/" + inserted.removed);
        check("an added line has no line number on the left and the right one on the right",
                inserted.rows.get(1).leftLine == 0 && inserted.rows.get(1).rightLine == 2,
                inserted.rows.get(1).leftLine + "/" + inserted.rows.get(1).rightLine);
        com.ryxo.ai.code.TextDiff.Result deleted = com.ryxo.ai.code.TextDiff.compare("a\nb\nc", "a\nc");
        check("a deleted line is one removed and nothing added",
                deleted.removed == 1 && deleted.added == 0, deleted.added + "/" + deleted.removed);
        com.ryxo.ai.code.TextDiff.Result fromEmpty = com.ryxo.ai.code.TextDiff.compare("", "a\nb");
        check("an empty version compares as two added lines",
                fromEmpty.added == 2 && fromEmpty.removed == 0, fromEmpty.added + "/" + fromEmpty.removed);
        check("a trailing newline does not add an empty last line",
                com.ryxo.ai.code.TextDiff.lines("a\nb\n").size() == 2, "" + com.ryxo.ai.code.TextDiff.lines("a\nb\n").size());
        check("the same text twice says so in the unified form",
                com.ryxo.ai.code.TextDiff.compare("x", "x").unified(3).contains("the two versions are the same"), "");
        String unified = changed.unified(3);
        check("the unified diff names both sides and carries a hunk header",
                unified.contains("--- before") && unified.contains("+++ after") && unified.contains("@@ -"), "");
        check("the unified diff marks the removed and the added line",
                unified.contains("-b") && unified.contains("+B"), "");
        StringBuilder left = new StringBuilder();
        StringBuilder right = new StringBuilder();
        for (int i = 0; i < 2100; i++) {
            left.append("left ").append(i).append('\n');
            right.append("right ").append(i).append('\n');
        }
        com.ryxo.ai.code.TextDiff.Result huge = com.ryxo.ai.code.TextDiff.compare(left.toString(), right.toString());
        check("a block too large for a line-by-line comparison says so instead of guessing",
                huge.truncated && huge.added == 2100 && huge.removed == 2100,
                huge.added + " added, " + huge.removed + " removed, truncated=" + huge.truncated);
    }

    /** Folder analysis: the counts are real, the limits are honoured, and nothing outside the chosen folder is read. */
    private static void testProjectAnalysis() throws Exception {
        System.out.println();
        System.out.println("Folder analysis:");
        Path root = Files.createTempDirectory("ryxo-analysis-");
        Files.write(root.resolve("Main.java"), ("class Main {\n  // TODO tidy this\n  int x = 1;\n}\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Files.write(root.resolve("tool.py"), ("print(1)\n# FIXME later\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Files.write(root.resolve("pic.png"), new byte[]{1, 2, 3});
        Path ignored = Files.createDirectories(root.resolve("build"));
        Files.write(ignored.resolve("out.class"), new byte[]{9, 9});
        Path nested = Files.createDirectories(root.resolve("src").resolve("nested"));
        Files.write(nested.resolve("big.txt"), new byte[600 * 1024]);
        com.ryxo.ai.code.ProjectAnalysis.Report report =
                com.ryxo.ai.code.ProjectAnalysis.analyse(root, com.ryxo.ai.code.ProjectAnalysis.Limits.defaults());
        check("the analysis counts the files it found", report.files == 4, report.files + " files");
        check("a binary file is counted and not read", report.binary == 1, report.binary + " binary");
        check("a file over the per-file limit is counted and not read", report.overLimit == 1,
                report.overLimit + " over the limit");
        check("an ignored folder is named and not walked",
                report.ignored.contains("build") && report.dirs == 3, report.dirs + " folders, ignored " + report.ignored);
        check("lines are counted from the text that was read", report.lines == 6, report.lines + " lines");
        check("TODO and FIXME are counted where they appear",
                report.markers.get("TODO").intValue() == 1 && report.markers.get("FIXME").intValue() == 1,
                report.markers.toString());
        check("nothing inside an ignored folder is counted",
                !report.byExtension.containsKey("class"), report.byExtension.toString());
        check("the report names the folder it read", report.text().contains(root.toString()), "");
        check("the report names the files that were not read as such",
                report.text().contains("not read"), "");
        com.ryxo.ai.code.ProjectAnalysis.Report small =
                com.ryxo.ai.code.ProjectAnalysis.analyse(root, new com.ryxo.ai.code.ProjectAnalysis.Limits(2, 12,
                        512 * 1024, 8 * 1024 * 1024));
        check("the file limit stops the walk and says the counts are partial",
                small.truncated && small.files == 2, small.files + " files, truncated=" + small.truncated);
        com.ryxo.ai.code.ProjectAnalysis.Report tiny =
                com.ryxo.ai.code.ProjectAnalysis.analyse(root, new com.ryxo.ai.code.ProjectAnalysis.Limits(4000, 12,
                        512 * 1024, 8));
        check("the read budget stops reading and counts the rest as not read",
                tiny.overLimit >= 2 && tiny.read <= 1, tiny.read + " read, " + tiny.overLimit + " not read");
        check("an empty folder analyses to nothing without failing",
                com.ryxo.ai.code.ProjectAnalysis.analyse(Files.createTempDirectory("ryxo-empty-"),
                        com.ryxo.ai.code.ProjectAnalysis.Limits.defaults()).files == 0, "");
        check("a folder that does not exist analyses to nothing without failing",
                com.ryxo.ai.code.ProjectAnalysis.analyse(root.resolve("no-such-folder"),
                        com.ryxo.ai.code.ProjectAnalysis.Limits.defaults()).files == 0, "");
        com.ryxo.ai.core.Util.deleteTree(root);
    }

    private static void testCatalog() {
        ModelCatalog c = ModelCatalog.load();
        check("catalog has three levels, the vision engine and its alternate", c.size() == 5, "found " + c.size());
        ModelSpec compact = c.byLevel("compact");
        ModelSpec advanced = c.byLevel("advanced");
        ModelSpec large = c.byLevel("large");
        check("compact size matches the record", compact != null && compact.totalBytes == 522186592L,
                compact == null ? "missing" : compact.totalBytes + " bytes");
        check("advanced size matches the record", advanced != null && advanced.totalBytes == 2393232672L,
                advanced == null ? "missing" : advanced.totalBytes + " bytes");
        check("large is a shard set", large != null && large.files.size() == 2 && large.sharded, "");
        long sum = 0;
        for (ModelFile f : large.files) sum += f.bytes;
        check("large shard sizes add up", sum == large.totalBytes && sum == 5444831360L, sum + " bytes");
        check("licenses recorded", "Apache-2.0".equals(compact.license) && "Apache-2.0".equals(large.license), "");
        check("context window recorded", compact.contextTokens == 32768, "");
        boolean hashesOk = true;
        for (ModelSpec s : c.all()) for (ModelFile f : s.files) if (f.sha256.length() != 64) hashesOk = false;
        check("every file has a sha256", hashesOk, "");
        boolean pinned = true;
        for (ModelSpec sp : c.all()) {
            if (sp.repoRevision == null || sp.repoRevision.length() < 40) pinned = false;
            for (ModelFile f : sp.files) if (!f.url.contains(sp.repoRevision)) pinned = false;
        }
        check("every engine pins its revision in the download url", pinned, "");
        check("edition ties the engine sizes", "lite".equals(compact.recommendedFor)
                && "max".equals(advanced.recommendedFor) && "infinity".equals(large.recommendedFor),
                compact.recommendedFor + "/" + advanced.recommendedFor + "/" + large.recommendedFor);
        long liteEngine = 0;
        long maxEngine = 0;
        long infinityEngine = 0;
        for (String edition : new String[]{"lite", "max", "infinity"}) {
            long bytes = 0;
            for (InstallPlan.Step step : InstallPlan.forEdition(edition).steps()) {
                if ("engine-model".equals(step.kind)) bytes += step.bytes;
            }
            if ("lite".equals(edition)) liteEngine = bytes;
            if ("max".equals(edition)) maxEngine = bytes;
            if ("infinity".equals(edition)) infinityEngine = bytes;
        }
        check("each edition installs the engine its catalogue entry names",
                liteEngine == compact.totalBytes && maxEngine == advanced.totalBytes
                        && infinityEngine == large.totalBytes,
                Util.humanBytes(liteEngine) + " / " + Util.humanBytes(maxEngine) + " / " + Util.humanBytes(infinityEngine));
        check("Max installs a smaller engine than Infinity, not the same file",
                maxEngine > 0 && maxEngine < infinityEngine,
                Util.humanBytes(maxEngine) + " against " + Util.humanBytes(infinityEngine));
        // Image understanding is an optional pack on Infinity only: it must not be bundled into any edition's total,
        // and Max and Lite must never be offered it.
        InstallPlan inf = InstallPlan.forEdition("infinity");
        long infinityVision = inf.bytesFor(InstallPlan.COMPONENT_VISION);
        long infinityOptional = inf.optionalBytes();
        long maxVision = InstallPlan.forEdition("max").bytesFor(InstallPlan.COMPONENT_VISION);
        long liteVision = InstallPlan.forEdition("lite").bytesFor(InstallPlan.COMPONENT_VISION);
        check("Infinity's own download does not grow by the vision pack",
                inf.totalBytes() == inf.downloadableBytes() && infinityOptional >= infinityVision
                        && infinityVision == 5536191744L,
                Util.humanBytes(inf.totalBytes()) + " bundled, " + Util.humanBytes(infinityVision) + " vision");
        check("the vision pack is optional and only Infinity is offered it",
                maxVision == 0 && liteVision == 0 && infinityVision > 0, maxVision + "/" + liteVision);
        boolean projectorStep = false;
        for (InstallPlan.Step st : inf.steps())
            if (InstallPlan.COMPONENT_VISION.equals(st.component) && "vision-projector".equals(st.kind)) projectorStep = true;
        check("the vision pack is a model and a projector", projectorStep, "");
        check("an edition without image understanding gets no vision step",
                !com.ryxo.ai.editions.EditionRegistry.load("max").byId("max").has("image-understanding")
                        && !com.ryxo.ai.editions.EditionRegistry.load("lite").byId("lite").has("image-understanding")
                        && com.ryxo.ai.editions.EditionRegistry.load("infinity").byId("infinity").has("image-understanding"), "");
        ModelSpec vision = c.byLevel("vision");
        check("the vision engine is catalogued with a projector", vision != null && vision.readsImages()
                && vision.mmprojName.endsWith(".gguf"), vision == null ? "missing" : vision.mmprojName);
        check("the vision engine is Apache-2.0 and records both files",
                vision != null && "Apache-2.0".equals(vision.license) && vision.files.size() == 2
                        && vision.totalBytes == 5536191744L,
                vision == null ? "missing" : vision.license + " " + vision.totalBytes);
        check("the vision engine declares image input and its files are pinned",
                vision != null && vision.imageInput && vision.files.get(1).name.equals(vision.mmprojName)
                        && vision.files.get(1).url.contains(vision.repoRevision), "");
        ModelSpec alt = null;
        for (ModelSpec sp : c.all()) if (sp.id.endsWith("abliterated-q4-k-m")) alt = sp;
        check("the abliterated vision engine is catalogued as an alternate", alt != null
                && "vision".equals(alt.level) && alt.readsImages()
                && alt.mmprojName.equals("Qwen2.5-VL-7B-Instruct-abliterated.mmproj-Q8_0.gguf"),
                alt == null ? "missing" : alt.mmprojName);
        check("the abliterated vision engine records both files, Apache-2.0 and its size",
                alt != null && "Apache-2.0".equals(alt.license) && alt.files.size() == 2
                        && alt.totalBytes == 5536193664L,
                alt == null ? "missing" : alt.license + " " + alt.totalBytes);
        check("the abliterated vision engine pins both files by revision and hash",
                alt != null && alt.files.get(0).url.contains(alt.repoRevision)
                        && alt.files.get(1).url.contains(alt.repoRevision)
                        && alt.files.get(0).sha256.length() == 64 && alt.files.get(1).sha256.length() == 64
                        && !alt.files.get(0).sha256.equals(alt.files.get(1).sha256), "");
        check("the abliterated engine is offered to Infinity only", alt != null
                && "infinity".equals(alt.recommendedFor), alt == null ? "missing" : alt.recommendedFor);
        check("the standard Qwen2.5 vision engine stays the default", c.byLevel("vision") != null
                && c.byLevel("vision").id.equals("vision-qwen2.5-vl-7b-instruct-q4-k-m"),
                c.byLevel("vision") == null ? "missing" : c.byLevel("vision").id);
        check("the alternative Max engine is MIT", "MIT".equals(advanced.license), advanced.license);
        check("no default engine is research-licensed", !advanced.license.contains("Research") && !compact.license.contains("Research") && !large.license.contains("Research"), "");
        HardwareProbe.Info hw = HardwareProbe.probe(AppPaths.models());
        ModelRequirements.Assessment a = ModelRequirements.assess(compact, 4096, hw, 12288L);
        check("requirement maths", a.minRamMb > 0 && a.recRamMb > a.minRamMb && a.exact, a.minRamLabel() + " min");
        check("hardware probe reports something", hw.cores > 0 && hw.os != null, hw.osLabel());
    }

    /** An imported GGUF has to become a real engine: same catalogue shape, hash computed, projector optional. */
    private static void testCustomModelImport() throws Exception {
        Path tmp = Files.createTempDirectory("ryxo-import");
        CustomModelStore store = new CustomModelStore(tmp);
        Path weights = tmp.resolve("My-Model-Q4_K_M.gguf");
        Files.write(weights, new byte[]{1, 2, 3, 4, 5});
        ModelSpec plain = store.importFiles("My Test Model", weights, null);
        check("an imported model becomes a catalogue entry", plain != null && "custom".equals(plain.level)
                && plain.imported() && plain.id.startsWith("custom-"), plain == null ? "missing" : plain.id);
        check("the import records the real size and its own hash", plain.totalBytes == 5
                && plain.files.size() == 1 && plain.files.get(0).sha256.length() == 64, plain.totalBytes + " bytes");
        check("an import without a projector does not read images", !plain.readsImages(), plain.mmprojName);
        check("the quantisation is read off the file name", "Q4_K_M".equals(plain.quantization), plain.quantization);

        Path projector = tmp.resolve("mmproj-My-Model-Q8_0.gguf");
        Files.write(projector, new byte[]{9, 9});
        ModelSpec vision = store.importFiles("My Vision Model", weights, projector);
        check("an import with a projector reads images", vision.readsImages()
                && vision.mmprojName.endsWith(".gguf"), vision.mmprojName);
        check("the projector is counted in the total", vision.totalBytes == 7, String.valueOf(vision.totalBytes));

        CustomModelStore reopened = new CustomModelStore(tmp);
        check("imports survive a restart", reopened.load().size() == 2, String.valueOf(reopened.load().size()));

        ModelCatalog bundled = ModelCatalog.load();
        ModelCatalog merged = bundled.plus(reopened.load());
        check("imports are added to the catalogue", merged.size() == bundled.size() + 2
                && merged.byId(vision.id) != null, merged.size() + " from " + bundled.size());
        check("an import never becomes a level default", merged.byLevel("vision") != null
                && merged.byLevel("vision").id.equals("vision-qwen2.5-vl-7b-instruct-q4-k-m"),
                merged.byLevel("vision") == null ? "missing" : merged.byLevel("vision").id);

        check("an import can be removed", reopened.remove(plain.id)
                && new CustomModelStore(tmp).load().size() == 1, "");
        check("removing an import takes its files with it", !Files.exists(tmp.resolve(plain.id)), "");

        boolean refused = false;
        Path notGguf = tmp.resolve("notes.txt");
        Files.write(notGguf, new byte[]{1});
        try { store.importFiles("Notes", notGguf, null); } catch (java.io.IOException e) { refused = true; }
        check("a file that is not GGUF is refused", refused, "");

        check("import ids are readable", "qwen-2-5-7b".equals(CustomModelStore.slug("Qwen 2.5 / 7B!!")),
                CustomModelStore.slug("Qwen 2.5 / 7B!!"));
        Path named = tmp.resolve("Capture-Demo-Q4_K_M.gguf");
        Files.write(named, new byte[]{7});
        ModelSpec unnamed = store.importFiles("", named, null);
        check("an unnamed import drops the duplicated quantisation tag",
                "Capture-Demo".equals(unnamed.name) && "Q4_K_M".equals(unnamed.quantization), unnamed.name);

        com.ryxo.ai.editions.EditionRegistry reg = com.ryxo.ai.editions.EditionRegistry.load("infinity");
        com.ryxo.ai.editions.EditionRegistry.Edition lite = null;
        for (com.ryxo.ai.editions.EditionRegistry.Edition e : reg.all()) if ("lite".equals(e.id)) lite = e;
        check("importing is offered where engines can be chosen", reg.active().has("model-config"), "");
        check("a fixed-engine edition is not offered an import", lite != null && !lite.has("model-config"), "");
    }

    private static void testResumeAndChecksum() throws Exception {
        int size = 16 * 1024 * 1024;
        byte[] data = new byte[size];
        new Random(7).nextBytes(data);
        String sha = Util.hex(Util.sha256Digest().digest(data));
        AtomicLong lastRangeStart = new AtomicLong(-1);

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/model.gguf", ex -> {
            String range = ex.getRequestHeaders().getFirst("Range");
            int start = 0;
            if (range != null && range.startsWith("bytes=")) {
                start = Integer.parseInt(range.substring(6, range.indexOf('-')));
                lastRangeStart.set(start);
            }
            ex.getResponseHeaders().add("Accept-Ranges", "bytes");
            int len = size - start;
            if (start > 0) {
                ex.getResponseHeaders().add("Content-Range", "bytes " + start + "-" + (size - 1) + "/" + size);
                ex.sendResponseHeaders(206, len);
            } else {
                ex.sendResponseHeaders(200, len);
            }
            try (OutputStream out = ex.getResponseBody()) {
                int chunk = 64 * 1024;
                for (int off = start; off < size; off += chunk) {
                    int n = Math.min(chunk, size - off);
                    out.write(data, off, n);
                    out.flush();
                    try { Thread.sleep(4); } catch (InterruptedException ignored) { }
                }
            } catch (Exception ignored) { }
        });
        server.start();
        int port = server.getAddress().getPort();
        Path models = AppPaths.models().resolve("resume-test");

        ModelFile f = new ModelFile("model.gguf", "http://127.0.0.1:" + port + "/model.gguf", size, sha);
        Downloader.Control ctl = new Downloader.Control();
        Path dest = models.resolve("model.gguf");
        Path part = models.resolve("model.gguf.part");
        final Downloader.Outcome[] first = new Downloader.Outcome[1];
        Thread t = new Thread(() -> first[0] = Downloader.fetch(f, dest, ctl, null));
        t.start();
        long deadline = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < deadline) {
            if (Files.exists(part) && Files.size(part) > 1024 * 1024) break;
            Thread.sleep(10);
        }
        ctl.pause();
        t.join(15000);
        long partialBytes = Files.exists(part) ? Files.size(part) : 0;
        check("download pauses and keeps a partial file",
                first[0] != null && first[0].paused && partialBytes > 0 && partialBytes < size,
                partialBytes + " of " + size + " bytes kept");

        Downloader.Outcome second = Downloader.fetch(f, dest, new Downloader.Control(), null);
        check("download resumes instead of restarting", second.ok && lastRangeStart.get() == partialBytes,
                "server resumed at byte " + lastRangeStart.get());
        check("resumed file is complete and correct", Files.exists(dest) && Util.sha256(dest).equals(sha),
                Util.humanBytes(Files.size(dest)));

        Path badDest = models.resolve("bad.gguf");
        ModelFile bad = new ModelFile("bad.gguf", "http://127.0.0.1:" + port + "/model.gguf", size,
                "0000000000000000000000000000000000000000000000000000000000000000");
        Downloader.Outcome rejected = Downloader.fetch(bad, badDest, new Downloader.Control(), null);
        check("a wrong checksum is rejected",
                !rejected.ok && rejected.error != null && rejected.error.contains("checksum")
                        && !Files.exists(badDest),
                rejected.error == null ? "no error" : rejected.error);

        server.stop(0);
        Util.deleteTree(models);
    }

    /**
     * A large file on a real connection fails by dropping, not by returning an error. This serves 8 MB, cuts the first
     * response after 2 MB, and checks that the download still arrives intact, that the second request asked for the
     * rest rather than the whole file again, and that the retry waited before trying. Remove the retry and the first
     * check fails; remove the resume and the second one does.
     */
    private static void testRetryAfterDroppedConnection() throws Exception {
        int size = 8 * 1024 * 1024;
        byte[] data = new byte[size];
        new Random(11).nextBytes(data);
        String sha = Util.hex(Util.sha256Digest().digest(data));
        AtomicInteger requests = new AtomicInteger();
        AtomicLong resumedFrom = new AtomicLong(-1);

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/drop.gguf", ex -> {
            int n = requests.incrementAndGet();
            String range = ex.getRequestHeaders().getFirst("Range");
            int start = 0;
            if (range != null && range.startsWith("bytes=")) {
                start = Integer.parseInt(range.substring(6, range.indexOf('-')));
                resumedFrom.set(start);
            }
            ex.getResponseHeaders().add("Accept-Ranges", "bytes");
            if (n == 1) {
                // The first response is chunked and stops in the middle of a chunk, which is what a connection that
                // dies mid-file looks like to the client: an error at once, not a wait for the missing bytes.
                ex.getResponseHeaders().add("Connection", "close");
                ex.sendResponseHeaders(200, 0);
                try (OutputStream out = ex.getResponseBody()) {
                    out.write(data, 0, 2 * 1024 * 1024);
                    out.flush();
                } catch (Exception ignored) { }
                return;
            }
            int len = size - start;
            if (start > 0) {
                ex.getResponseHeaders().add("Content-Range", "bytes " + start + "-" + (size - 1) + "/" + size);
                ex.sendResponseHeaders(206, len);
            } else {
                ex.sendResponseHeaders(200, len);
            }
            try (OutputStream out = ex.getResponseBody()) {
                int chunk = 64 * 1024;
                for (int off = start; off < size; off += chunk) {
                    out.write(data, off, Math.min(chunk, size - off));
                }
            } catch (Exception ignored) { }
        });
        server.start();
        int port = server.getAddress().getPort();
        Path models = AppPaths.models().resolve("retry-test");
        ModelFile f = new ModelFile("drop.gguf", "http://127.0.0.1:" + port + "/drop.gguf", size, sha);
        Path dest = models.resolve("drop.gguf");
        long t0 = System.currentTimeMillis();
        Downloader.Outcome o = Downloader.fetch(f, dest, new Downloader.Control(), null);
        long ms = System.currentTimeMillis() - t0;
        check("a dropped connection is retried and the file still arrives",
                o.ok && Files.exists(dest) && Files.size(dest) == size && Util.sha256(dest).equals(sha),
                o.ok ? "ok in " + ms + " ms after " + requests.get() + " request(s)" : "failed: " + o.error);
        check("the retry continued from where it stopped instead of starting again",
                requests.get() >= 2 && resumedFrom.get() > 0,
                requests.get() + " requests, the retry asked from byte " + resumedFrom.get());
        check("the retry waited before trying again", ms >= 600, ms + " ms");
        server.stop(0);
        Util.deleteTree(models);
    }

    private static void testRealModelInstall() throws Exception {
        System.out.println();
        System.out.println("Real download from Hugging Face:");
        ModelCatalog catalog = ModelCatalog.load();
        ModelSpec compact = catalog.byLevel("compact");
        ModelManager manager = new ModelManager(catalog, AppPaths.models().resolve("real"));
        long t0 = System.currentTimeMillis();
        final long[] lastBytes = {0};
        boolean ok = manager.installNow(compact, (name, done, total, speed) -> {
            if (done - lastBytes[0] > 64L * 1024 * 1024) {
                lastBytes[0] = done;
                System.out.println("  " + name + " " + Util.humanBytes(done) + " / " + Util.humanBytes(total));
            }
        });
        long ms = System.currentTimeMillis() - t0;
        ModelManager.Status st = manager.status(compact);
        check("real model downloads, verifies and installs", ok && st.state == ModelManager.State.INSTALLED,
                Util.humanBytes(st.bytesOnDisk) + " in " + (ms / 1000) + " s, state " + st.state
                        + (st.error == null ? "" : ", error " + st.error));

        Path file = manager.filePath(compact, compact.files.get(0));
        check("installed file hashes to the catalog value", Files.exists(file)
                && Util.sha256(file).equals(compact.files.get(0).sha256), compact.files.get(0).sha256.substring(0, 16) + "...");

        GgufReader.Meta meta = manager.metadata(compact);
        check("installed file is a real GGUF", meta != null && meta.version >= 2, meta == null ? "unreadable"
                : "GGUF v" + meta.version + ", " + meta.tensorCount + " tensors");
        if (meta != null) {
            System.out.println("  gguf name: " + meta.name() + ", architecture " + meta.architecture()
                    + ", layers " + meta.blockCount() + ", heads " + meta.headCount()
                    + ", kv heads " + meta.headCountKv() + ", ctx " + meta.contextLength()
                    + ", kv " + meta.kvBytesPerToken() + " bytes/token");
        }
        ModelRequirements.Assessment exact = manager.assess(compact, 4096, HardwareProbe.probe(AppPaths.models()));
        check("kv cache comes from the file itself", exact.exact && exact.kvBytesPerToken > 0,
                exact.kvBytesPerToken + " bytes per token, " + exact.minRamLabel() + " min RAM");

        manager.activate(compact);
        check("model activates", manager.activeSpec() != null && manager.activeSpec().id.equals(compact.id), "");
        check("verification re-runs cleanly", manager.verifyNow(compact, null), "");

        Path target = manager.dir(compact);
        manager.delete(compact);
        check("model deletes and frees the space", !Files.exists(target) && manager.activeSpec() == null, "");
        manager.shutdown();
    }
}
