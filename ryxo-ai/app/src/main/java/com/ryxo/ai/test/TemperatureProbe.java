package com.ryxo.ai.test;

import com.ryxo.ai.core.AppPaths;
import com.ryxo.ai.core.I18n;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Settings;
import com.ryxo.ai.engine.ChatMessage;
import com.ryxo.ai.engine.EngineManager;
import com.ryxo.ai.engine.LlamaCppEngine;
import com.ryxo.ai.engine.RuntimeCatalog;
import com.ryxo.ai.engine.RuntimeManager;
import com.ryxo.ai.engine.TokenListener;
import com.ryxo.ai.models.ModelCatalog;
import com.ryxo.ai.models.ModelManager;
import com.ryxo.ai.models.ModelSpec;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Asks the installed model the same fixed questions at several temperatures and prints what came back.
 *
 * <p>This is a measurement, not a test: it starts the model the way the app does, sends the same request the app sends
 * (top_p 0.9, repeat_penalty 1.1, the same context and token cap) and changes one number. It prints a table on stdout
 * and changes nothing: no settings file is written, no default is touched.
 *
 * <pre>
 *   java -cp "ryxo-probe.jar;ryxo-ai.jar;lib/*" com.ryxo.ai.test.TemperatureProbe &lt;data-folder&gt;
 * </pre>
 *
 * The data folder is the one the app already uses, so the model it finds is the model a person installed.
 */
public final class TemperatureProbe {

    /** Ten short sums with one right answer each, and three facts a small model should know. */
    private static final String[][] QUESTIONS = {
            {"What is 17 times 3?", "51"},
            {"What is 26 plus 16?", "42"},
            {"What is 84 divided by 7?", "12"},
            {"What is 45 minus 19?", "26"},
            {"What is 13 times 12?", "156"},
            {"What is 100 minus 37?", "63"},
            {"What is 9 times 9?", "81"},
            {"What is 144 divided by 12?", "12"},
            {"What is 58 plus 27?", "85"},
            {"What is 7 times 8?", "56"},
            {"What is the capital of Egypt?", "Cairo"},
            {"How many days are in a week?", "7"},
            {"What is the largest planet in the solar system?", "Jupiter"},
    };

    private static final double[] TEMPERATURES = {0.7, 0.2, 0.0};

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("usage: TemperatureProbe <data-folder>");
            System.exit(2);
        }
        AppPaths.init(Path.of(args[0]));
        Log.init(AppPaths.logs());
        I18n.load("en");
        Settings settings = Settings.load(AppPaths.settingsFile());
        ModelManager models = new ModelManager(ModelCatalog.load(), AppPaths.models());
        RuntimeManager runtimes = new RuntimeManager(RuntimeCatalog.load(), AppPaths.runtimes());
        LlamaCppEngine.resolver = runtimes;
        LlamaCppEngine.models = models;
        EngineManager engines = new EngineManager(models, runtimes, settings);
        ModelSpec active = models.activeSpec();
        if (active == null) {
            for (ModelSpec s : models.catalog().all()) {
                if (models.allFilesPresent(s)) { models.activate(s); active = s; break; }
            }
        }
        if (active == null) {
            System.err.println("no installed model in " + AppPaths.models());
            System.exit(1);
        }
        System.out.println("model: " + active.name + " " + active.quantization + " (" + active.id + ")");
        System.out.println("context " + settings.getInt("models.contextTokens", 4096) + ", max tokens 512, top_p 0.9,"
                + " repeat_penalty 1.1, threads " + Math.max(1, Math.min(8, Runtime.getRuntime().availableProcessors()))
                + " - the app's own request, with only the temperature changed");
        engines.prepare();
        System.out.println("engine: " + engines.state() + " " + engines.message());
        if (engines.state() != EngineManager.State.READY) {
            System.err.println("the engine is not ready, so there is nothing to measure");
            System.exit(1);
        }
        // The table goes to a file in UTF-8 as well as to the console: a Windows console writes in its own codepage
        // and turned every Arabic answer into question marks, which made nine rows unreadable.
        java.io.PrintStream table;
        try {
            table = new java.io.PrintStream(java.nio.file.Files.newOutputStream(
                    Path.of("temperature-table.md")), true, java.nio.charset.StandardCharsets.UTF_8);
            System.out.println("writing temperature-table.md in UTF-8");
        } catch (Exception e) {
            table = System.out;
            System.out.println("cannot write temperature-table.md, printing only: " + e.getMessage());
        }
        System.out.println();
        table.println("| temperature | question | expected | answer | ms | right |");
        table.println("| --- | --- | --- | --- | --- | --- |");
        List<String[]> rows = new ArrayList<String[]>();
        for (double t : TEMPERATURES) {
            for (String[] q : QUESTIONS) {
                List<ChatMessage> messages = new ArrayList<ChatMessage>();
                messages.add(new ChatMessage("system", com.ryxo.ai.chat.ContextBuilder.PERSONA));
                messages.add(new ChatMessage("user", q[0]));
                final StringBuilder answer = new StringBuilder();
                long t0 = System.currentTimeMillis();
                engines.generate(messages, t, 512, new TokenListener() {
                    @Override public void onToken(String piece) { answer.append(piece); }
                    @Override public void onDone(String full) { }
                    @Override public void onError(String message) { answer.append("ERROR: ").append(message); }
                });
                long ms = System.currentTimeMillis() - t0;
                String text = answer.toString().trim().replace("\n", " ").replace("|", "/");
                boolean right = containsNumberOrWord(text, q[1]);
                String row = "| " + t + " | " + q[0] + " | " + q[1] + " | " + text + " | " + ms + " | "
                        + (right ? "yes" : "no") + " |";
                rows.add(new String[]{String.valueOf(t), q[0], q[1], text, String.valueOf(ms), right ? "yes" : "no"});
                table.println(row);
                table.flush();
                System.out.println(row);
                System.out.flush();
            }
        }
        System.out.println();
        for (double t : TEMPERATURES) {
            int right = 0;
            long totalMs = 0;
            int n = 0;
            for (String[] r : rows) {
                if (!r[0].equals(String.valueOf(t))) continue;
                n++;
                totalMs += Long.parseLong(r[4]);
                if ("yes".equals(r[5])) right++;
            }
            table.println();
            table.println("temperature " + t + ": " + right + " of " + n + " right, average " + (totalMs / Math.max(1, n)) + " ms");
            System.out.println("temperature " + t + ": " + right + " of " + n + " right, average " + (totalMs / Math.max(1, n)) + " ms");
        }
    }

    /** The English word for a number this probe asks about, so "seven" counts as 7. */
    private static final String[][] WORDS = {
            {"0", "zero"}, {"1", "one"}, {"2", "two"}, {"3", "three"}, {"4", "four"}, {"5", "five"},
            {"6", "six"}, {"7", "seven"}, {"8", "eight"}, {"9", "nine"}, {"10", "ten"}, {"11", "eleven"},
            {"12", "twelve"}, {"13", "thirteen"}, {"14", "fourteen"}, {"15", "fifteen"}, {"16", "sixteen"},
            {"17", "seventeen"}, {"18", "eighteen"}, {"19", "nineteen"}, {"20", "twenty"}, {"26", "twenty-six"},
            {"42", "forty-two"}, {"51", "fifty-one"}, {"56", "fifty-six"}, {"63", "sixty-three"},
            {"81", "eighty-one"}, {"85", "eighty-five"}, {"100", "one hundred"}, {"156", "one hundred fifty-six"},
    };

    /**
     * Whether the answer carries the expected value.
     *
     * Arabic-Indic and Persian digits are read as the same numbers, and a number written as an English word counts,
     * because "Seven days are in a week." is a right answer and was being marked wrong.
     */
    private static boolean containsNumberOrWord(String text, String expected) {
        String answer = text.toLowerCase(java.util.Locale.ROOT);
        StringBuilder ascii = new StringBuilder(answer.length());
        for (int i = 0; i < answer.length(); i++) {
            char c = answer.charAt(i);
            if (c >= '\u0660' && c <= '\u0669') ascii.append((char) ('0' + (c - '\u0660')));
            else if (c >= '\u06F0' && c <= '\u06F9') ascii.append((char) ('0' + (c - '\u06F0')));
            else ascii.append(c);
        }
        String plain = ascii.toString();
        if (!expected.matches("-?\\d+")) return plain.contains(expected.toLowerCase(java.util.Locale.ROOT));
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("-?\\d+").matcher(plain);
        while (m.find()) {
            if (m.group().equals(expected)) return true;
        }
        for (String[] w : WORDS) {
            if (w[0].equals(expected) && plain.contains(w[1])) return true;
        }
        return false;
    }
}
