package com.ryxo.ai.tools;

import com.ryxo.ai.core.I18n;
import com.ryxo.ai.core.Settings;
import com.ryxo.ai.editions.EditionRegistry;
import com.ryxo.ai.engine.EngineManager;
import com.ryxo.ai.memory.MemoryStore;
import com.ryxo.ai.models.ModelManager;
import com.ryxo.ai.models.ModelSpec;
import com.ryxo.ai.voice.VoiceService;

import java.util.ArrayList;
import java.util.List;

/**
 * Carries out what {@link Commands} recognised, against the application that is running.
 *
 * <p>It answers with a message key and its values rather than a finished sentence, so the words the owner reads come
 * from the language table in both languages. Nothing here invents state: where something is genuinely missing (no
 * voice model installed, no model loaded) the message says that instead of reporting success.
 */
public final class CommandRunner {

    /** The parts of the window a command can move. The main window implements it. */
    public interface Ui {
        void openPage(String pageId);
        void setLanguage(String language);
        void setTheme(boolean dark);
        void newConversation();
        /** What the navigation calls this page, so the confirmation names it the way the window does. */
        String pageLabel(String pageId);
        /** The page on screen, for the state answer. */
        String currentPage();
    }

    public static final class Outcome {
        public final String key;
        public final Object[] values;

        Outcome(String key, Object... values) {
            this.key = key;
            this.values = values;
        }
    }

    private final Settings settings;
    private final MemoryStore memory;
    private final VoiceService voice;
    private final EditionRegistry editions;
    private final ModelManager models;
    private final EngineManager engines;

    public CommandRunner(Settings settings, MemoryStore memory, VoiceService voice, EditionRegistry editions,
                         ModelManager models, EngineManager engines) {
        this.settings = settings;
        this.memory = memory;
        this.voice = voice;
        this.editions = editions;
        this.models = models;
        this.engines = engines;
    }

    public Outcome run(Commands.Match match, Ui ui) {
        if (match == null) return new Outcome("command.nothing");
        if ("open_page".equals(match.tool)) {
            String page = match.arg("page");
            ui.openPage(page);
            return new Outcome("command.opened", "page", ui.pageLabel(page));
        }
        if ("set_language".equals(match.tool)) {
            String lang = match.arg("language");
            settings.set("language.ui", lang);
            I18n.load(lang);
            ui.setLanguage(lang);
            return new Outcome("command.language", "language",
                    I18n.t("en".equals(lang) ? "command.langEn" : "command.langAr"));
        }
        if ("set_theme".equals(match.tool)) {
            boolean dark = !"light".equals(match.arg("mode"));
            settings.set("appearance.dark", dark);
            settings.set("appearance.mode", dark ? "dark" : "light");
            ui.setTheme(dark);
            return new Outcome(dark ? "command.themeDark" : "command.themeLight");
        }
        if ("new_chat".equals(match.tool)) {
            ui.newConversation();
            return new Outcome("command.newChat");
        }
        if ("remember".equals(match.tool)) {
            String text = match.arg("text");
            MemoryStore.Item item = memory.add(text, MemoryStore.FACT, "command");
            if (item == null) return new Outcome("command.nothing");
            return new Outcome("command.remembered", "text", item.text);
        }
        if ("forget".equals(match.tool)) return forget(match.arg("text"));
        if ("speak".equals(match.tool)) {
            String text = match.arg("text");
            if (voice == null || !voice.canSpeak()) return new Outcome("command.noVoice");
            voice.speak(text);
            return new Outcome("command.spoken", "text", text);
        }
        if ("stop_speaking".equals(match.tool)) {
            if (voice != null) voice.stopSpeaking();
            return new Outcome("command.speechStopped");
        }
        if ("current_state".equals(match.tool)) return state(ui);
        return new Outcome("command.nothing");
    }

    /**
     * Deletes the one memory entry the sentence names. Two candidates is not a choice to guess at, so nothing is
     * deleted and the answer asks which one was meant.
     */
    private Outcome forget(String query) {
        if (memory == null) return new Outcome("command.nothing");
        List<MemoryStore.Item> hits = new ArrayList<MemoryStore.Item>();
        for (MemoryStore.Item item : memory.all()) {
            if (MemoryStore.sameFact(item.text, query)
                    || MemoryStore.normalize(item.text).contains(MemoryStore.normalize(query))) {
                hits.add(item);
            }
        }
        if (hits.isEmpty()) return new Outcome("command.notInMemory", "text", query);
        if (hits.size() > 1) return new Outcome("command.manyInMemory", "text", query);
        MemoryStore.Item item = hits.get(0);
        memory.delete(item.id);
        return new Outcome("command.forgotten", "text", item.text);
    }

    /** Only what the application can actually report: the edition, the loaded model, the language, the page. */
    private Outcome state(Ui ui) {
        String edition = editions == null ? "" : editions.active().name;
        ModelSpec spec = models == null ? null : models.activeSpec();
        String model = spec == null || spec.name.isEmpty()
                ? I18n.t("command.noModel") : spec.name;
        String language = I18n.t("en".equals(I18n.lang()) ? "command.langEn" : "command.langAr");
        String page = ui == null ? "" : ui.pageLabel(ui.currentPage());
        return new Outcome("command.state", "edition", edition, "model", model,
                "language", language, "page", page);
    }
}
