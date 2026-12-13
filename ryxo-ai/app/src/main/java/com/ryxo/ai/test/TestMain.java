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
import com.ryxo.ai.link.DesktopLink;
import com.ryxo.ai.install.Installer;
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
        testEditions();
        testCrypto();
        testInstallPlan();
        testInstaller();
        testSpokenText();
        testKnowledgeCitations();
        testPersona();
        testVoiceCatalog();
        testActivationRecordsItself();
        testLinkKeepsEdition();
        testSplitModelKeepsItsShardNames();
        testVoicePartsFollowThePlatform();
        testEgyptianVoiceIsNotOfferedElsewhere();
        testAChosenModelWithNothingRunningIsNotStarting();
        testThePressThatChoosesAModelStartsIt();
        testAnAnswerIsLoggedWithTheModelThatGaveIt();
        testThePairTokenMatchesTheDesktopsDerivation();
        testShortNumericAnswersSurviveTheEnginePath();
        testAConversationCannotCiteItself();
        testTheModelIsNoLongerAskedToNameTheSource();
        testTheDesktopBridgeSpeaksDesktopsBytes();
        testTheMembershipEntryOpensUnderTheSharedCode();
        testTwoThreadsDoNotFightOverTheRuntimeFolder();
        testOptionalComponentsStartOff();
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
        testLink();
        testCatalog();
        testResumeAndChecksum();
        testRetryAfterDroppedConnection();
        if (network) testRealModelInstall();
        else System.out.println("SKIP real model install (pass --network to run it)");

        System.out.println();
        System.out.println(passed + " passed, " + failures.size() + " failed");
        for (String f : failures) System.out.println("  FAIL " + f);
        if (!failures.isEmpty()) System.exit(1);
    }

    /**
     * The sidebar name is the question as it was asked, shortened if it is long.
     *
     * The build before this one took the small words out and joined five of the rest, and the owner's list read
     * "Many legs spider have" and "What capital of France". The last check here is that a title written by that build
     * reads correctly now, without the conversation being saved again.
     */
    private static boolean conversationName() {
        com.ryxo.ai.chat.Conversation c = new com.ryxo.ai.chat.Conversation("n1");
        c.messages.add(com.ryxo.ai.chat.Message.user("Please can you help me build a bakery app that prints receipts"));
        String name = com.ryxo.ai.chat.ConversationNaming.name(c);
        boolean ok = name.startsWith("Please can you help me build a bakery")
                && name.length() <= 42 && name.endsWith("\u2026");
        com.ryxo.ai.chat.Conversation arabic = new com.ryxo.ai.chat.Conversation("n2");
        arabic.messages.add(com.ryxo.ai.chat.Message.user("\u0645\u0645\u0643\u0646 \u062a\u0633\u0627\u0639\u062f\u0646\u064a \u0623\u0639\u0645\u0644 \u062a\u0637\u0628\u064a\u0642 \u0645\u062e\u0628\u0632"));
        String arName = com.ryxo.ai.chat.ConversationNaming.name(arabic);
        ok &= arName.equals("\u0645\u0645\u0643\u0646 \u062a\u0633\u0627\u0639\u062f\u0646\u064a \u0623\u0639\u0645\u0644 \u062a\u0637\u0628\u064a\u0642 \u0645\u062e\u0628\u0632");
        // A short question is the title whole, with no words taken out.
        com.ryxo.ai.chat.Conversation shortQ = new com.ryxo.ai.chat.Conversation("n3");
        shortQ.messages.add(com.ryxo.ai.chat.Message.user("What is the capital of France?"));
        ok &= "What is the capital of France?".equals(com.ryxo.ai.chat.ConversationNaming.name(shortQ));
        // A title an older build wrote is not shown as it is, and nothing has to be rewritten on disk for that.
        com.ryxo.ai.chat.Conversation legacy = new com.ryxo.ai.chat.Conversation("n4");
        legacy.messages.add(com.ryxo.ai.chat.Message.user("how many legs does a spider have"));
        legacy.title = "Many legs spider have";
        ok &= "how many legs does a spider have".equals(legacy.displayTitle());
        ok &= com.ryxo.ai.chat.ConversationNaming.needsRenaming(legacy);
        // A title the owner typed wins over anything worked out from the message.
        legacy.renamed = true;
        legacy.title = "Spider question";
        ok &= "Spider question".equals(legacy.displayTitle());
        ok &= !com.ryxo.ai.chat.ConversationNaming.needsRenaming(legacy);
        return ok;
    }


    /**
     * The persona holds a reply to the language of the question, both ways round.
     *
     * This cannot prove what a model does - the smallest engine the app ships needs more memory than this machine
     * has - so it proves the rule is in the instructions the model is sent, for Arabic and for English, and that it
     * forbids a third language. The Russian reply came from a build whose only rule was one clause long.
     */
    private static boolean replyLanguageRule() {
        String p = com.ryxo.ai.chat.ContextBuilder.PERSONA.toLowerCase();
        // One sentence, and not the one that named a list of languages: measured on the same eleven asks, the
        // enumerated version produced two answers in the wrong script and turned 26 plus 16 into 72 twice.
        return p.contains("answer in the language the user writes in")
                && !p.contains("arabic in, arabic out")
                && !p.contains("english in, english out");
    }


    /**
     * History injection is off unless something switches it on, and when it is on a source has to be an answer.
     *
     * The switch is the whole of this: a captured run showed the injected line quoting the question back, because
     * the snippet was chosen by which message matched best and the question is the message with the question in it.
     * The model read that as a transcript and printed a role word into the answer.
     */
    private static boolean historyInjectionIsOff() {
        try {
            java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("ryxo-inject-test");
            com.ryxo.ai.chat.ConversationStore store = new com.ryxo.ai.chat.ConversationStore(dir);
            com.ryxo.ai.chat.Conversation earlier = store.create("");
            earlier.messages.add(com.ryxo.ai.chat.Message.user("What is the capital of France?"));
            earlier.messages.add(com.ryxo.ai.chat.Message.assistant("The capital of France is Paris.", "test"));
            store.save(earlier);
            com.ryxo.ai.chat.Conversation unanswered = store.create("");
            unanswered.messages.add(com.ryxo.ai.chat.Message.user("What is the capital of Belgium?"));
            store.save(unanswered);
            com.ryxo.ai.chat.ConversationIndex index = new com.ryxo.ai.chat.ConversationIndex(store);
            com.ryxo.ai.chat.ContextBuilder.HistoryLookup old = com.ryxo.ai.chat.ContextBuilder.historyLookup;
            com.ryxo.ai.chat.ContextBuilder.historyLookup = (q, except) -> index.recall(q, 3, except);
            com.ryxo.ai.chat.Conversation now = new com.ryxo.ai.chat.Conversation("now");
            now.messages.add(com.ryxo.ai.chat.Message.user("What is the capital of France?"));

            com.ryxo.ai.chat.ContextBuilder.historyInjection = false;
            com.ryxo.ai.chat.ContextBuilder.Context off =
                    com.ryxo.ai.chat.ContextBuilder.build(now, "What is the capital of France?", 3584, null, null, null);
            boolean ok = off.usedSources.isEmpty()
                    && !off.messages.get(0).content.contains("From the user's other conversations");

            com.ryxo.ai.chat.ContextBuilder.historyInjection = true;
            com.ryxo.ai.chat.ContextBuilder.Context on =
                    com.ryxo.ai.chat.ContextBuilder.build(now, "What is the capital of France?", 3584, null, null, null);
            ok &= !on.usedSources.isEmpty()
                    && on.messages.get(0).content.contains("The capital of France is Paris.")
                    && !on.messages.get(0).content.contains(": \"What is the capital of France?\"");
            com.ryxo.ai.chat.ContextBuilder.historyInjection = false;
            com.ryxo.ai.chat.ContextBuilder.historyLookup = old;

            // A conversation that has not been answered is not a source, however well it matches.
            ok &= index.search("capital belgium", 3).isEmpty();
            com.ryxo.ai.core.Util.deleteTree(dir);
            return ok;
        } catch (Exception e) {
            return false;
        }
    }


    /**
     * An answer with nothing in it is recognised, asked for once more, and then said in words.
     *
     * The classifier is what is tested here: the retry itself needs a running engine, and this machine has neither an
     * engine nor a model. What the test can prove is that the three shapes that draw an empty bubble are caught, that a
     * real answer is not caught, and that the sentence shown in their place exists in both languages.
     */
    private static boolean emptyAnswerIsHandled() {
        boolean ok = com.ryxo.ai.chat.ChatService.isEmptyAnswer("", "")
                && com.ryxo.ai.chat.ChatService.isEmptyAnswer("   \n\t ", "")
                && com.ryxo.ai.chat.ChatService.isEmptyAnswer("```\n```", "")
                && com.ryxo.ai.chat.ChatService.isEmptyAnswer("```", "")
                && com.ryxo.ai.chat.ChatService.isEmptyAnswer(null, " \n ");
        ok &= !com.ryxo.ai.chat.ChatService.isEmptyAnswer("The answer is 42.", "")
                && !com.ryxo.ai.chat.ChatService.isEmptyAnswer("", "42")
                && !com.ryxo.ai.chat.ChatService.isEmptyAnswer("```\nint x = 1;\n```", "");
        // Read the two tables from the classpath rather than switching the interface language: another test reads
        // Persona names straight out of the English table and depends on the catalogue not being loaded.
        String en = tableWord("/i18n/en.tsv", "chat.modelStopped");
        String ar = tableWord("/i18n/ar.tsv", "chat.modelStopped");
        ok &= !en.isEmpty() && !ar.isEmpty() && !en.equals(ar)
                && ar.codePoints().anyMatch(ch -> ch >= 0x0600 && ch <= 0x06FF);
        // A stream that dies mid-answer keeps what arrived and says it stopped; nothing arrived is still an error.
        String kept = com.ryxo.ai.chat.ChatService.keptPartial("  The answer is 4");
        ok &= kept != null && kept.startsWith("The answer is 4") && kept.length() > "The answer is 4".length();
        ok &= com.ryxo.ai.chat.ChatService.keptPartial("   ") == null
                && com.ryxo.ai.chat.ChatService.keptPartial(null) == null;
        // Latin but not English: the Arabizi case, which no script rule can see.
        ok &= com.ryxo.ai.chat.ChatService.latinButNotEnglish("Write a short paragraph about Cairo.",
                "Caire 3la al-3andek, 7otre w 7otro mokhtalif! Misr el-kubra tawel el-7omour ma7ana, keda 7afana awlan "
                        + "min 10 million ahl wel-qaryah. Masa9at kenti 3la al-nil, 7afrna el-7erid wa el-3amal.", 0.10);
        ok &= !com.ryxo.ai.chat.ChatService.latinButNotEnglish("Write a short paragraph about Cairo.",
                "Cairo is the capital of Egypt and the largest city in the Arab world. It sits on the Nile, and it has "
                        + "been the centre of trade and learning for more than a thousand years.", 0.10);
        // A person who writes in Arabizi gets an Arabizi answer: the question is judged the same way, not by script.
        ok &= !com.ryxo.ai.chat.ChatService.latinButNotEnglish("3ayez paragraph 3an el-qahira",
                "El-qahira heya el-3asema bta3et masr, w heya kbera awi w fiiha nas ktir, w el-nil gambaha.", 0.10);
        // Too short to judge, so a bare number or a one-line answer is never retried for this.
        ok &= !com.ryxo.ai.chat.ChatService.latinButNotEnglish("What is 26 plus 16?", "42", 0.10);
        // The start rule: an answer that does not open in the question's script is caught even when most of it is.
        ok &= com.ryxo.ai.chat.ChatService.wrongLanguage("Write a short paragraph about Cairo.",
                "\u0642\u0631\u064a\u0648 \u0628\u0633 \u062d\u064a\u0643\u0648\u0646 \u0641\u064a \u062c\u0645\u0644\u0629\u060c \u064a\u0639\u0646\u064a \u0639\u0634\u0627\u0646 \u0646\u062e\u0644\u064a\u0647\u0627 \u0642\u0635\u064a\u0631\u0629. "
                        + "Cairo is a large city on the Nile, and it has been the centre of the country for centuries.");
        // The third-script run: an answer that opens correctly and then wanders into Chinese.
        ok &= com.ryxo.ai.chat.ChatService.wrongLanguage("Write a short paragraph about Cairo.",
                "Cairo is a large city on the Nile. \u5f00\u7f57\u662f\u57c3\u53ca\u7684\u9996\u90fd\u548c\u6700\u5927\u57ce\u5e02\uff0c\u4e5f\u662f\u975e\u6d32\u6700\u5927\u7684\u57ce\u5e02\u4e4b\u4e00\u3002");
        ok &= !com.ryxo.ai.chat.ChatService.wrongLanguage("Write a short paragraph about Cairo.",
                "Cairo is a large city on the Nile, and it has been the centre of the country for centuries.");
        ok &= !com.ryxo.ai.chat.ChatService.wrongLanguage("\u0627\u0643\u062a\u0628 \u0641\u0642\u0631\u0629 \u0639\u0646 \u0627\u0644\u0642\u0627\u0647\u0631\u0629",
                "\u0627\u0644\u0642\u0627\u0647\u0631\u0629 \u0645\u062f\u064a\u0646\u0629 \u0643\u0628\u064a\u0631\u0629 \u0639\u0644\u0649 \u0627\u0644\u0646\u064a\u0644.");
        // The language net: a wrong script is caught, and a bare number is not a wrong script.
        ok &= com.ryxo.ai.chat.ChatService.wrongLanguage("What is 17 times 3?", "\u0661\u0667 \u0636\u0631\u0628 \u0663 \u064A\u0633\u0627\u0648\u064A \u0665\u0661");
        ok &= com.ryxo.ai.chat.ChatService.wrongLanguage("\u0625\u064A\u0647 \u0639\u0627\u0635\u0645\u0629 \u0645\u0635\u0631\u061F", "Cairo is the capital.");
        ok &= !com.ryxo.ai.chat.ChatService.wrongLanguage("What is 26 plus 16?", "42");
        ok &= !com.ryxo.ai.chat.ChatService.wrongLanguage("What is 26 plus 16?", "26 plus 16 is 42.");
        ok &= !com.ryxo.ai.chat.ChatService.wrongLanguage("\u0625\u064A\u0647 \u0639\u0627\u0635\u0645\u0629 \u0645\u0635\u0631\u061F", "\u0639\u0627\u0635\u0645\u0629 \u0645\u0635\u0631 \u0647\u064A \u0627\u0644\u0642\u0627\u0647\u0631\u0629.");
        // The busy sentence must not tell a person to press something the screen does not have.
        String busyEn = tableWord("/i18n/en.tsv", "persona.female.busy") + " " + tableWord("/i18n/en.tsv", "persona.male.busy");
        String busyAr = tableWord("/i18n/ar.tsv", "persona.female.busy") + " " + tableWord("/i18n/ar.tsv", "persona.male.busy");
        ok &= !busyEn.toLowerCase().contains("stop that one first") && !busyAr.contains("\u0648\u0642\u0651\u0641 \u0627\u0644\u0631\u062f")
                && busyEn.toLowerCase().contains("wait for") && busyAr.contains("\u0627\u0633\u062a\u0646\u0649");
        String cutEn = tableWord("/i18n/en.tsv", "chat.cutShort");
        String cutAr = tableWord("/i18n/ar.tsv", "chat.cutShort");
        ok &= !cutEn.isEmpty() && !cutAr.isEmpty() && !cutEn.equals(cutAr)
                && cutAr.codePoints().anyMatch(ch -> ch >= 0x0600 && ch <= 0x06FF);
        return ok;
    }


    /**
     * A question typed while an answer is in flight is refused before it touches anything.
     *
     * The runner reproduced the old shape: the second question was appended to the conversation and saved, the bubble
     * appeared, the composer was cleared, and nothing ever answered it. The guard is now the first thing send() does,
     * and false means nothing was taken.
     */
    private static boolean aRefusedSendTakesNothing() {
        try {
            java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("ryxo-busy-send");
            com.ryxo.ai.chat.ConversationStore store = new com.ryxo.ai.chat.ConversationStore(dir);
            com.ryxo.ai.chat.Conversation c = store.create("");
            com.ryxo.ai.chat.ChatService service =
                    new com.ryxo.ai.chat.ChatService(store, null, null, null, null);
            java.lang.reflect.Field busy = com.ryxo.ai.chat.ChatService.class.getDeclaredField("busy");
            busy.setAccessible(true);
            busy.setBoolean(service, true);
            final boolean[] refused = {false};
            boolean taken = service.send(c, "what about the second question?", new com.ryxo.ai.chat.ChatService.Stream() {
                @Override public void onToken(String piece) { }
                @Override public void onDone(com.ryxo.ai.chat.Message m,
                                             com.ryxo.ai.chat.ContextBuilder.Context ctx) { }
                @Override public void onError(String message) { refused[0] = true; }
            });
            boolean ok = !taken && refused[0] && c.messages.isEmpty();
            // And the reason it gives is the one that does not name a control the screen does not have.
            com.ryxo.ai.core.Util.deleteTree(dir);
            return ok;
        } catch (Exception e) {
            return false;
        }
    }


    /** The request that goes to the local server carries the stop sequences, so an answer ends instead of wandering. */
    private static boolean requestCarriesStops() {
        java.util.List<com.ryxo.ai.engine.ChatMessage> msgs = new java.util.ArrayList<com.ryxo.ai.engine.ChatMessage>();
        msgs.add(com.ryxo.ai.engine.ChatMessage.system("persona"));
        msgs.add(com.ryxo.ai.engine.ChatMessage.user("What is 26 plus 16?"));
        com.ryxo.ai.engine.GenParams params = com.ryxo.ai.engine.GenParams.defaults();
        java.util.Map<String, Object> body = com.ryxo.ai.engine.LlamaCppEngine.requestBody(msgs, params);
        java.util.List<String> stop = com.ryxo.ai.core.Json.strList(body.get("stop"));
        boolean ok = stop.contains("\nassistant") && stop.contains("\nuser")
                && stop.contains("Lisa:") && stop.contains("\nLisa:")
                && stop.contains("<|im_start|>") && stop.contains("<|im_end|>");
        // A real answer that uses the words must come through whole: no bare role word may be a stop.
        ok &= !stop.contains("assistant") && !stop.contains("user");
        String prose = "The word user means a person using the app, and assistant is the reply.";
        for (String st : stop) ok &= !prose.contains(st);
        java.util.List<Object> sent = com.ryxo.ai.core.Json.arr(body.get("messages"));
        ok &= sent.size() == 2 && "system".equals(com.ryxo.ai.core.Json.str(
                com.ryxo.ai.core.Json.obj(sent.get(0)).get("role"), ""));
        return ok;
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

    /** Pace has to change the sound, not only a label. The voices themselves are eight separate recordings. */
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
            double slow = 0.8;
            double fast = 1.3;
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
            com.ryxo.ai.chat.ContextBuilder.historyLookup = (q, except) -> java.util.Arrays.asList(
                    "From the conversation \"Bakery receipts\" (2026-12-01): \"58mm wide receipt\"");
            // The mechanism, not the default: injection ships off, so a test of what it does has to switch it on.
            com.ryxo.ai.chat.ContextBuilder.historyInjection = true;
            com.ryxo.ai.chat.Conversation c = new com.ryxo.ai.chat.Conversation("t");
            com.ryxo.ai.chat.ContextBuilder.Context ctx = com.ryxo.ai.chat.ContextBuilder.build(
                    c, "what did we decide about receipts", 2048, null, new java.util.ArrayList<String>(), null);
            String system = ctx.messages.get(0).content;
            boolean ok = system.contains("Bakery receipts") && system.contains("58mm wide receipt")
                    && ctx.usedSources.size() > 0;
            com.ryxo.ai.chat.ContextBuilder.historyLookup = null;
            com.ryxo.ai.chat.ContextBuilder.historyInjection = false;
            return ok;
        } catch (Exception e) {
            return false;
        }
    }

    /** Builds two conversations in a temp store and asks the index about one of them. */
    /**
     * What the history search offers as a source, on a fixture built here rather than a real conversation.
     *
     * The fixture is small on purpose: the rule under test is "two distinct words, matched on their boundaries",
     * and it has to hold the same way on a machine with six conversations and on one with six hundred.
     */
    private static boolean historyIndexWorks() {
        try {
            java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("ryxo-index-test");
            com.ryxo.ai.chat.ConversationStore store = new com.ryxo.ai.chat.ConversationStore(dir);
            com.ryxo.ai.chat.Conversation bakery = store.create("m1");
            bakery.messages.add(com.ryxo.ai.chat.Message.user("I want the bakery app to print receipts on a thermal printer"));
            bakery.messages.add(com.ryxo.ai.chat.Message.assistant("Then the receipt layout should be 58mm wide.", "m1"));
            bakery.title = "Bakery receipts";
            store.save(bakery);
            com.ryxo.ai.chat.Conversation trip = store.create("m1");
            trip.messages.add(com.ryxo.ai.chat.Message.user("Plan the trip to Alexandria next month"));
            trip.messages.add(com.ryxo.ai.chat.Message.assistant("We booked the Cecil hotel in Alexandria for the weekend.", "m1"));
            trip.title = "Alexandria trip";
            store.save(trip);
            com.ryxo.ai.chat.Conversation car = store.create("m1");
            car.messages.add(com.ryxo.ai.chat.Message.user("What did the garage say about the car?"));
            car.messages.add(com.ryxo.ai.chat.Message.assistant("The garage said the brakes need replacing before winter.", "m1"));
            car.title = "Car service";
            store.save(car);
            com.ryxo.ai.chat.Conversation cat = store.create("m1");
            cat.messages.add(com.ryxo.ai.chat.Message.user("When does the cat take her medicine?"));
            cat.messages.add(com.ryxo.ai.chat.Message.assistant("She takes half a tablet every morning with food.", "m1"));
            cat.title = "The cat's medicine";
            store.save(cat);
            com.ryxo.ai.chat.Conversation factory = store.create("m1");
            factory.messages.add(com.ryxo.ai.chat.Message.user("\u0627\u0645\u062a\u0649 \u0627\u0644\u062a\u0642\u0631\u064a\u0631 \u0627\u0644\u0634\u0647\u0631\u064a\u061f"));
            factory.messages.add(com.ryxo.ai.chat.Message.assistant("\u0627\u0644\u0645\u0635\u0646\u0639 \u062c\u0627\u0647\u0632 \u0648\u0627\u0644\u062a\u0642\u0631\u064a\u0631 \u0627\u0644\u0634\u0647\u0631\u064a \u064a\u0648\u0645 \u0627\u0644\u062e\u0645\u064a\u0633.", "m1"));
            factory.title = "\u062a\u0642\u0631\u064a\u0631 \u0627\u0644\u0645\u0635\u0646\u0639";
            store.save(factory);
            com.ryxo.ai.chat.ConversationIndex index = new com.ryxo.ai.chat.ConversationIndex(store);

            boolean ok = true;

            java.util.List<com.ryxo.ai.chat.ConversationIndex.Hit> hits =
                    index.search("what width did we pick for the bakery receipt", 3);
            // The citation names the conversation the way the sidebar does now, and quotes the line that matched.
            ok &= !hits.isEmpty() && hits.get(0).conversationId.equals(bakery.id)
                    && hits.get(0).citation().contains("58mm wide");

            // One word is not evidence, even when it is the right word: this question names the car but matches only
            // "brakes", and injecting the passage on that alone is how a small model ends up answering about brakes.
            ok &= index.search("when do the brakes get replaced?", 3).isEmpty();
            ok &= index.search("translate good morning into French", 3).isEmpty();
            // "book" is inside "booked" as letters, not as a word.
            ok &= index.search("recommend a book about the sea", 3).isEmpty();
            ok &= !com.ryxo.ai.chat.ConversationIndex.matchesWord("we booked the cecil hotel", "book");
            ok &= com.ryxo.ai.chat.ConversationIndex.matchesWord("two books about the sea", "book");

            // Arabic: the article on the front of the word is the same word, and a different word is not.
            ok &= com.ryxo.ai.chat.ConversationIndex.matchesWord(
                    "\u0627\u0644\u062a\u0642\u0631\u064a\u0631 \u0627\u0644\u0634\u0647\u0631\u064a", "\u062a\u0642\u0631\u064a\u0631");
            ok &= com.ryxo.ai.chat.ConversationIndex.matchesWord(
                    "\u0643\u062a\u0627\u0628\u0647 \u0639\u0644\u0649 \u0627\u0644\u0637\u0627\u0648\u0644\u0629", "\u0643\u062a\u0627\u0628");
            ok &= !com.ryxo.ai.chat.ConversationIndex.matchesWord("\u0628\u064a\u0636 \u0641\u064a \u0627\u0644\u062b\u0644\u0627\u062c\u0629", "\u0628\u064a\u062a");
            java.util.List<com.ryxo.ai.chat.ConversationIndex.Hit> arabic =
                    index.search("\u062a\u0642\u0631\u064a\u0631 \u0627\u0644\u0645\u0635\u0646\u0639 \u062e\u0644\u0635\u061f", 3);
            ok &= !arabic.isEmpty() && arabic.get(0).conversationId.equals(factory.id);
            // The conversation being answered is never its own source.
            ok &= index.search("\u062a\u0642\u0631\u064a\u0631 \u0627\u0644\u0645\u0635\u0646\u0639 \u062e\u0644\u0635\u061f", 3, factory.id).isEmpty();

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
        // Max installs the same 7B at Q4_K_M: 4,683,073,632 bytes of weights instead of 5,444,831,360.
        check("Max is 6.51 GB", max.totalBytes() == 6_508_167_631L, max.totalBytes() + " bytes, " + max.totalGb());
        long voiceDown = 0, voiceInstalled = 0;
        int voiceSteps = 0;
        for (InstallPlan.Step s : inf.steps()) {
            if ("voice-runtime".equals(s.kind)) { voiceDown += s.bytes; voiceInstalled += s.installedBytes; voiceSteps++; }
        }
        check("the voice runtime is two published parts, 307 MB to download and 1.1 GB on disk",
                voiceSteps == 2 && voiceDown == 306_876_399L && voiceInstalled == 1_099_623_419L,
                voiceSteps + " steps, " + voiceDown + " bytes to download, " + voiceInstalled + " on disk");
        // Infinity keeps the largest quantisation of the same 7B (Q8_0, 8,098,525,408 bytes in three shards).
        check("Infinity is 10.38 GB to download and 11.27 GB on disk, with nothing left waiting",
                inf.totalBytes() == 10_376_392_511L && inf.optionalBytes() == 1_801_263_255L && inf.pendingBytes() == 0
                        && inf.totalBytes() - voiceDown + voiceInstalled + InstallPlan.APP_BYTES
                        == 11_274_334_080L,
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
                && inf.bytesFor("core") == 6_862_484_527L, inf.bytesFor("core") + " core");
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




    /**
     * The eight voices are eight different recordings: four women and four men, each with its own file, its own
     * checksum and its own licence, and at least one woman and one man who read Arabic. A list of eight names that
     * pointed at one file would pass a glance and fail here.
     */
    private static void testVoiceCatalog() {
        java.util.List<com.ryxo.ai.voice.VoiceProfile> all = com.ryxo.ai.voice.VoiceProfile.ALL;
        check("there are eight voices", all.size() == 8, String.valueOf(all.size()));
        int women = com.ryxo.ai.voice.VoiceProfile.women().size();
        int men = com.ryxo.ai.voice.VoiceProfile.men().size();
        check("four women and four men", women == 4 && men == 4, women + " women, " + men + " men");
        boolean complete = true;
        StringBuilder why = new StringBuilder();
        java.util.Set<String> models = new java.util.HashSet<String>();
        for (com.ryxo.ai.voice.VoiceProfile p : all) {
            boolean ok = p.bytes > 1000000 && p.license != null && !p.license.isEmpty()
                    && p.languages != null && !p.languages.isEmpty() && p.name != null && !p.name.isEmpty()
                    && p.nameAr != null && !p.nameAr.isEmpty();
            if (!ok) { complete = false; why.append(p.id).append(" "); }
            models.add(p.componentId);
        }
        check("every voice carries a size, a licence, a name and a language", complete, why.toString());
        check("no two voices are the same record", models.size() == all.size(), String.valueOf(models.size()));
        boolean arabic = com.ryxo.ai.voice.VoiceProfile.firstReading("ar") != null
                && !com.ryxo.ai.voice.VoiceProfile.firstReading("ar").persona.isEmpty();
        boolean arabicWoman = false;
        boolean arabicMan = false;
        for (com.ryxo.ai.voice.VoiceProfile p : all) {
            if (p.reads("ar") && p.female()) arabicWoman = true;
            if (p.reads("ar") && !p.female()) arabicMan = true;
        }
        check("a woman and a man both read Arabic", arabic && arabicWoman && arabicMan,
                "woman=" + arabicWoman + " man=" + arabicMan);
        // A voice is one language family in this set, so the page has to be able to say which one it reads.
        boolean labelled = true;
        for (com.ryxo.ai.voice.VoiceProfile p : all) {
            if (p.reads("ar") && p.reads("en")) labelled = false;
            if (p.languagesText().isEmpty()) labelled = false;
        }
        check("every voice says which language it reads", labelled, "");
        // The catalogue the installer reads and the list the page shows are the same record.
        boolean same = true;
        com.ryxo.ai.engine.RuntimeCatalog cat = com.ryxo.ai.engine.RuntimeCatalog.load();
        for (com.ryxo.ai.voice.VoiceProfile p : all) {
            com.ryxo.ai.engine.RuntimeComponent c = cat.voiceModel(p.componentId);
            if (c == null || c.sha256.length() != 64 || c.configSha256.length() != 64
                    || c.configUrl.isEmpty() || c.bytes != p.bytes) same = false;
        }
        check("every voice has its own checksummed files in the catalogue", same, "");
        check("a speech runtime is recorded for both platforms",
                cat.voiceRuntime("linux-x64") != null && cat.voiceRuntime("windows-x64") != null, "");
    }


    /**
     * The press that makes a model the one in use must record it, and the record must be on disk.
     *
     * This is the check the suite was missing: 214 checks passed on a build where "Use this engine" left the state
     * file with an empty active model, so nothing here covered the one press a fresh install depends on.
     */
    private static void testActivationRecordsItself() {
        java.nio.file.Path dir = null;
        try {
            dir = java.nio.file.Files.createTempDirectory("ryxo-activate-test");
            java.util.Map<String, Object> root = new java.util.LinkedHashMap<String, Object>();
            java.util.List<Object> models = new java.util.ArrayList<Object>();
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<String, Object>();
            m.put("id", "test-model");
            m.put("level", "compact");
            m.put("name", "Test Model");
            m.put("quantization", "Q4");
            java.util.List<Object> files = new java.util.ArrayList<Object>();
            java.util.Map<String, Object> f = new java.util.LinkedHashMap<String, Object>();
            f.put("name", "test-model.gguf");
            f.put("url", "https://example.invalid/test-model.gguf");
            f.put("bytes", 11);
            f.put("sha256", "");
            files.add(f);
            m.put("files", files);
            models.add(m);
            root.put("models", models);
            com.ryxo.ai.models.ModelCatalog catalog = com.ryxo.ai.models.ModelCatalog.fromJson(root);
            com.ryxo.ai.models.ModelManager manager = new com.ryxo.ai.models.ModelManager(catalog, dir);
            com.ryxo.ai.models.ModelSpec spec = catalog.byId("test-model");
            java.nio.file.Path file = manager.filePath(spec, spec.files.get(0));
            java.nio.file.Files.createDirectories(file.getParent());
            java.nio.file.Files.write(file, "hello world".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            manager.activate(spec);
            String written = java.nio.file.Files.readString(dir.resolve(".state.json"),
                    java.nio.charset.StandardCharsets.UTF_8);
            boolean recorded = written.contains("\"active\": \"test-model\"");
            check("activating a model records it in the state file", recorded, written.replace('\n', ' ').substring(0, Math.min(80, written.length())));
            check("the active model is the one that was pressed", manager.activeSpec() != null
                    && "test-model".equals(manager.activeSpec().id), String.valueOf(manager.activeId()));
            // A model whose file is not there must not become active, and must say why.
            java.nio.file.Files.delete(file);
            manager.activate(spec);
            String after = java.nio.file.Files.readString(dir.resolve(".state.json"),
                    java.nio.charset.StandardCharsets.UTF_8);
            boolean kept = after.contains("\"active\": \"test-model\"");
            boolean explained = manager.status(spec).error != null && !manager.status(spec).error.isEmpty();
            check("a model with no file is refused, and the reason is recorded", kept && explained,
                    "kept=" + kept + " reason=" + manager.status(spec).error);
            Util.deleteTree(dir);
        } catch (Exception e) {
            check("activating a model records it in the state file", false, String.valueOf(e));
            if (dir != null) {
                try { Util.deleteTree(dir); } catch (Exception ignored) { }
            }
        }
    }


    /**
     * The descriptor this app writes about itself must name the edition, whoever writes it.
     *
     * It did not: the boot wrote the edition and the settings panel wrote an empty one over it, so the file the other
     * app reads said the edition was unknown while the window said Infinity.
     */
    private static void testLinkKeepsEdition() {
        java.nio.file.Path dir = null;
        try {
            dir = java.nio.file.Files.createTempDirectory("ryxo-link-edition");
            com.ryxo.ai.link.DesktopLink.writeOwnForEdition(dir, "1.0.0", "infinity");
            String first = java.nio.file.Files.readString(dir.resolve("ryxo-link.json"), java.nio.charset.StandardCharsets.UTF_8);
            check("the link file names the edition the app is running as",
                    first.contains("\"edition\": \"infinity\""), first.replace('\n', ' ').substring(0, Math.min(120, first.length())));
            // The second writer is the one that used to erase it. It goes through the same call now.
            com.ryxo.ai.link.DesktopLink.writeOwnForEdition(dir, "1.0.0", "infinity");
            String second = java.nio.file.Files.readString(dir.resolve("ryxo-link.json"), java.nio.charset.StandardCharsets.UTF_8);
            check("writing the descriptor twice keeps the edition", second.contains("\"edition\": \"infinity\""), "");
            com.ryxo.ai.link.DesktopLink.writeOwnForEdition(dir, "1.0.0", "lite");
            String third = java.nio.file.Files.readString(dir.resolve("ryxo-link.json"), java.nio.charset.StandardCharsets.UTF_8);
            check("a different edition is written when the app runs as one", third.contains("\"edition\": \"lite\""), "");
            Util.deleteTree(dir);
        } catch (Exception e) {
            check("the link file names the edition the app is running as", false, String.valueOf(e));
            if (dir != null) { try { Util.deleteTree(dir); } catch (Exception ignored) { } }
        }
    }

    /**
     * The setup starts with every optional component switched off.
     *
     * The screen promises that it downloads only what is agreed to, and the optional image component is 1.78 GB, so a
     * ticked box that nobody ticked is a download nobody agreed to.
     */
    private static void testOptionalComponentsStartOff() {
        com.ryxo.ai.install.InstallPlan plan = com.ryxo.ai.install.InstallPlan.forEdition(
                "infinity", com.ryxo.ai.engine.RuntimeCatalog.platformId(), false);
        java.util.Set<String> off = com.ryxo.ai.install.SetupDefaults.initiallyDeclined(plan);
        int optionalSteps = 0;
        boolean allOff = true;
        long optionalBytes = 0;
        for (com.ryxo.ai.install.InstallPlan.Step st : plan.steps()) {
            if (!st.optional) continue;
            optionalSteps++;
            optionalBytes += st.bytes;
            if (!off.contains(st.component)) allOff = false;
        }
        check("the setup starts with the optional components switched off", optionalSteps > 0 && allOff,
                optionalSteps + " optional component(s), " + off.size() + " switched off");
        check("switched off means their bytes are not in the download",
                com.ryxo.ai.install.SetupDefaults.declinedBytes(plan, off) == optionalBytes,
                com.ryxo.ai.install.SetupDefaults.declinedBytes(plan, off) + " of " + optionalBytes);
        // Ticking one takes it back into the download, and only that one.
        java.util.Set<String> oneBack = new java.util.LinkedHashSet<String>(off);
        String first = off.isEmpty() ? "" : off.iterator().next();
        oneBack.remove(first);
        check("ticking one component adds back only its own bytes",
                com.ryxo.ai.install.SetupDefaults.declinedBytes(plan, oneBack) < optionalBytes
                        || optionalBytes == 0, String.valueOf(optionalBytes));
    }


    /**
     * A two-shard model must keep its shard names when it is opened from the encrypted cache.
     *
     * The cache used to flatten a component into one file named after the component id plus a suffix, so a shard
     * arrived as "engine<name>.gguf-<hash>.bin" and llama.cpp refused to load it: "invalid split file name". A
     * single-shard model would never have caught it, which is why this test uses two shards and checks the names.
     */
    private static void testSplitModelKeepsItsShardNames() {
        java.nio.file.Path dir = null;
        try {
            dir = java.nio.file.Files.createTempDirectory("ryxo-split-model");
            String[] shards = {"test-split-00001-of-00002.gguf", "test-split-00002-of-00002.gguf"};
            java.util.Map<String, Object> root = new java.util.LinkedHashMap<String, Object>();
            java.util.List<Object> models = new java.util.ArrayList<Object>();
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<String, Object>();
            m.put("id", "test-split");
            m.put("level", "large");
            m.put("name", "Test Split");
            m.put("quantization", "Q4");
            java.util.List<Object> files = new java.util.ArrayList<Object>();
            for (String shard : shards) {
                java.util.Map<String, Object> f = new java.util.LinkedHashMap<String, Object>();
                f.put("name", shard);
                f.put("url", "https://example.invalid/" + shard);
                f.put("bytes", 32);
                f.put("sha256", "");
                files.add(f);
            }
            m.put("files", files);
            models.add(m);
            root.put("models", models);
            com.ryxo.ai.models.ModelCatalog catalog = com.ryxo.ai.models.ModelCatalog.fromJson(root);
            com.ryxo.ai.models.ModelManager manager = new com.ryxo.ai.models.ModelManager(catalog, dir);
            com.ryxo.ai.models.ModelSpec spec = catalog.byId("test-split");
            // Install them the way the installer does: encrypted, beside the plain name.
            java.nio.file.Path plainDir = java.nio.file.Files.createDirectories(manager.dir(spec));
            com.ryxo.ai.crypto.InstallKey key = com.ryxo.ai.crypto.InstallKey.loadOrCreate();
            for (String shard : shards) {
                java.nio.file.Path plain = plainDir.resolve(shard);
                java.nio.file.Files.write(plain, ("shard bytes of " + shard).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                com.ryxo.ai.crypto.ComponentCipher.encrypt(plain, plainDir.resolve(shard + ".ryxo"), "engine:" + shard, key);
                java.nio.file.Files.delete(plain);
            }
            java.nio.file.Path first = manager.filePath(spec, spec.files.get(0));
            java.nio.file.Path second = manager.filePath(spec, spec.files.get(1));
            check("a shard opened from the cache keeps its own name",
                    first != null && first.getFileName().toString().equals(shards[0]),
                    String.valueOf(first));
            check("the first shard still ends in -00001-of-00002.gguf, which llama.cpp requires",
                    first != null && first.getFileName().toString().endsWith("-00001-of-00002.gguf"), String.valueOf(first));
            check("both shards sit in the same directory",
                    first != null && second != null && first.getParent().equals(second.getParent()),
                    String.valueOf(second));
            check("the two shards are different files", first != null && second != null && !first.equals(second), "");
            com.ryxo.ai.crypto.ComponentVault.clearCache();
            Util.deleteTree(dir);
        } catch (Exception e) {
            check("a shard opened from the cache keeps its own name", false, String.valueOf(e));
            if (dir != null) { try { Util.deleteTree(dir); } catch (Exception ignored) { } }
        }
    }


    /**
     * The voice's Python and torch parts are Linux builds and must not be in a Windows plan.
     *
     * They were: a Windows install fetched voice-python-linux-x64.tar.gz and voice-torch-linux-x64.tar.gz, 292.8 MB
     * of files that cannot run there.
     */
    private static void testVoicePartsFollowThePlatform() {
        com.ryxo.ai.install.InstallPlan windows = com.ryxo.ai.install.InstallPlan.forEdition("infinity", "windows-x64", false);
        com.ryxo.ai.install.InstallPlan linux = com.ryxo.ai.install.InstallPlan.forEdition("infinity", "linux-x64", false);
        boolean windowsHasVoiceRuntime = false;
        long windowsVoiceBytes = 0;
        for (com.ryxo.ai.install.InstallPlan.Step st : windows.steps()) {
            if ("voice-runtime".equals(st.kind)) {
                windowsHasVoiceRuntime = true;
                windowsVoiceBytes += st.bytes;
            }
        }
        check("a Windows plan carries no Linux voice runtime", !windowsHasVoiceRuntime,
                windowsVoiceBytes + " bytes of voice runtime");
        boolean linuxHasVoiceRuntime = false;
        for (com.ryxo.ai.install.InstallPlan.Step st : linux.steps()) {
            if ("voice-runtime".equals(st.kind)) linuxHasVoiceRuntime = true;
        }
        check("a Linux plan still carries the voice runtime", linuxHasVoiceRuntime, "");
    }


    /**
     * The Voice page's own download of the Egyptian engine must refuse on a platform it cannot run on.
     *
     * The setup plan was gated first; the page's button went down a different road to the same 292.8 MB of Linux
     * files. Same gate, same rule: no build for this platform, no download.
     */
    private static void testEgyptianVoiceIsNotOfferedElsewhere() {
        check("the Egyptian voice is offered on Linux",
                com.ryxo.ai.voice.tts.NamaaModelManager.supportedOn("linux-x64"), "");
        check("the Egyptian voice is not offered on Windows",
                !com.ryxo.ai.voice.tts.NamaaModelManager.supportedOn("windows-x64"), "");
        check("the Egyptian voice is not offered on macOS either",
                !com.ryxo.ai.voice.tts.NamaaModelManager.supportedOn("macos-arm64"), "");
    }

    /** The name the assistant carries comes from the voice, and both names exist in both languages. */
    private static void testPersona() {
        String was = com.ryxo.ai.chat.Persona.id();
        com.ryxo.ai.voice.VoiceProfile aWoman = com.ryxo.ai.voice.VoiceProfile.women().isEmpty()
                ? null : com.ryxo.ai.voice.VoiceProfile.women().get(0);
        com.ryxo.ai.chat.Persona.useVoiceProfile(aWoman == null ? "" : aWoman.id);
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


    /** One model, installed the way the installer writes it, in a directory of its own. */
    private static com.ryxo.ai.models.ModelSpec installOneModelForEngineTest(java.nio.file.Path dir,
            com.ryxo.ai.models.ModelManager[] out) throws Exception {
        java.util.Map<String, Object> root = new java.util.LinkedHashMap<String, Object>();
        java.util.List<Object> models = new java.util.ArrayList<Object>();
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<String, Object>();
        m.put("id", "test-engine");
        m.put("level", "large");
        m.put("name", "Test Engine");
        m.put("quantization", "Q4");
        java.util.List<Object> files = new java.util.ArrayList<Object>();
        java.util.Map<String, Object> f = new java.util.LinkedHashMap<String, Object>();
        f.put("name", "test-engine.gguf");
        f.put("url", "https://example.invalid/test-engine.gguf");
        f.put("bytes", 32);
        f.put("sha256", "");
        files.add(f);
        m.put("files", files);
        models.add(m);
        root.put("models", models);
        com.ryxo.ai.models.ModelCatalog catalog = com.ryxo.ai.models.ModelCatalog.fromJson(root);
        com.ryxo.ai.models.ModelManager manager = new com.ryxo.ai.models.ModelManager(catalog, dir);
        com.ryxo.ai.models.ModelSpec spec = catalog.byId("test-engine");
        java.nio.file.Path plainDir = java.nio.file.Files.createDirectories(manager.dir(spec));
        java.nio.file.Path plain = plainDir.resolve("test-engine.gguf");
        java.nio.file.Files.write(plain, "0123456789abcdef0123456789abcdef".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        com.ryxo.ai.crypto.ComponentCipher.encrypt(plain, plainDir.resolve("test-engine.gguf.ryxo"),
                "engine:test-engine.gguf", com.ryxo.ai.crypto.InstallKey.loadOrCreate());
        java.nio.file.Files.delete(plain);
        out[0] = manager;
        return spec;
    }

    /**
     * A model that is chosen but not running must not be reported as starting.
     *
     * The status sentence "is starting" came from a refresh that starts nothing, so it stayed on screen for as long as
     * nothing started the engine - which, on a fresh install, was forever. This fails on the old behaviour: an
     * available runtime with a chosen model used to report LOADING.
     */
    private static void testAChosenModelWithNothingRunningIsNotStarting() {
        java.nio.file.Path dir = null;
        try {
            dir = java.nio.file.Files.createTempDirectory("ryxo-engine-status");
            com.ryxo.ai.models.ModelManager[] holder = new com.ryxo.ai.models.ModelManager[1];
            com.ryxo.ai.models.ModelSpec spec = installOneModelForEngineTest(dir, holder);
            com.ryxo.ai.models.ModelManager manager = holder[0];
            java.nio.file.Path rt = java.nio.file.Files.createDirectories(dir.resolve("runtimes"));
            // A runtime that exists, so the engine could start: this is the state the old code called "starting".
            java.nio.file.Path fake = rt.resolve("llama-server");
            java.nio.file.Files.write(fake, "#!/bin/sh\nexit 0\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            fake.toFile().setExecutable(true);
            com.ryxo.ai.engine.EngineManager engines = new com.ryxo.ai.engine.EngineManager(manager,
                    new com.ryxo.ai.engine.RuntimeManager(com.ryxo.ai.engine.RuntimeCatalog.load(), rt),
                    com.ryxo.ai.core.Settings.load(dir.resolve("settings.json")));
            manager.activate(spec);
            engines.refresh();
            check("a chosen model with nothing running is idle, not starting",
                    engines.state() == com.ryxo.ai.engine.EngineManager.State.IDLE, String.valueOf(engines.state()));
            String before = com.ryxo.ai.core.I18n.lang();
            com.ryxo.ai.core.I18n.load("en");
            com.ryxo.ai.core.AiStatus.Status said = com.ryxo.ai.core.AiStatus.of(engines, manager);
            check("and the status line does not say it is starting",
                    said.state != com.ryxo.ai.core.AiStatus.State.LOADING
                            && !said.sentence().toLowerCase(java.util.Locale.ROOT).contains("starting"), said.sentence());
            com.ryxo.ai.core.I18n.load(before);
            check("nothing was started by looking", engines.startAttempts() == 0,
                    engines.startAttempts() + " starts");
            com.ryxo.ai.crypto.ComponentVault.clearCache();
            Util.deleteTree(dir);
        } catch (Exception e) {
            check("a chosen model with nothing running is idle, not starting", false, String.valueOf(e));
            if (dir != null) { try { Util.deleteTree(dir); } catch (Exception ignored) { } }
        }
    }

    /**
     * The press that chooses a model must ask the engine to start it.
     *
     * It did not: the handler recorded the choice and refreshed, and the only starts in the application were the app's
     * own and the setup wizard's. A fresh install that then pressed "Use this engine" sat on "is starting" with an
     * engine that had never been asked to do anything.
     */
    private static void testThePressThatChoosesAModelStartsIt() {
        java.nio.file.Path dir = null;
        try {
            dir = java.nio.file.Files.createTempDirectory("ryxo-start-press");
            com.ryxo.ai.models.ModelManager[] holder = new com.ryxo.ai.models.ModelManager[1];
            com.ryxo.ai.models.ModelSpec spec = installOneModelForEngineTest(dir, holder);
            com.ryxo.ai.models.ModelManager manager = holder[0];
            java.nio.file.Path rt = java.nio.file.Files.createDirectories(dir.resolve("runtimes"));
            java.nio.file.Path fake = rt.resolve("llama-server");
            java.nio.file.Files.write(fake, "#!/bin/sh\nexit 0\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            fake.toFile().setExecutable(true);
            com.ryxo.ai.engine.EngineManager engines = new com.ryxo.ai.engine.EngineManager(manager,
                    new com.ryxo.ai.engine.RuntimeManager(com.ryxo.ai.engine.RuntimeCatalog.load(), rt),
                    com.ryxo.ai.core.Settings.load(dir.resolve("settings.json")));
            final boolean[] refused = {false};
            engines.activateAndStart(spec, () -> { }, message -> refused[0] = true);
            for (int i = 0; i < 200 && engines.state() != com.ryxo.ai.engine.EngineManager.State.ERROR; i++) {
                Thread.sleep(50);
            }
            check("choosing a model asks the engine to start it", engines.startAttempts() >= 1,
                    engines.startAttempts() + " starts");
            check("the model that was pressed is the active one",
                    manager.activeSpec() != null && spec.id.equals(manager.activeSpec().id), "");
            check("a start that cannot finish says why", refused[0]
                    || engines.state() == com.ryxo.ai.engine.EngineManager.State.ERROR, String.valueOf(engines.state()));
            com.ryxo.ai.crypto.ComponentVault.clearCache();
            Util.deleteTree(dir);
        } catch (Exception e) {
            check("choosing a model asks the engine to start it", false, String.valueOf(e));
            if (dir != null) { try { Util.deleteTree(dir); } catch (Exception ignored) { } }
        }
    }


    /**
     * An answer must leave a line in the log naming the model that gave it.
     *
     * The log recorded the start and the load and then nothing, so a person reading it could not tell a question that
     * was answered from one that was never asked. The engine is pointed at a stub server here: the request goes over
     * the same HTTP path the real one uses, and the line is read back from the log's own ring.
     */
    private static void testAnAnswerIsLoggedWithTheModelThatGaveIt() {
        java.nio.file.Path dir = null;
        Process sleeper = null;
        com.sun.net.httpserver.HttpServer server = null;
        try {
            dir = java.nio.file.Files.createTempDirectory("ryxo-answer-log");
            server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
            final StringBuilder requestBody = new StringBuilder();
            server.createContext("/v1/chat/completions", exchange -> {
                requestBody.append(new String(exchange.getRequestBody().readAllBytes(),
                        java.nio.charset.StandardCharsets.UTF_8));
                byte[] body = ("data: {\"choices\":[{\"delta\":{\"content\":\"17 times 3 is 51.\"}}]}\n\n"
                        + "data: [DONE]\n\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, body.length);
                try (java.io.OutputStream o = exchange.getResponseBody()) { o.write(body); }
            });
            server.start();
            com.ryxo.ai.models.ModelManager[] holder = new com.ryxo.ai.models.ModelManager[1];
            com.ryxo.ai.models.ModelSpec spec = installOneModelForEngineTest(dir, holder);
            com.ryxo.ai.engine.LlamaCppEngine engine = new com.ryxo.ai.engine.LlamaCppEngine(dir);
            // A live process stands in for llama-server: loaded() only asks that it is alive.
            sleeper = new ProcessBuilder("sleep", "30").start();
            setField(engine, "server", sleeper);
            setField(engine, "loadedSpec", spec);
            setField(engine, "port", server.getAddress().getPort());
            final StringBuilder got = new StringBuilder();
            final boolean[] done = {false};
            engine.generate(java.util.List.of(new com.ryxo.ai.engine.ChatMessage("user", "What is 17 times 3?")),
                    new com.ryxo.ai.engine.GenParams(64, 0.2, 512, 1, 0), new com.ryxo.ai.engine.TokenListener() {
                        @Override public void onToken(String piece) { got.append(piece); }
                        @Override public void onDone(String full) { done[0] = true; }
                        @Override public void onError(String message) { done[0] = false; }
                    });
            check("the stub server's answer reaches the caller", done[0] && got.toString().contains("51"), got.toString());
            boolean logged = false;
            for (String line : com.ryxo.ai.core.Log.recent(400)) {
                if (line.contains("answer from") && line.contains("Test Engine") && line.contains("characters in")) {
                    logged = true;
                }
            }
            check("the answer leaves a log line naming the model that gave it", logged, "");
            // The temperature a measurement changes must actually reach the request, or a table of answers would be
            // measuring nothing but the default.
            String sent = requestBody.toString();
            check("the request carries the app's sampling settings",
                    sent.contains("\"top_p\":0.9") && sent.contains("\"repeat_penalty\":1.1")
                            && sent.contains("\"temperature\":"), sent.length() + " characters");
            final StringBuilder steady = new StringBuilder();
            engine.generate(java.util.List.of(new com.ryxo.ai.engine.ChatMessage("user", "again")),
                    new com.ryxo.ai.engine.GenParams(64, 0.2, 512, 1, 0), new com.ryxo.ai.engine.TokenListener() {
                        @Override public void onToken(String piece) { }
                        @Override public void onDone(String full) { }
                        @Override public void onError(String message) { }
                    });
            requestBody.setLength(0);
            engine.generate(java.util.List.of(new com.ryxo.ai.engine.ChatMessage("user", "once more")),
                    new com.ryxo.ai.engine.GenParams(64, 0.0, 512, 1, 0), new com.ryxo.ai.engine.TokenListener() {
                        @Override public void onToken(String piece) { }
                        @Override public void onDone(String full) { }
                        @Override public void onError(String message) { }
                    });
            String zero = requestBody.toString();
            check("a temperature of 0 is sent as 0, not as the default",
                    zero.contains("\"temperature\":0.0") || zero.contains("\"temperature\":0,"), zero.length() + " characters");
            Util.deleteTree(dir);
        } catch (Exception e) {
            check("the answer leaves a log line naming the model that gave it", false, String.valueOf(e));
        } finally {
            if (server != null) server.stop(0);
            if (sleeper != null) sleeper.destroyForcibly();
            if (dir != null) { try { Util.deleteTree(dir); } catch (Exception ignored) { } }
        }
    }

    /** Set a private field on an object, for the tests that stand a stub in for a running server. */
    private static void setField(Object target, String name, Object value) throws Exception {
        java.lang.reflect.Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }


    /** One connection to the bridge: a line out, a line back, and the socket closed. */
    private static String bridgeLine(int port, String line) throws Exception {
        try (java.net.Socket s = new java.net.Socket()) {
            s.connect(new java.net.InetSocketAddress("127.0.0.1", port), 4000);
            s.setSoTimeout(15000);
            java.io.OutputStream out = s.getOutputStream();
            out.write((line + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            out.flush();
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(s.getInputStream(), java.nio.charset.StandardCharsets.UTF_8));
            return r.readLine();
        }
    }

    /** Two lines on one connection, the way Desktop uses it: pair, then ask on the same socket. */
    private static String[] bridgePairThenAsk(int port, String pair, String ask) throws Exception {
        try (java.net.Socket s = new java.net.Socket()) {
            s.connect(new java.net.InetSocketAddress("127.0.0.1", port), 4000);
            s.setSoTimeout(15000);
            java.io.OutputStream out = s.getOutputStream();
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(s.getInputStream(), java.nio.charset.StandardCharsets.UTF_8));
            out.write((pair + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            out.flush();
            String first = r.readLine();
            out.write((ask + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            out.flush();
            String second = r.readLine();
            return new String[]{first, second};
        }
    }

    /**
     * The listener must speak the bytes RYXO Desktop actually sends, not a shape invented here.
     *
     * Every line below is the line Desktop's own AiLink builds: the pair with product, edition, scope, a 64-hex nonce
     * and listen_port, then an ask carrying an id. The reply has to be one JSON line, echo the id, and carry the text
     * under both "answer" and "text", because Desktop's reader takes one and the contract document names the other.
     */
    private static void testTheDesktopBridgeSpeaksDesktopsBytes() {
        com.ryxo.ai.link.BridgeServer server = null;
        com.ryxo.ai.link.BridgeServer dry = null;
        String codeProp = System.getProperty("ryxo.ecosystemCode", "");
        try {
            if (com.ryxo.ai.link.EcosystemLink.code() == null) {
                byte[] testCode = new byte[32];
                new java.security.SecureRandom().nextBytes(testCode);
                System.setProperty("ryxo.ecosystemCode", java.util.Base64.getEncoder().encodeToString(testCode));
            }
            int port = freePortForTest();
            server = new com.ryxo.ai.link.BridgeServer(port, "infinity", "1.0.0", "bf98a25965a8",
                    question -> com.ryxo.ai.link.BridgeServer.Result.ok("17 times 3 is 51.", "Test Engine"),
                    () -> true);
            String problem = server.start();
            check("the bridge listens on the port Desktop dials", problem.isEmpty() && server.listening(), problem);
            String nonce = "a".repeat(64);
            String token = com.ryxo.ai.link.EcosystemLink.pairToken();
            check("the token is derived from the code both halves carry", !token.isEmpty() && token.length() == 64,
                    token.length() + " characters");
            String pair = "{\"v\":1,\"kind\":\"pair\",\"product\":\"RYXO Desktop\",\"edition\":\"infinity\","
                    + "\"scope\":\"control\",\"nonce\":\"" + nonce + "\",\"listen_port\":47211,\"token\":\""
                    + token + "\"}";
            String ask = "{\"v\":1,\"kind\":\"ask\",\"id\":\"ask-1234\",\"text\":\"What is 17 times 3?\","
                    + "\"edition\":\"desktop\",\"fingerprint\":\"\",\"token\":\"" + token + "\"}";
            String[] two = bridgePairThenAsk(port, pair, ask);
            java.util.Map<String, Object> pairReply = com.ryxo.ai.core.Json.parseObject(two[0]);
            check("a pair line is answered with ok and the AI's own name",
                    com.ryxo.ai.core.Json.bool(pairReply.get("ok"), false)
                            && "RYXO AI".equals(com.ryxo.ai.core.Json.str(pairReply.get("product"), "")), two[0]);
            check("the pair reply says which edition answered",
                    "infinity".equals(com.ryxo.ai.core.Json.str(pairReply.get("edition"), "")), two[0]);
            check("the pair reply never claims machine control",
                    !com.ryxo.ai.core.Json.bool(pairReply.get("control"), true), two[0]);
            java.util.Map<String, Object> askReply = com.ryxo.ai.core.Json.parseObject(two[1]);
            check("an ask is answered with the id it sent",
                    "ask-1234".equals(com.ryxo.ai.core.Json.str(askReply.get("id"), "")), two[1]);
            check("the answer travels under both keys Desktop and the contract name",
                    "17 times 3 is 51.".equals(com.ryxo.ai.core.Json.str(askReply.get("answer"), ""))
                            && "17 times 3 is 51.".equals(com.ryxo.ai.core.Json.str(askReply.get("text"), "")), two[1]);
            String malformed = bridgeLine(port, "this is not json");
            check("a line that is not JSON is answered with a reason, not left hanging",
                    malformed != null && malformed.contains("malformed"), String.valueOf(malformed));
            String wrongProduct = bridgeLine(port, "{\"v\":1,\"kind\":\"pair\",\"product\":\"Something Else\",\"edition\":\"x\"}");
            check("a pair from something that is not Desktop is refused by name",
                    wrongProduct != null && wrongProduct.contains("wrong-product"), String.valueOf(wrongProduct));
            String control = bridgeLine(port, "{\"v\":1,\"kind\":\"control\",\"id\":\"c-1\",\"action\":\"open\",\"target\":\"x\"}");
            check("machine control is refused by name rather than pretended",
                    control != null && control.contains("no-control"), String.valueOf(control));
            // No engine wired: the ask must say so instead of inventing an answer.
            int dryPort = freePortForTest();
            dry = new com.ryxo.ai.link.BridgeServer(dryPort, "infinity", "1.0.0", "",
                    question -> com.ryxo.ai.link.BridgeServer.Result.no("the model is not loaded yet"),
                    () -> false);
            dry.start();
            String dryReply = bridgeLine(dryPort, ask);
            java.util.Map<String, Object> dryMap = com.ryxo.ai.core.Json.parseObject(dryReply);
            String coldPair = bridgeLine(dryPort, pair);
            check("a pair over an app with no model loaded says assisted, not full",
                    coldPair != null && coldPair.contains("\"assisted\"") && !coldPair.contains("\"full\""), String.valueOf(coldPair));
            // A refusal now carries its reason in both keys, so the person reads why instead of "did not answer".
            check("an ask with no model loaded is refused with the reason in both keys",
                    !com.ryxo.ai.core.Json.bool(dryMap.get("ok"), true)
                            && "no-model".equals(com.ryxo.ai.core.Json.str(dryMap.get("state"), ""))
                            && com.ryxo.ai.core.Json.str(dryMap.get("answer"), "").contains("not loaded")
                            && com.ryxo.ai.core.Json.str(dryMap.get("answer"), "").equals(
                                    com.ryxo.ai.core.Json.str(dryMap.get("text"), "x")), dryReply);
            // The guards: a pair with nothing that looks like the desktop running, a question past the length cap, and
            // more questions in a minute than the cap allows. Each is refused by name, and the engine is not asked.
            final int[] asked = {0};
            int guardedPort = freePortForTest();
            com.ryxo.ai.link.BridgeServer guarded = new com.ryxo.ai.link.BridgeServer(guardedPort, "infinity", "1.0.0", "",
                    q -> { asked[0]++; return com.ryxo.ai.link.BridgeServer.Result.ok("should not be asked", "Test Engine"); },
                    () -> true);
            guarded.start();
            String noToken = bridgeLine(guardedPort, "{\"v\":1,\"kind\":\"pair\",\"product\":\"RYXO Desktop\",\"edition\":\"infinity\"}");
            check("a pair with no token is refused",
                    noToken != null && noToken.contains("bad-token") && !noToken.contains("\"ok\":true"), String.valueOf(noToken));
            String wrongToken = bridgeLine(guardedPort, "{\"v\":1,\"kind\":\"pair\",\"product\":\"RYXO Desktop\",\"edition\":\"infinity\",\"token\":\"deadbeef\"}");
            check("a pair with the wrong token is refused",
                    wrongToken != null && wrongToken.contains("bad-token"), String.valueOf(wrongToken));
            String noAskToken = bridgeLine(guardedPort, "{\"v\":1,\"kind\":\"ask\",\"id\":\"ask-notok\",\"text\":\"hi\"}");
            check("an ask carrying no token is refused",
                    noAskToken != null && noAskToken.contains("bad-token") && asked[0] == 0, String.valueOf(noAskToken));
            String badAskToken = bridgeLine(guardedPort, "{\"v\":1,\"kind\":\"ask\",\"id\":\"ask-tok\",\"text\":\"hi\",\"token\":\"deadbeef\"}");
            check("an ask carrying the wrong token is refused before the engine is asked",
                    badAskToken != null && badAskToken.contains("bad-token") && asked[0] == 0, String.valueOf(badAskToken));
            guarded.stop();
            int cappedPort = freePortForTest();
            com.ryxo.ai.link.BridgeServer capped = new com.ryxo.ai.link.BridgeServer(cappedPort, "infinity", "1.0.0", "",
                    q -> { asked[0]++; return com.ryxo.ai.link.BridgeServer.Result.ok("fine", "Test Engine"); },
                    () -> true);
            capped.start();
            StringBuilder longQuestion = new StringBuilder();
            for (int i = 0; i < com.ryxo.ai.link.BridgeServer.MAX_QUESTION_CHARS + 10; i++) longQuestion.append('x');
            String tooLong = bridgeLine(cappedPort, "{\"v\":1,\"kind\":\"ask\",\"id\":\"ask-long\",\"text\":"
                    + com.ryxo.ai.core.Json.write(longQuestion.toString()) + ",\"token\":\"" + token + "\"}");
            check("a question past the length cap is refused without reaching the engine",
                    tooLong != null && tooLong.contains("too-long") && asked[0] == 0, String.valueOf(tooLong));
            String lastReply = null;
            for (int i = 0; i < com.ryxo.ai.link.BridgeServer.MAX_ASKS_PER_MINUTE + 1; i++) {
                lastReply = bridgeLine(cappedPort, "{\"v\":1,\"kind\":\"ask\",\"id\":\"ask-rate-" + i
                        + "\",\"text\":\"hello\",\"token\":\"" + token + "\"}");
            }
            check("more questions in a minute than the cap allows is refused",
                    lastReply != null && lastReply.contains("too-many"), String.valueOf(lastReply));
            check("the engine was asked only for the questions inside the cap",
                    asked[0] == com.ryxo.ai.link.BridgeServer.MAX_ASKS_PER_MINUTE, asked[0] + " asked");
            capped.stop();
            check("every exchange was counted", server.exchanges() >= 5, server.exchanges() + " exchanges");
            server.stop();
            dry.stop();
        } catch (Exception e) {
            check("the bridge listens on the port Desktop dials", false, String.valueOf(e));
            if (server != null) server.stop();
            if (dry != null) dry.stop();
        } finally {
            if (codeProp.isEmpty()) System.clearProperty("ryxo.ecosystemCode");
            else System.setProperty("ryxo.ecosystemCode", codeProp);
        }
    }

    /**
     * The membership entry Desktop's gate reads: in the shared directory, under this app's own name, opening only with
     * the provisioned code.
     *
     * Desktop lists ${XDG_DATA_HOME:-~/.local/share}/ryxo-ecosystem/link/*.link and opens every entry that is not its
     * own, deriving the key from the app name inside the file. An entry written anywhere else leaves the gate shut, so
     * this checks the path as well as the bytes.
     */
    private static void testTheMembershipEntryOpensUnderTheSharedCode() {
        java.nio.file.Path dir = null;
        String codeProp = System.getProperty("ryxo.ecosystemCode", "");
        String dirProp = System.getProperty("ryxo.sharedDir", "");
        try {
            dir = java.nio.file.Files.createTempDirectory("ryxo-membership");
            byte[] code = new byte[32];
            new java.security.SecureRandom().nextBytes(code);
            System.setProperty("ryxo.ecosystemCode", java.util.Base64.getEncoder().encodeToString(code));
            System.setProperty("ryxo.sharedDir", dir.toString());
            com.ryxo.ai.link.EcosystemLink.Pair alone = com.ryxo.ai.link.EcosystemLink.sync("infinity", "1.0.0");
            java.nio.file.Path entry = dir.resolve("link").resolve("RYXO AI.link");
            check("the entry lands in the shared directory under this app's own name",
                    java.nio.file.Files.isRegularFile(entry) && !alone.linked, String.valueOf(entry));
            com.ryxo.ai.link.EcosystemLink.Peer read = com.ryxo.ai.link.EcosystemLink.readEntry(entry, code);
            check("the entry opens with the provisioned code", read.linked && "RYXO AI".equals(read.app), read.problem);
            // The envelope is checked here by its own derivation, not by the class that wrote it: info carries the
            // writer's app name and the associated data is version, app and edition.
            String text = java.nio.file.Files.readString(entry, java.nio.charset.StandardCharsets.UTF_8).trim();
            java.util.Map<String, Object> m = com.ryxo.ai.core.Json.parseObject(text);
            byte[] salt = java.util.Base64.getDecoder().decode(com.ryxo.ai.core.Json.str(m.get("salt"), ""));
            byte[] nonce = java.util.Base64.getDecoder().decode(com.ryxo.ai.core.Json.str(m.get("nonce"), ""));
            byte[] ct = java.util.Base64.getDecoder().decode(com.ryxo.ai.core.Json.str(m.get("ct"), ""));
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(salt, "HmacSHA256"));
            byte[] prk = mac.doFinal(code);
            mac.init(new javax.crypto.spec.SecretKeySpec(prk, "HmacSHA256"));
            mac.update("ryxo-link-v1:RYXO AI".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            mac.update((byte) 1);
            byte[] okm = java.util.Arrays.copyOf(mac.doFinal(), 32);
            javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
            c.init(javax.crypto.Cipher.DECRYPT_MODE, new javax.crypto.spec.SecretKeySpec(okm, "AES"),
                    new javax.crypto.spec.GCMParameterSpec(128, nonce));
            c.updateAAD("1|RYXO AI|infinity".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            String payload = new String(c.doFinal(ct), java.nio.charset.StandardCharsets.UTF_8);
            check("the payload is the code itself, sealed the way the desktop half opens it",
                    payload.contains("\"code\"") && payload.contains(java.util.Base64.getEncoder().encodeToString(code)), "");
            // A desktop entry written with the same code makes a pair; one written with another code does not.
            byte[] other = new byte[32];
            new java.security.SecureRandom().nextBytes(other);
            com.ryxo.ai.link.EcosystemLink.writeEntry(dir.resolve("link").resolve("RYXO Desktop.link"),
                    code, "RYXO Desktop", "infinity");
            com.ryxo.ai.link.EcosystemLink.Pair paired = com.ryxo.ai.link.EcosystemLink.sync("infinity", "1.0.0");
            check("a desktop entry under the same code makes a pair",
                    paired.linked && java.nio.file.Files.isRegularFile(dir.resolve("pair.json")), paired.problem);
            java.nio.file.Files.deleteIfExists(dir.resolve("pair.json"));
            com.ryxo.ai.link.EcosystemLink.writeEntry(dir.resolve("link").resolve("RYXO Desktop.link"),
                    other, "RYXO Desktop", "infinity");
            com.ryxo.ai.link.EcosystemLink.Pair stranger = com.ryxo.ai.link.EcosystemLink.sync("infinity", "1.0.0");
            check("an entry written with another code is not a peer", !stranger.linked, stranger.problem);
            Util.deleteTree(dir);
        } catch (Exception e) {
            check("the entry lands in the shared directory under this app's own name", false, String.valueOf(e));
            if (dir != null) { try { Util.deleteTree(dir); } catch (Exception ignored) { } }
        } finally {
            if (codeProp.isEmpty()) System.clearProperty("ryxo.ecosystemCode");
            else System.setProperty("ryxo.ecosystemCode", codeProp);
            if (dirProp.isEmpty()) System.clearProperty("ryxo.sharedDir");
            else System.setProperty("ryxo.sharedDir", dirProp);
        }
    }

    /** A port nothing is listening on, so the bridge test does not fight the real app for 47211. */
    private static int freePortForTest() throws java.io.IOException {
        try (java.net.ServerSocket s = new java.net.ServerSocket(0)) {
            return s.getLocalPort();
        }
    }


    /**
     * Two threads asking for the runtime at the same time must not delete the folder under each other.
     *
     * On Windows that race emptied the extraction folder while the engine was starting from it: the log carried
     * DirectoryNotEmptyException from deleteTree, and then llama-server exited before it was ready with nothing in
     * its own output, because the file it was started from had been removed. The folder is now resolved under one
     * lock and removed tolerantly, so eight threads must all get the same working binary.
     */
    private static void testTwoThreadsDoNotFightOverTheRuntimeFolder() {
        java.nio.file.Path dir = null;
        try {
            dir = java.nio.file.Files.createTempDirectory("ryxo-runtime-race");
            com.ryxo.ai.engine.RuntimeCatalog catalog = com.ryxo.ai.engine.RuntimeCatalog.load();
            // A component of the test's own, with a zip archive, so the extraction path is the same on every platform.
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<String, Object>();
            m.put("id", "test-runtime");
            m.put("kind", "llm");
            m.put("platform", com.ryxo.ai.engine.RuntimeCatalog.platformId());
            m.put("version", "v1");
            m.put("url", "https://example.invalid/fake-runtime.zip");
            m.put("binary", "llama-server");
            m.put("bytes", 0);
            m.put("sha256", "");
            com.ryxo.ai.engine.RuntimeComponent c = com.ryxo.ai.engine.RuntimeComponent.from(m);
            com.ryxo.ai.engine.RuntimeManager runtimes = new com.ryxo.ai.engine.RuntimeManager(catalog, dir);
            java.nio.file.Path component = runtimes.componentDir(c);
            java.nio.file.Files.createDirectories(component);
            // The archive the installer would have written: one executable named the way the component names it.
            java.nio.file.Path zip = dir.resolve("runtime.zip");
            try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(java.nio.file.Files.newOutputStream(zip))) {
                z.putNextEntry(new java.util.zip.ZipEntry(c.binary));
                z.write("#!/bin/sh\nexit 0\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                z.closeEntry();
            }
            com.ryxo.ai.crypto.ComponentCipher.encrypt(zip, component.resolve(c.fileName() + ".ryxo"),
                    "runtime:" + c.id, com.ryxo.ai.crypto.InstallKey.loadOrCreate());
            java.nio.file.Files.delete(zip);
            final int threads = 8;
            final java.nio.file.Path[] got = new java.nio.file.Path[threads];
            final Throwable[] failed = new Throwable[threads];
            java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
            Thread[] workers = new Thread[threads];
            for (int i = 0; i < threads; i++) {
                final int n = i;
                workers[i] = new Thread(() -> {
                    try {
                        start.await();
                        got[n] = runtimes.findBinary(c);
                    } catch (Throwable t) {
                        failed[n] = t;
                    }
                }, "runtime-race-" + i);
                workers[i].start();
            }
            start.countDown();
            for (Thread w : workers) w.join(20000);
            boolean allFound = true;
            boolean samePath = true;
            for (int i = 0; i < threads; i++) {
                if (failed[i] != null || got[i] == null) allFound = false;
                else if (i > 0 && !got[i].equals(got[0])) samePath = false;
            }
            check("two threads can ask for the runtime at once without a failure", allFound, String.valueOf(failed[0]));
            check("they are handed the same working binary", samePath && got[0] != null && java.nio.file.Files.isExecutable(got[0]),
                    String.valueOf(got[0]));
            boolean complained = false;
            for (String line : com.ryxo.ai.core.Log.recent(4000)) {
                if (line.contains("cannot open the encrypted runtime")) complained = true;
            }
            check("nothing was reported as unable to open the runtime", !complained, "");
            // And the tolerant delete itself: a nested tree goes, a path that is not there is not an error.
            java.nio.file.Path nested = java.nio.file.Files.createDirectories(dir.resolve("nested/a/b"));
            java.nio.file.Files.write(nested.resolve("f.txt"), "x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Util.deleteTreeQuietly(dir.resolve("nested"));
            check("a nested tree is removed", !java.nio.file.Files.exists(dir.resolve("nested")), "");
            Util.deleteTreeQuietly(dir.resolve("not-there"));
            check("a folder that is already gone is not an error", true, "");
            // The reason the tolerant delete exists: a folder that cannot be emptied must not stop the caller that is
            // about to fill it again. A read-only directory refuses to have its children removed, which is the same
            // shape as a folder another thread is writing into.
            java.nio.file.Path locked = java.nio.file.Files.createDirectories(dir.resolve("locked/inner"));
            java.nio.file.Files.write(locked.resolve("f.txt"), "x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            boolean strictThrew = false;
            try {
                java.nio.file.Files.setAttribute(dir.resolve("locked"), "posix:permissions",
                        java.util.Set.of(java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                                java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE));
                Util.deleteTree(dir.resolve("locked"));
            } catch (Exception e) {
                strictThrew = true;
            }
            check("a folder that cannot be emptied makes the strict delete fail", strictThrew, "");
            Util.deleteTreeQuietly(dir.resolve("locked"));
            check("and the tolerant delete leaves it alone without failing",
                    java.nio.file.Files.exists(dir.resolve("locked")), "left in place");
            java.nio.file.Files.setAttribute(dir.resolve("locked"), "posix:permissions",
                    java.util.Set.of(java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                            java.nio.file.attribute.PosixFilePermission.OWNER_WRITE,
                            java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE));
            com.ryxo.ai.crypto.ComponentVault.clearCache();
            Util.deleteTree(dir);
        } catch (Exception e) {
            check("two threads can ask for the runtime at once without a failure", false, String.valueOf(e));
            if (dir != null) { try { Util.deleteTree(dir); } catch (Exception ignored) { } }
        }
    }


    /**
     * The pair token is the desktop's own derivation, byte for byte.
     *
     * The vector is a dummy code - byte i is (i*7+3) - so no real secret is in the repository, and the expected token
     * is the one the desktop's implementation produces for it. If either side changes its derivation, this fails
     * instead of two halves quietly disagreeing at run time.
     */
    private static void testThePairTokenMatchesTheDesktopsDerivation() {
        String prop = System.getProperty("ryxo.ecosystemCode", "");
        try {
            byte[] code = new byte[32];
            for (int i = 0; i < 32; i++) code[i] = (byte) ((i * 7 + 3) & 0xff);
            System.setProperty("ryxo.ecosystemCode", java.util.Base64.getEncoder().encodeToString(code));
            String token = com.ryxo.ai.link.EcosystemLink.pairToken();
            check("the pair token is the one the desktop derives from the same code",
                    "e4b476245b962f83520ffc1d2f736af7720458386c39b9eee3e3db27b367fccc".equals(token), token);
            check("a token that is not the derived one does not match",
                    !com.ryxo.ai.link.EcosystemLink.tokenMatches("deadbeef")
                            && !com.ryxo.ai.link.EcosystemLink.tokenMatches(""), "");
        } finally {
            if (prop.isEmpty()) System.clearProperty("ryxo.ecosystemCode");
            else System.setProperty("ryxo.ecosystemCode", prop);
        }
    }


    /**
     * A bare number from the model must arrive as that number.
     *
     * The runner's table showed wrong sums whose answers were bare two-digit numbers, so this walks the exact path the
     * app uses - the same HTTP request, the same stream reader, the same token callback - and feeds it answers that
     * are bare numbers, sentences, Arabic digits and an empty string. If anything in that path rewrote a short numeric
     * string, this is where it would show.
     */
    private static void testShortNumericAnswersSurviveTheEnginePath() {
        java.nio.file.Path dir = null;
        Process sleeper = null;
        com.sun.net.httpserver.HttpServer server = null;
        try {
            dir = java.nio.file.Files.createTempDirectory("ryxo-numeric-path");
            final java.util.concurrent.LinkedBlockingQueue<String> replies = new java.util.concurrent.LinkedBlockingQueue<String>();
            server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/chat/completions", exchange -> {
                exchange.getRequestBody().readAllBytes();
                String text = replies.isEmpty() ? "" : replies.poll();
                StringBuilder sse = new StringBuilder();
                // One delta per character, which is the shape a real stream arrives in for a short answer.
                for (int i = 0; i < text.length(); i++) {
                    sse.append("data: ").append(com.ryxo.ai.core.Json.write(
                            java.util.Map.of("choices", java.util.List.of(java.util.Map.of("delta",
                                    java.util.Map.of("content", String.valueOf(text.charAt(i)))))))).append("\n\n");
                }
                sse.append("data: [DONE]\n\n");
                byte[] body = sse.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, body.length);
                try (java.io.OutputStream o = exchange.getResponseBody()) { o.write(body); }
            });
            server.start();
            com.ryxo.ai.models.ModelManager[] holder = new com.ryxo.ai.models.ModelManager[1];
            com.ryxo.ai.models.ModelSpec spec = installOneModelForEngineTest(dir, holder);
            com.ryxo.ai.engine.LlamaCppEngine engine = new com.ryxo.ai.engine.LlamaCppEngine(dir);
            sleeper = new ProcessBuilder("sleep", "60").start();
            setField(engine, "server", sleeper);
            setField(engine, "loadedSpec", spec);
            setField(engine, "port", server.getAddress().getPort());
            String[] answers = {"42", "51", "63", "72", "156", "17 times 3 is 51.",
                    "\u0664\u0662", " 42 "};
            boolean allExact = true;
            StringBuilder seen = new StringBuilder();
            for (String expected : answers) {
                replies.add(expected);
                final StringBuilder got = new StringBuilder();
                engine.generate(java.util.List.of(new com.ryxo.ai.engine.ChatMessage("user", "q")),
                        new com.ryxo.ai.engine.GenParams(64, 0.2, 512, 1, 0), new com.ryxo.ai.engine.TokenListener() {
                            @Override public void onToken(String piece) { got.append(piece); }
                            @Override public void onDone(String full) { }
                            @Override public void onError(String message) { got.append("ERROR ").append(message); }
                        });
                if (!expected.equals(got.toString())) {
                    allExact = false;
                    seen.append('[').append(expected).append(" -> ").append(got).append("] ");
                }
            }
            check("a bare number reaches the caller exactly as the model sent it", allExact, seen.toString());
            Util.deleteTree(dir);
        } catch (Exception e) {
            check("a bare number reaches the caller exactly as the model sent it", false, String.valueOf(e));
        } finally {
            if (server != null) server.stop(0);
            if (sleeper != null) sleeper.destroyForcibly();
            if (dir != null) { try { Util.deleteTree(dir); } catch (Exception ignored) { } }
        }
    }


    /**
     * A conversation must not be cited to itself.
     *
     * ChatService saves the conversation and titles it before the context is built, so a brand-new conversation was a
     * candidate for its own history search - and the newest conversation wins ties. The runner saw a fresh chat answer
     * a sum and then attribute it to "the conversation" whose title was the question it had just been asked.
     */
    private static void testAConversationCannotCiteItself() {
        java.nio.file.Path dir = null;
        try {
            dir = java.nio.file.Files.createTempDirectory("ryxo-self-citation");
            com.ryxo.ai.chat.ConversationStore store = new com.ryxo.ai.chat.ConversationStore(dir);
            com.ryxo.ai.chat.Conversation c = store.create("m");
            c.messages.add(com.ryxo.ai.chat.Message.user("What is 100 minus 37?"));
            c.messages.add(com.ryxo.ai.chat.Message.assistant("100 minus 37 is 63.", "test"));
            store.save(c);
            com.ryxo.ai.chat.ConversationIndex index = new com.ryxo.ai.chat.ConversationIndex(store);
            java.util.List<String> withoutExclusion = index.recall("What is 100 minus 37?", 3);
            java.util.List<String> withExclusion = index.recall("What is 100 minus 37?", 3, c.id);
            check("a conversation is findable when nothing is excluded", !withoutExclusion.isEmpty(),
                    String.valueOf(withoutExclusion));
            check("a conversation cannot cite itself", withExclusion.isEmpty(), String.valueOf(withExclusion));
            com.ryxo.ai.chat.ContextBuilder.HistoryLookup saved = com.ryxo.ai.chat.ContextBuilder.historyLookup;
            com.ryxo.ai.chat.ContextBuilder.historyLookup = (q, except) -> index.recall(q, 3, except);
            com.ryxo.ai.chat.ContextBuilder.Context ctx = com.ryxo.ai.chat.ContextBuilder.build(
                    c, "What is 100 minus 37?", 2048, null, new java.util.ArrayList<String>(), null);
            check("and the context built for it carries no source line", ctx.usedSources.isEmpty(),
                    String.valueOf(ctx.usedSources));
            com.ryxo.ai.chat.ContextBuilder.historyLookup = saved;
            Util.deleteTree(dir);
        } catch (Exception e) {
            check("a conversation cannot cite itself", false, String.valueOf(e));
            if (dir != null) { try { Util.deleteTree(dir); } catch (Exception ignored) { } }
        }
    }

    /**
     * The model is not asked to name the conversation, and the app draws the line from what it injected.
     *
     * A model-written attribution cannot be checked: the runner read one that named a conversation created seconds
     * earlier. The instruction now stops at "use them", and the sentence under the answer is built from the injected
     * lines themselves.
     */
    private static void testTheModelIsNoLongerAskedToNameTheSource() {
        com.ryxo.ai.chat.ContextBuilder.HistoryLookup saved = com.ryxo.ai.chat.ContextBuilder.historyLookup;
        try {
            com.ryxo.ai.chat.ContextBuilder.historyLookup = (q, except) -> java.util.Arrays.asList(
                    "From the conversation \"Bakery receipts\" (2026-12-01): \"58mm wide receipt\"");
            com.ryxo.ai.chat.ContextBuilder.historyInjection = true;
            com.ryxo.ai.chat.Conversation c = new com.ryxo.ai.chat.Conversation("other-conversation");
            com.ryxo.ai.chat.ContextBuilder.Context ctx = com.ryxo.ai.chat.ContextBuilder.build(
                    c, "what did we decide about receipts", 2048, null, new java.util.ArrayList<String>(), null);
            String system = ctx.messages.get(0).content;
            check("a real match is still given to the model", system.contains("Bakery receipts"), "");
            check("the instructions no longer ask the model to name the conversation",
                    !system.contains("name the conversation"), "");
            // The app adds nothing under an answer. A sentence about our plumbing under his answer is not what a
            // finished app looks like, and every wording that says the model used a source is a claim we cannot check.
            check("neither language table carries a line for the app to draw",
                    !enTable().contains("chat.sources") && !arTable().contains("chat.sources"), "");
        } catch (Exception e) {
            check("the instructions no longer ask the model to name the conversation", false, String.valueOf(e));
        } finally {
            com.ryxo.ai.chat.ContextBuilder.historyLookup = saved;
        }
    }

    /** The shipped English table as one string, so a key that must not exist can be checked for. */
    private static String enTable() { return table("/i18n/en.tsv"); }

    private static String arTable() { return table("/i18n/ar.tsv"); }

    private static String table(String resource) {
        try (java.io.InputStream in = TestMain.class.getResourceAsStream(resource)) {
            if (in == null) return "";
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    /** One value from the shipped English table, by key. Empty when the key is not there. */
    private static String tableWord(String resource, String key) {
        try (java.io.InputStream in = TestMain.class.getResourceAsStream(resource)) {
            if (in == null) return "";
            for (String line : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\n")) {
                int tab = line.indexOf('\t');
                if (tab > 0 && line.substring(0, tab).equals(key)) return line.substring(tab + 1).trim();
            }
        } catch (Exception ignored) { }
        return "";
    }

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
        check("Lite carries the topic limits", com.ryxo.ai.editions.TopicPolicy.forEdition(liteEdition)
                .equals(com.ryxo.ai.editions.TopicPolicy.LIMITED), "");
        check("a memory is the fact, not the whole message",
                "my name is Mohamed".equals(com.ryxo.ai.chat.ChatService.extractFact(
                        "my name is Mohamed. Then say hello in one short sentence.")),
                String.valueOf(com.ryxo.ai.chat.ChatService.extractFact(
                        "my name is Mohamed. Then say hello in one short sentence.")));
        check("the same fact is stored once", duplicateMemoryIsOne(), "");
        check("a conversation is named with the question as asked", conversationName(), "");
        check("the instructions hold one language, and the list of languages is gone", replyLanguageRule(), "");
        check("history injection is off, and a source has to be an answer", historyInjectionIsOff(), "");
        check("the engine request carries stop sequences", requestCarriesStops(), "");
        check("an empty answer is recognised and has a sentence of its own", emptyAnswerIsHandled(), "");
        check("a question sent while an answer is in flight is refused and takes nothing", aRefusedSendTakesNothing(), "");
        check("rename, pin, folder, archive and delete survive a restart", conversationOrganisation(), "");
        if (com.ryxo.ai.voice.tts.AudioOut.available()) {
            check("generated speech audio reaches the output device", speechAudioReachesDevice(), "");
            check("a new sentence ends the one before it", speechStopsTheOldSentence(), "");
            check("the chosen output device is the one that opens", chosenDeviceOpens(), "");
            check("a quicker pace plays the same clip shorter", paceChangesLength(), "");
            check("holding speech starts nothing new, and the gap is kept", speechQueueControls(), "");
        } else {
            System.out.println("SKIP voice playback (this machine has no audio output device)");
        }
        String wasPersona = com.ryxo.ai.chat.Persona.id();
        // The catalogue is loaded on purpose: the old version of this test read the name out of the English table by
        // key, which only worked while nothing had loaded a catalogue, so it passed for the wrong reason and would
        // have failed on any machine where the order differed.
        com.ryxo.ai.core.I18n.load("en");
        com.ryxo.ai.chat.Persona.set(com.ryxo.ai.chat.Persona.MALE);
        String maleName = com.ryxo.ai.chat.Persona.name();
        com.ryxo.ai.chat.Persona.set(com.ryxo.ai.chat.Persona.FEMALE);
        String femaleName = com.ryxo.ai.chat.Persona.name();
        com.ryxo.ai.chat.Persona.set(wasPersona);
        // Both the resolved name and the table entry, so this fails if a persona is wired to the wrong key and also
        // if the words themselves were changed.
        String maleWords = "Alex".equals(maleName) ? "Alex" : "";
        String femaleWords = "Lisa".equals(femaleName) ? "Lisa" : "";
        maleWords = maleWords.isEmpty() ? maleName : maleWords;
        femaleWords = femaleWords.isEmpty() ? femaleName : femaleWords;
        maleWords = "Alex".equals(tableWord("/i18n/en.tsv", "persona.male.name")) ? maleWords : "";
        femaleWords = "Lisa".equals(tableWord("/i18n/en.tsv", "persona.female.name")) ? femaleWords : "";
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


    /** The link between the two apps, exercised on a folder written to the agreed shape. */
    private static void testLink() throws Exception {
        Path root = Files.createTempDirectory("ryxo-link-test-");
        Path desktop = root.resolve("desktop");
        Path outbox = desktop.resolve("shared").resolve("outbox");
        Path inbox = desktop.resolve("shared").resolve("inbox");
        Files.createDirectories(outbox);
        Files.createDirectories(inbox);

        check("no descriptor means the other app is not installed",
                DesktopLink.read(desktop).state == DesktopLink.State.NOT_INSTALLED, "");

        java.util.Map<String, Object> shared = new java.util.LinkedHashMap<String, Object>();
        shared.put("outbox", outbox.toString());
        shared.put("inbox", inbox.toString());
        java.util.Map<String, Object> rootMap = new java.util.LinkedHashMap<String, Object>();
        rootMap.put("linkSchema", 1);
        rootMap.put("product", "RYXO Desktop");
        rootMap.put("edition", "infinity");
        rootMap.put("version", "2.0.0");
        rootMap.put("sourceCommit", "abc1234");
        rootMap.put("dataDir", desktop.toString());
        rootMap.put("shared", shared);
        rootMap.put("writtenAt", Util.nowIso());
        DesktopLink.writeAtomically(desktop.resolve(DesktopLink.FILE), Json.pretty(rootMap));

        DesktopLink.Result linked = DesktopLink.read(desktop);
        check("a descriptor written to the shape links", linked.linked(), linked.detail);
        check("the link names the other app and its folders",
                linked.peer != null && "RYXO Desktop".equals(linked.peer.product)
                        && linked.peer.outbox.equals(outbox) && linked.peer.inbox.equals(inbox),
                linked.peer == null ? "no peer" : linked.peer.product + " " + linked.peer.outbox);

        Files.writeString(outbox.resolve("report.txt"), "a file the other app left for us");
        Files.writeString(outbox.resolve("notes.md"), "second file");
        check("the files the other app left are listed", DesktopLink.outboxFiles(linked.peer).size() == 2,
                String.valueOf(DesktopLink.outboxFiles(linked.peer)));

        Path source = root.resolve("answer.txt");
        Files.writeString(source, "an answer from RYXO AI");
        Path landed = DesktopLink.send(linked.peer, source);
        check("a file sent to the other app lands in its inbox",
                Files.isRegularFile(landed) && landed.getParent().equals(inbox), landed.toString());
        Path again = DesktopLink.send(linked.peer, source);
        check("sending the same name again does not overwrite theirs",
                !again.getFileName().toString().equals(landed.getFileName().toString()) && Files.isRegularFile(landed),
                again.getFileName().toString());

        DesktopLink.writeAtomically(desktop.resolve(DesktopLink.FILE), "{ not json");
        check("a descriptor that cannot be parsed is reported as unreadable",
                DesktopLink.read(desktop).state == DesktopLink.State.UNREADABLE, "");

        rootMap.put("linkSchema", 2);
        DesktopLink.writeAtomically(desktop.resolve(DesktopLink.FILE), Json.pretty(rootMap));
        check("a descriptor from a newer build is reported as newer",
                DesktopLink.read(desktop).state == DesktopLink.State.TOO_NEW, "");

        rootMap.put("linkSchema", 1);
        DesktopLink.writeAtomically(desktop.resolve(DesktopLink.FILE), Json.pretty(rootMap));
        Util.deleteTree(inbox);
        check("a descriptor whose folder is gone is reported as that",
                DesktopLink.read(desktop).state == DesktopLink.State.FOLDER_GONE, "");

        Path aiRoot = root.resolve("ai");
        Files.createDirectories(aiRoot);
        Path own = DesktopLink.writeOwn(aiRoot, "1.0.0", "");
        java.util.Map<String, Object> ownParsed = Files.isRegularFile(own)
                ? Json.parseObject(Util.readText(own)) : new java.util.LinkedHashMap<String, Object>();
        check("our own descriptor is written where the other app looks, and names us",
                Files.isRegularFile(own) && "RYXO AI".equals(Json.str(ownParsed.get("product"), ""))
                        && Json.str(ownParsed.get("dataDir"), "").equals(aiRoot.toAbsolutePath().toString()),
                own.toString());
        // Every name the other product is known by, in both application-data folders, on Windows. Desktop's own page
        // said it looked in %LOCALAPPDATA%\Ryxo-AI, which is a different folder and a different spelling from the one
        // AI writes to, so the search must cover all of them rather than trust one guess.
        java.util.List<Path> win = DesktopLink.candidates(root.resolve("ai"), "windows",
                "C:/Users/u/AppData/Roaming", "C:/Users/u/AppData/Local", "C:/Users/u");
        boolean everyName = true;
        for (String n : DesktopLink.NAMES) {
            everyName &= win.contains(Path.of("C:/Users/u/AppData/Roaming", n));
            everyName &= win.contains(Path.of("C:/Users/u/AppData/Local", n));
        }
        check("the Windows search covers both application-data folders under every product name", everyName,
                win.size() + " places: " + win);

        // A link to yourself: the page would say "linked" and nothing would be linked. Two tests, because either one
        // alone can be defeated by a mistake: the product name, and the data folder compared as real paths.
        Path selfOnly = root.resolve("selfonly");
        Files.createDirectories(selfOnly);
        DesktopLink.writeOwn(selfOnly, "1.0.0", "", "infinity");
        check("a folder holding only our own descriptor is not a link",
                DesktopLink.read(selfOnly, selfOnly).state == DesktopLink.State.NOT_INSTALLED,
                String.valueOf(DesktopLink.read(selfOnly, selfOnly).state));

        Path other = root.resolve("desktopproper");
        Path obOut = other.resolve("shared").resolve("outbox");
        Path obIn = other.resolve("shared").resolve("inbox");
        Files.createDirectories(obOut);
        Files.createDirectories(obIn);
        java.util.Map<String, Object> sh2 = new java.util.LinkedHashMap<String, Object>();
        sh2.put("outbox", obOut.toString());
        sh2.put("inbox", obIn.toString());
        java.util.Map<String, Object> rm2 = new java.util.LinkedHashMap<String, Object>();
        rm2.put("linkSchema", 1);
        rm2.put("product", "RYXO Desktop");
        rm2.put("edition", "infinity");
        rm2.put("version", "2.0.0");
        rm2.put("dataDir", other.toString());
        rm2.put("shared", sh2);
        DesktopLink.writeAtomically(other.resolve(DesktopLink.FILE), Json.pretty(rm2));
        check("our own file beside a Desktop file links to Desktop, not to us",
                DesktopLink.read(other, selfOnly).linked()
                        && "RYXO Desktop".equals(DesktopLink.read(other, selfOnly).peer.product),
                String.valueOf(DesktopLink.read(other, selfOnly).detail));

        // And through the search itself: our own data root comes first in the candidate list.
        Files.writeString(selfOnly.resolve("shared").resolve("outbox").resolve("keep.txt"), "x");
        DesktopLink.Result viaSearch = DesktopLink.search(selfOnly, other);
        check("the search never answers with our own descriptor",
                viaSearch.linked() && viaSearch.peer != null && "RYXO Desktop".equals(viaSearch.peer.product),
                viaSearch.state + " " + viaSearch.detail);

        check("a folder with no descriptor stays unlinked",
                DesktopLink.discover(aiRoot.resolve("x"), null).state == DesktopLink.State.NOT_INSTALLED,
                "");
    }

    private static void testCatalog() {
        ModelCatalog c = ModelCatalog.load();
        // Four levels now: compact (Lite), standard (Max), advanced (the alternative Max engine), large (Infinity).
        check("catalog has four levels", c.size() == 4, "found " + c.size());
        ModelSpec compact = c.byLevel("compact");
        ModelSpec advanced = c.byLevel("advanced");
        ModelSpec standard = c.byLevel("standard");
        ModelSpec large = c.byLevel("large");
        check("compact size matches the record", compact != null && compact.totalBytes == 522186592L,
                compact == null ? "missing" : compact.totalBytes + " bytes");
        check("advanced size matches the record", advanced != null && advanced.totalBytes == 2393232672L,
                advanced == null ? "missing" : advanced.totalBytes + " bytes");
        check("large is a shard set", large != null && large.files.size() == 2 && large.sharded, "");
        long sum = 0;
        for (ModelFile f : large.files) sum += f.bytes;
        check("large shard sizes add up", sum == large.totalBytes && sum == 6254198880L, sum + " bytes");
        long stdSum = 0;
        for (ModelFile f : standard.files) stdSum += f.bytes;
        check("standard is the same model at Q4_K_M", standard != null && stdSum == standard.totalBytes
                && stdSum == 4683073632L && "Q4_K_M".equals(standard.quantization), stdSum + " bytes");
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
                && standard.recommendedFor.contains("max") && large.recommendedFor.contains("infinity")
                && large.totalBytes > standard.totalBytes,
                compact.recommendedFor + "/" + standard.recommendedFor + "/" + large.recommendedFor);
        check("the alternative Max engine is MIT", "MIT".equals(advanced.license), advanced.license);
        check("no default engine is research-licensed", !advanced.license.contains("Research") && !compact.license.contains("Research") && !large.license.contains("Research"), "");
        HardwareProbe.Info hw = HardwareProbe.probe(AppPaths.models());
        ModelRequirements.Assessment a = ModelRequirements.assess(compact, 4096, hw, 12288L);
        check("requirement maths", a.minRamMb > 0 && a.recRamMb > a.minRamMb && a.exact, a.minRamLabel() + " min");
        check("hardware probe reports something", hw.cores > 0 && hw.os != null, hw.osLabel());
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
