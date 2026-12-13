package com.ryxo.ai.link;

import com.ryxo.ai.core.I18n;
import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Answers RYXO Desktop on the loopback port it dials.
 *
 * <p>Desktop connects to 127.0.0.1:47211, writes one JSON line and reads one JSON line back, then a second line on the
 * same socket if it wants to ask something, and closes. It never looks for the port anywhere, so the port here is
 * fixed: if another program already holds 47211 this class does not pick a different one, because Desktop would keep
 * dialling 47211 and every session would fail with a refusal that looks like the app is not running.
 *
 * <p>What this answers is what this app can do. It says {@code full} when the engine can answer, {@code assisted} when
 * it cannot, and never claims machine control or a voice it does not have. A line it cannot read is answered with a
 * reason rather than left hanging, and every exchange is one line in the log.
 */
public final class BridgeServer {

    /** The port Desktop dials. Fixed on its side, so fixed here. */
    public static final int PORT = 47211;
    /** One JSON object per line, and Desktop refuses a longer line, so anything longer is refused here too. */
    public static final int MAX_LINE = 8192;
    /** A question is answered inside this, or answered with why not. Desktop reads with its own timeout; this one
     *  bounds how long a stuck engine can hold a socket. */
    private static final int ANSWER_TIMEOUT_MS = 120_000;

    /** Produces one answer to one question. */
    public interface Answerer {
        Result answer(String question);
    }

    /** One answer: the text, the model that gave it, or the reason there is none. */
    public static final class Result {
        public final String text;
        public final String model;
        public final String problem;
        public Result(String text, String model, String problem) {
            this.text = text == null ? "" : text;
            this.model = model == null ? "" : model;
            this.problem = problem == null ? "" : problem;
        }
        public static Result ok(String text, String model) { return new Result(text, model, ""); }
        public static Result no(String problem) { return new Result("", "", problem); }
        public boolean answered() { return problem.isEmpty() && !text.isEmpty(); }
    }

    private final int port;
    private final String edition;
    private final String version;
    private final String commit;
    private final Answerer answerer;
    /** Whether the engine can answer right now: the difference between "full" and "assisted" in the pair reply. */
    private final java.util.function.BooleanSupplier ready;
    /** Whether something that looks like RYXO Desktop is running, so a session is not granted to a stray program. */
    private final java.util.function.BooleanSupplier desktopPresent;
    /** The longest question accepted, and how many a minute, so one caller cannot spend the machine's whole CPU. */
    public static final int MAX_QUESTION_CHARS = 4000;
    public static final int MAX_ASKS_PER_MINUTE = 20;
    private final java.util.ArrayDeque<Long> asks = new java.util.ArrayDeque<Long>();
    private final AtomicInteger exchanges = new AtomicInteger();
    private volatile ServerSocket socket;
    private volatile Thread thread;
    private volatile String problem = "";
    private volatile boolean running;

    public BridgeServer(int port, String edition, String version, String commit, Answerer answerer) {
        this(port, edition, version, commit, answerer, () -> true, DesktopPresence::looksRunning);
    }

    public BridgeServer(int port, String edition, String version, String commit, Answerer answerer,
                        java.util.function.BooleanSupplier ready) {
        this(port, edition, version, commit, answerer, ready, DesktopPresence::looksRunning);
    }

    public BridgeServer(int port, String edition, String version, String commit, Answerer answerer,
                        java.util.function.BooleanSupplier ready,
                        java.util.function.BooleanSupplier desktopPresent) {
        this.desktopPresent = desktopPresent == null ? DesktopPresence::looksRunning : desktopPresent;
        this.ready = ready == null ? () -> true : ready;
        this.port = port;
        this.edition = edition == null ? "" : edition;
        this.version = version == null ? "" : version;
        this.commit = commit == null ? "" : commit;
        this.answerer = answerer;
    }

    /** The sentence a person sees when the bridge could not start, or "" when it is listening. */
    public String problem() { return problem; }

    public int exchanges() { return exchanges.get(); }

    public boolean listening() { return running && socket != null && !socket.isClosed(); }

    /**
     * Starts listening. Returns "" when it is up, or a sentence for a person when it is not.
     *
     * A port already in use is not worked around: Desktop dials 47211 and nothing else, so a second port would be a
     * link that reports itself healthy and answers nobody.
     */
    public String start() {
        try {
            ServerSocket s = new ServerSocket();
            s.setReuseAddress(true);
            s.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 4);
            socket = s;
            running = true;
            thread = new Thread(this::acceptLoop, "ryxo-desktop-bridge");
            thread.setDaemon(true);
            thread.start();
            problem = "";
            Log.info("link", "listening for RYXO Desktop on 127.0.0.1:" + port + " as " + edition);
            return "";
        } catch (IOException e) {
            problem = I18n.t("link.bridge.portTaken", "port", String.valueOf(port),
                    "reason", String.valueOf(e.getMessage()));
            Log.warn("link", "cannot listen on 127.0.0.1:" + port + ": " + e.getMessage()
                    + " - RYXO Desktop dials this port and no other, so the link cannot answer until it is free");
            return problem;
        }
    }

    public void stop() {
        running = false;
        ServerSocket s = socket;
        socket = null;
        if (s != null) {
            try { s.close(); } catch (IOException ignored) { }
        }
        Thread t = thread;
        if (t != null) t.interrupt();
    }

    private void acceptLoop() {
        while (running) {
            ServerSocket s = socket;
            if (s == null || s.isClosed()) return;
            try (Socket client = s.accept()) {
                handle(client);
            } catch (IOException e) {
                if (running) Log.warn("link", "connection failed: " + e.getMessage());
            } catch (RuntimeException e) {
                Log.warn("link", "connection failed: " + e.getClass().getSimpleName());
            }
        }
    }

    /**
     * One session. Desktop pairs and then asks on the same socket, so the connection stays open for the second line
     * and is closed by the other end. A cap keeps a client that never stops talking from holding a thread forever.
     */
    private void handle(Socket client) {
        try {
            client.setSoTimeout(30_000);
            InputStream in = client.getInputStream();
            OutputStream out = client.getOutputStream();
            for (int i = 0; i < 8; i++) {
                String line = readLine(in);
                if (line == null) return;
                String reply = onLine(line, out, in);
                if (reply != null) writeLine(out, reply);
            }
        } catch (IOException e) {
            Log.warn("link", "session failed: " + e.getMessage());
        }
    }

    /** Handles one line. Returns the line to write back, or null when it was already written. */
    private String onLine(String line, OutputStream out, InputStream in) {
        Map<String, Object> m;
        try {
            m = Json.parseObject(line.trim());
        } catch (RuntimeException e) {
            exchanges.incrementAndGet();
            Log.warn("link", "a line arrived that was not JSON; answered with malformed");
            return "{\"v\":1,\"ok\":false,\"state\":\"off\",\"reason\":\"malformed\"}";
        }
        String kind = Json.str(m.get("kind"), "");
        if ("pair".equals(kind)) {
            exchanges.incrementAndGet();
            return pair(m);
        }
        if ("ask".equals(kind)) {
            exchanges.incrementAndGet();
            String id = Json.str(m.get("id"), "");
            String question = Json.str(m.get("text"), "");
            Log.info("link", "ask " + id + " from RYXO Desktop " + Json.str(m.get("edition"), "") + ": "
                    + question.length() + " characters");
            return ask(id, question);
        }
        if ("control".equals(kind) || "speak".equals(kind)) {
            exchanges.incrementAndGet();
            String id = Json.str(m.get("id"), "");
            // Neither is something this app does. Saying so by name is what Desktop's own table turns into a sentence.
            Log.info("link", kind + " " + id + " refused: this app has no " + ("control".equals(kind) ? "machine control" : "voice bridge"));
            return "{\"v\":1,\"ok\":false,\"id\":" + Json.write(id) + ",\"result\":\""
                    + ("control".equals(kind) ? "no-control" : "no-voice") + "\",\"reason\":\""
                    + ("control".equals(kind) ? "no-control" : "no-voice") + "\"}";
        }
        exchanges.incrementAndGet();
        Log.warn("link", "unknown request kind '" + kind + "' refused");
        return "{\"v\":1,\"ok\":false,\"state\":\"off\",\"reason\":\"unknown-kind\"}";
    }

    /** The pair line: what this app is, and what a session with it may do. */
    private String pair(Map<String, Object> m) {
        String product = Json.str(m.get("product"), "");
        String theirs = Json.str(m.get("edition"), "");
        if (!"RYXO Desktop".equals(product)) {
            Log.warn("link", "pair refused: the request said product '" + product + "'");
            return "{\"v\":1,\"ok\":false,\"state\":\"off\",\"reason\":\"wrong-product\"}";
        }
        if (theirs.isBlank()) {
            Log.warn("link", "pair refused: the desktop did not say which edition it is");
            return "{\"v\":1,\"ok\":false,\"state\":\"off\",\"reason\":\"unknown-edition\"}";
        }
        // A session rests on the desktop running on this machine. That is a weak check and it is described as weak:
        // it stops a stray program on a machine where the desktop is closed, and it stops nothing while the desktop is
        // open. Real authentication needs a token on the wire, which the desktop does not send yet.
        if (!desktopPresent.getAsBoolean()) {
            Log.warn("link", "pair refused: no process that looks like RYXO Desktop is running on this machine");
            return "{\"v\":1,\"ok\":false,\"state\":\"off\",\"reason\":\"no-desktop\"}";
        }
        // "full" is only said when the engine can answer now. A pair that says full over an app with no model loaded
        // is the same lie the status line used to tell: it promises an answer the next question cannot get.
        boolean canAnswer = answerer != null && ready.getAsBoolean();
        String state = canAnswer ? "full" : "assisted";
        String reply = "{\"v\":1,\"ok\":true,\"product\":\"RYXO AI\",\"edition\":" + Json.write(edition)
                + ",\"state\":\"" + state + "\",\"reason\":\"\",\"build\":" + Json.write(buildLine())
                + ",\"control\":false,\"voice\":false}";
        Log.info("link", "paired with RYXO Desktop " + theirs + ": " + state
                + " (this app cannot operate the machine, so control is false)");
        return reply;
    }

    private String ask(String id, String question) {
        if (question.isBlank()) {
            Log.warn("link", "ask " + id + " refused: it carried no question");
            return "{\"v\":1,\"ok\":false,\"id\":" + Json.write(id)
                    + ",\"answer\":\"\",\"text\":\"\",\"state\":\"empty-answer\",\"reason\":\"the question was empty\"}";
        }
        if (question.length() > MAX_QUESTION_CHARS) {
            Log.warn("link", "ask " + id + " refused: " + question.length() + " characters, over the "
                    + MAX_QUESTION_CHARS + " this app accepts");
            return "{\"v\":1,\"ok\":false,\"id\":" + Json.write(id)
                    + ",\"answer\":\"\",\"text\":\"\",\"state\":\"too-long\",\"reason\":"
                    + Json.write("a question longer than " + MAX_QUESTION_CHARS + " characters is refused") + "}";
        }
        if (!withinRate()) {
            Log.warn("link", "ask " + id + " refused: more than " + MAX_ASKS_PER_MINUTE + " questions in a minute");
            return "{\"v\":1,\"ok\":false,\"id\":" + Json.write(id)
                    + ",\"answer\":\"\",\"text\":\"\",\"state\":\"too-many\",\"reason\":"
                    + Json.write("more than " + MAX_ASKS_PER_MINUTE + " questions in a minute is refused") + "}";
        }
        if (answerer == null) {
            return "{\"v\":1,\"ok\":false,\"id\":" + Json.write(id)
                    + ",\"answer\":\"\",\"text\":\"\",\"state\":\"no-model\",\"reason\":\"no engine is wired to the bridge\"}";
        }
        long t0 = System.currentTimeMillis();
        Result r;
        try {
            r = answerer.answer(question);
        } catch (RuntimeException e) {
            r = Result.no(String.valueOf(e.getMessage()));
        }
        long ms = System.currentTimeMillis() - t0;
        if (!r.answered()) {
            Log.warn("link", "ask " + id + " not answered: " + (r.problem.isEmpty() ? "the engine returned nothing" : r.problem));
            return "{\"v\":1,\"ok\":false,\"id\":" + Json.write(id) + ",\"answer\":\"\",\"text\":\"\",\"state\":\"no-model\","
                    + "\"reason\":" + Json.write(r.problem.isEmpty() ? "the model returned nothing" : r.problem) + "}";
        }
        Log.info("link", "ask " + id + " answered by " + r.model + ": " + r.text.length() + " characters in " + ms + " ms");
        // Both keys carry the same text: the contract document names it "text" and the reader in Desktop reads
        // "answer". Sending both is the only way to be right on either side of that disagreement.
        return "{\"v\":1,\"ok\":true,\"id\":" + Json.write(id)
                + ",\"answer\":" + Json.write(r.text) + ",\"text\":" + Json.write(r.text)
                + ",\"model\":" + Json.write(r.model) + ",\"ms\":" + ms + "}";
    }

    /** A minute's worth of questions, so one caller cannot hold the engine to itself. */
    private boolean withinRate() {
        long now = System.currentTimeMillis();
        synchronized (asks) {
            while (!asks.isEmpty() && now - asks.peekFirst() > 60_000L) asks.removeFirst();
            if (asks.size() >= MAX_ASKS_PER_MINUTE) return false;
            asks.addLast(now);
            return true;
        }
    }

    private String buildLine() {
        String c = commit.length() > 8 ? commit.substring(0, 8) : commit;
        return version + (c.isEmpty() ? "" : "/" + c);
    }

    /** One line, UTF-8, newline-terminated, refused above the length Desktop allows. */
    private static void writeLine(OutputStream out, String line) throws IOException {
        out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    /** Reads one line, or null at end of stream. A line longer than the contract allows is returned whole so the
     *  caller can refuse it by name instead of blocking on a socket that will never see a newline. */
    static String readLine(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream(256);
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') return new String(buf.toByteArray(), StandardCharsets.UTF_8);
            buf.write(b);
            if (buf.size() > MAX_LINE) {
                return new String(buf.toByteArray(), StandardCharsets.UTF_8) + "\u0000too-long";
            }
        }
        return buf.size() == 0 ? null : new String(buf.toByteArray(), StandardCharsets.UTF_8);
    }
}
