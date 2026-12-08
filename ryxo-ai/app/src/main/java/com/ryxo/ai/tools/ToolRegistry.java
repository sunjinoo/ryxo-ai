package com.ryxo.ai.tools;

import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.docs.DocumentService;
import com.ryxo.ai.engine.ChatMessage;
import com.ryxo.ai.engine.EngineManager;
import com.ryxo.ai.engine.TokenListener;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The tools Lisa can actually run. A tool is listed here only when the code behind it works; the ones that need a
 * model say so and refuse to pretend when no model is running. Anything that changes files asks first.
 */
public final class ToolRegistry {

    public static final class Tool {
        public final String id;
        public final String name;
        public final String category;
        public final String description;
        public final String capability;
        public final boolean requiresModel;
        public final boolean destructive;
        public final String inputs;
        public final String outputs;

        Tool(String id, String name, String category, String description, String capability,
             boolean requiresModel, boolean destructive, String inputs, String outputs) {
            this.id = id;
            this.name = name;
            this.category = category;
            this.description = description;
            this.capability = capability;
            this.requiresModel = requiresModel;
            this.destructive = destructive;
            this.inputs = inputs;
            this.outputs = outputs;
        }
    }

    public static final class Result {
        public final boolean ok;
        public final String output;
        public final String error;
        public final boolean needsConfirmation;
        public final String plan;

        private Result(boolean ok, String output, String error, boolean needsConfirmation, String plan) {
            this.ok = ok;
            this.output = output;
            this.error = error;
            this.needsConfirmation = needsConfirmation;
            this.plan = plan;
        }

        static Result ok(String output) { return new Result(true, output, null, false, null); }
        static Result fail(String error) { return new Result(false, "", error, false, null); }
        static Result confirm(String plan) { return new Result(false, "", null, true, plan); }
    }

    public interface Confirm {
        boolean ask(String question, String plan);
    }

    private final DocumentService documents;
    private final EngineManager engines;
    private final List<Tool> tools = new ArrayList<Tool>();

    public ToolRegistry(DocumentService documents, EngineManager engines) {
        this.documents = documents;
        this.engines = engines;
        tools.add(new Tool("text.stats", "Text statistics", "Writing",
                "Counts words, characters, sentences and lines, and the most common words.", "tools-library", false, false,
                "text", "counts"));
        tools.add(new Tool("text.extract", "Extract text from a file", "Document analysis",
                "Reads a PDF, DOCX, XLSX, PPTX or text file and returns its text.", "file-read-basic", false, false,
                "file path", "text"));
        tools.add(new Tool("csv.table", "CSV to table", "Productivity",
                "Turns CSV or TSV text into a Markdown table.", "tools-library", false, false, "csv text", "markdown table"));
        tools.add(new Tool("math.eval", "Calculate", "Mathematics",
                "Evaluates an arithmetic expression, including brackets, powers and common functions.", "tools-library", false, false,
                "expression", "number"));
        tools.add(new Tool("file.search", "Search a folder", "Local search",
                "Finds files by name and by content inside one folder.", "tools-library", false, false,
                "folder path :: words", "matching files"));
        tools.add(new Tool("file.organize", "Organise a folder", "File organisation",
                "Groups files into subfolders by extension. Shows the plan and waits for confirmation.", "tools-library", false, true,
                "folder path", "moved files"));
        tools.add(new Tool("text.summarize", "Summarise", "Summarisation",
                "Summarises text with the active local model.", "writing-tools", true, false, "text", "summary"));
        tools.add(new Tool("text.translate", "Translate", "Translation",
                "Translates text with the active local model. Say the target language in the input.", "writing-tools", true, false,
                "text", "translation"));
        tools.add(new Tool("text.rewrite", "Rewrite", "Writing",
                "Rewrites text with the active local model in a clearer voice.", "writing-tools", true, false, "text", "rewritten text"));
        tools.add(new Tool("code.explain", "Explain code", "Coding",
                "Explains what a piece of code does, using the active local model.", "coding-assist", true, false, "code", "explanation"));
    }

    public List<Tool> all() { return new ArrayList<Tool>(tools); }

    public Tool byId(String id) {
        for (Tool t : tools) if (t.id.equals(id)) return t;
        return null;
    }

    public List<Tool> available(com.ryxo.ai.editions.EditionRegistry editions) {
        List<Tool> out = new ArrayList<Tool>();
        for (Tool t : tools) if (editions == null || editions.has(t.capability)) out.add(t);
        return out;
    }

    public Result run(String toolId, String input, Confirm confirm) {
        Tool t = byId(toolId);
        if (t == null) return Result.fail("no such tool: " + toolId);
        if (t.requiresModel && (engines == null || engines.state() != EngineManager.State.READY)) {
            return Result.fail("this tool needs a running model. Start one from Models first.");
        }
        switch (toolId) {
            case "text.stats": return stats(input);
            case "text.extract": return extract(input);
            case "csv.table": return csvTable(input);
            case "math.eval": return math(input);
            case "file.search": return fileSearch(input);
            case "file.organize": return organize(input, confirm);
            case "text.summarize": return model("Summarise the following text in a short paragraph. Keep every number exactly as written.\n\n", input);
            case "text.translate": return model("Translate the following text. If the target language is stated, use it; otherwise translate between Arabic and English, whichever is the other language of the text.\n\n", input);
            case "text.rewrite": return model("Rewrite the following text so it is clearer and shorter, keeping the meaning and the language.\n\n", input);
            case "code.explain": return model("Explain what this code does, in plain language, then list anything that looks wrong.\n\n", input);
            default: return Result.fail("no such tool: " + toolId);
        }
    }

    private Result stats(String text) {
        if (text == null || text.trim().isEmpty()) return Result.fail("nothing to count");
        String[] words = text.trim().split("\\s+");
        int sentences = text.split("[.!?\\u061f\\u06d4]+").length;
        Map<String, Integer> freq = new LinkedHashMap<String, Integer>();
        for (String w : words) {
            String k = w.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
            if (k.length() < 3) continue;
            freq.merge(k, 1, Integer::sum);
        }
        List<Map.Entry<String, Integer>> top = new ArrayList<Map.Entry<String, Integer>>(freq.entrySet());
        top.sort((a, b) -> b.getValue() - a.getValue());
        StringBuilder sb = new StringBuilder();
        sb.append("words: ").append(words.length).append("\n");
        sb.append("characters: ").append(text.length()).append("\n");
        sb.append("sentences: ").append(sentences).append("\n");
        sb.append("lines: ").append(text.split("\n").length).append("\n");
        sb.append("most common: ");
        for (int i = 0; i < Math.min(8, top.size()); i++) {
            if (i > 0) sb.append(", ");
            sb.append(top.get(i).getKey()).append(" (").append(top.get(i).getValue()).append(")");
        }
        return Result.ok(sb.toString());
    }

    private Result extract(String input) {
        if (documents == null) return Result.fail("document service unavailable");
        Path p = Path.of(input.trim());
        try {
            DocumentService.Document d = documents.importFile(p);
            return Result.ok("imported " + d.name + ": " + d.chars + " characters in " + d.chunks.size() + " chunks\n\n"
                    + Util.ellipsis(String.join("\n\n", d.chunks), 2000));
        } catch (IOException e) {
            return Result.fail(e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    private Result csvTable(String input) {
        String[] lines = input.split("\n");
        if (lines.length == 0) return Result.fail("no rows");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            String sep = lines[i].contains("\t") ? "\t" : ",";
            String[] cells = lines[i].split(sep, -1);
            sb.append("|");
            for (String c : cells) sb.append(" ").append(c.trim()).append(" |");
            sb.append("\n");
            if (i == 0) {
                sb.append("|");
                for (int c = 0; c < cells.length; c++) sb.append("---|");
                sb.append("\n");
            }
        }
        return Result.ok(sb.toString());
    }

    private Result math(String input) {
        try {
            double v = new Expression(input).parse();
            return Result.ok(v == Math.rint(v) && Math.abs(v) < 1e15 ? String.valueOf((long) v) : String.valueOf(v));
        } catch (RuntimeException e) {
            return Result.fail("cannot evaluate: " + e.getMessage());
        }
    }

    private Result fileSearch(String input) {
        String[] parts = input.split("::");
        Path dir = Path.of(parts[0].trim());
        String words = parts.length > 1 ? parts[1].trim().toLowerCase(Locale.ROOT) : "";
        if (!Files.isDirectory(dir)) return Result.fail("not a folder: " + dir);
        StringBuilder sb = new StringBuilder();
        int found = 0;
        try (var stream = Files.list(dir)) {
            for (Path p : (Iterable<Path>) stream::iterator) {
                if (!Files.isRegularFile(p)) continue;
                boolean match = words.isEmpty() || p.getFileName().toString().toLowerCase(Locale.ROOT).contains(words);
                if (!match && documents != null && documents.canRead(p) && Files.size(p) < 2_000_000) {
                    try {
                        match = documents.importFile(p) != null && documents.fullText(documents.all().get(documents.all().size() - 1).id)
                                .toLowerCase(Locale.ROOT).contains(words);
                    } catch (IOException ignored) { }
                }
                if (match) {
                    sb.append(p.getFileName()).append("\n");
                    found++;
                }
                if (found >= 40) break;
            }
        } catch (IOException e) {
            return Result.fail("cannot read the folder: " + e.getMessage());
        }
        return found == 0 ? Result.ok("nothing matched") : Result.ok(found + " file(s):\n" + sb);
    }

    private Result organize(String input, Confirm confirm) {
        Path dir = Path.of(input.trim());
        if (!Files.isDirectory(dir)) return Result.fail("not a folder: " + dir);
        Map<String, List<Path>> plan = new LinkedHashMap<String, List<Path>>();
        try (var stream = Files.list(dir)) {
            for (Path p : (Iterable<Path>) stream::iterator) {
                if (!Files.isRegularFile(p)) continue;
                String name = p.getFileName().toString();
                int dot = name.lastIndexOf('.');
                String ext = dot < 0 ? "other" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
                plan.computeIfAbsent(ext, k -> new ArrayList<Path>()).add(p);
            }
        } catch (IOException e) {
            return Result.fail("cannot read the folder: " + e.getMessage());
        }
        if (plan.isEmpty()) return Result.ok("nothing to move");
        StringBuilder preview = new StringBuilder();
        int total = 0;
        for (Map.Entry<String, List<Path>> e : plan.entrySet()) {
            preview.append(e.getKey()).append("/ : ").append(e.getValue().size()).append(" file(s)\n");
            total += e.getValue().size();
        }
        if (confirm == null) return Result.confirm(preview.toString());
        boolean go = confirm.ask("Move " + total + " files into subfolders by extension in " + dir + "?", preview.toString());
        if (!go) return Result.fail("cancelled by the user");
        int moved = 0;
        for (Map.Entry<String, List<Path>> e : plan.entrySet()) {
            Path target = dir.resolve(e.getKey());
            try {
                Files.createDirectories(target);
                for (Path p : e.getValue()) {
                    Files.move(p, target.resolve(p.getFileName()), StandardCopyOption.REPLACE_EXISTING);
                    moved++;
                }
            } catch (IOException ex) {
                Log.warn("tools", "organise failed for " + e.getKey() + ": " + ex.getMessage());
            }
        }
        return Result.ok("moved " + moved + " files\n" + preview);
    }

    private Result model(String instruction, String input) {
        if (input == null || input.trim().isEmpty()) return Result.fail("nothing to work on");
        List<ChatMessage> messages = new ArrayList<ChatMessage>();
        messages.add(ChatMessage.system("You are a precise writing tool inside RYXO AI. Follow the instruction exactly."));
        messages.add(ChatMessage.user(instruction + input));
        StringBuilder out = new StringBuilder();
        CountDownLatch done = new CountDownLatch(1);
        engines.generate(messages, new TokenListener() {
            @Override public void onToken(String piece) { out.append(piece); }
            @Override public void onDone(String full) { done.countDown(); }
            @Override public void onError(String message) { done.countDown(); }
        });
        try { done.await(180, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        String text = out.toString().trim();
        return text.isEmpty() ? Result.fail("the model returned nothing") : Result.ok(text);
    }

    /** Small recursive-descent evaluator: numbers, + - * / % ^, brackets, and a few functions. */
    static final class Expression {
        private final String s;
        private int i;

        Expression(String s) { this.s = s; }

        double parse() {
            double v = expr();
            skip();
            if (i < s.length()) throw new IllegalArgumentException("unexpected '" + s.charAt(i) + "'");
            return v;
        }

        private double expr() {
            double v = term();
            while (true) {
                skip();
                if (i < s.length() && (s.charAt(i) == '+' || s.charAt(i) == '-')) {
                    char op = s.charAt(i++);
                    double r = term();
                    v = op == '+' ? v + r : v - r;
                } else return v;
            }
        }

        private double term() {
            double v = power();
            while (true) {
                skip();
                if (i < s.length() && (s.charAt(i) == '*' || s.charAt(i) == '/' || s.charAt(i) == '%')) {
                    char op = s.charAt(i++);
                    double r = power();
                    v = op == '*' ? v * r : op == '/' ? v / r : v % r;
                } else return v;
            }
        }

        private double power() {
            double v = unary();
            skip();
            if (i < s.length() && s.charAt(i) == '^') {
                i++;
                return Math.pow(v, power());
            }
            return v;
        }

        private double unary() {
            skip();
            if (i < s.length() && s.charAt(i) == '-') { i++; return -unary(); }
            if (i < s.length() && s.charAt(i) == '+') { i++; return unary(); }
            return atom();
        }

        private double atom() {
            skip();
            if (i < s.length() && s.charAt(i) == '(') {
                i++;
                double v = expr();
                skip();
                if (i >= s.length() || s.charAt(i) != ')') throw new IllegalArgumentException("missing )");
                i++;
                return v;
            }
            if (i < s.length() && Character.isLetter(s.charAt(i))) {
                int start = i;
                while (i < s.length() && Character.isLetter(s.charAt(i))) i++;
                String name = s.substring(start, i).toLowerCase(Locale.ROOT);
                skip();
                if (i >= s.length() || s.charAt(i) != '(') throw new IllegalArgumentException("expected ( after " + name);
                i++;
                double arg = expr();
                skip();
                if (i >= s.length() || s.charAt(i) != ')') throw new IllegalArgumentException("missing )");
                i++;
                switch (name) {
                    case "sqrt": return Math.sqrt(arg);
                    case "sin": return Math.sin(arg);
                    case "cos": return Math.cos(arg);
                    case "tan": return Math.tan(arg);
                    case "log": return Math.log(arg);
                    case "log10": return Math.log10(arg);
                    case "abs": return Math.abs(arg);
                    case "round": return Math.round(arg);
                    case "floor": return Math.floor(arg);
                    case "ceil": return Math.ceil(arg);
                    default: throw new IllegalArgumentException("unknown function " + name);
                }
            }
            int start = i;
            while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) i++;
            if (start == i) throw new IllegalArgumentException("expected a number at " + start);
            return Double.parseDouble(s.substring(start, i));
        }

        private void skip() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }
    }
}
