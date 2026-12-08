package com.ryxo.ai.voice;

import com.ryxo.ai.core.Log;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * One mouth.
 *
 * Two answers that arrive close together must not talk over each other, and a long answer has to be interruptible.
 * Everything the application says out loud goes through here: the queue speaks one utterance at a time, in order, on
 * its own thread, and a stop clears what is waiting and stops what is being said.
 */
public final class SpeechQueue {

    /** Says one utterance. Blocking: the queue calls it from its own thread. */
    public interface Speaker {
        void speak(String text) throws Exception;
    }

    private static final int MAX_PENDING = 64;

    private final Speaker speaker;
    private final Runnable stopper;
    private final Deque<String> pending = new ArrayDeque<>();
    private Thread worker;
    private volatile boolean stopped;
    private volatile boolean speaking;
    private volatile boolean paused;
    private volatile int gapMs = 180;
    private int spoken;

    /** @param stopper stops the engine where it is, so an interrupted sentence does not finish itself. */
    public SpeechQueue(Speaker speaker, Runnable stopper) {
        this.speaker = speaker;
        this.stopper = stopper;
    }

    /** Adds an utterance to the end of the queue. Blank text and repeats of what is already waiting are dropped. */
    public synchronized void say(String text) {
        if (text == null || text.trim().isEmpty()) return;
        String line = text.trim();
        if (pending.contains(line) || pending.size() >= MAX_PENDING) return;
        stopped = false;
        pending.addLast(line);
        if (worker == null || !worker.isAlive()) {
            worker = new Thread(this::run, "ryxo-speech-queue");
            worker.setDaemon(true);
            worker.start();
        }
    }

    /**
     * The silence between two sentences of the same answer. A synthesiser stops at the end of its clip, which leaves
     * the sentences running together; this is the pause a listener needs to hear where one ends.
     */
    public void setSentenceGap(int millis) {
        gapMs = Math.max(0, Math.min(2000, millis));
    }

    public int sentenceGap() { return gapMs; }

    /** Holds the queue where it is. The sentence already being spoken finishes; nothing new starts. */
    public void pause() { paused = true; }

    /** Lets the queue carry on from where it stopped. */
    public void resume() {
        paused = false;
        synchronized (this) { notifyAll(); }
    }

    public boolean isPaused() { return paused; }

    /** Ends the sentence being spoken and moves straight to the next one. */
    public void skip() {
        try {
            stopper.run();
        } catch (RuntimeException e) {
            Log.warn("voice", "skip failed: " + e.getMessage());
        }
    }

    /** Stops what is being said and throws away what is waiting. */
    public void stop() {
        stopped = true;
        synchronized (this) {
            pending.clear();
        }
        try {
            stopper.run();
        } catch (RuntimeException e) {
            Log.warn("voice", "stop failed: " + e.getMessage());
        }
        Thread t = worker;
        if (t != null) t.interrupt();
    }

    public boolean isSpeaking() {
        return speaking;
    }

    public synchronized int pendingCount() {
        return pending.size();
    }

    public int spokenCount() {
        return spoken;
    }

    private void run() {
        while (true) {
            String next;
            synchronized (this) {
                next = pending.pollFirst();
            }
            if (next == null || stopped) return;
            awaitUnpaused();
            if (stopped) return;
            speaking = true;
            try {
                speaker.speak(next);
                spoken++;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                Log.warn("voice", "could not speak a queued sentence: " + e.getMessage());
            } finally {
                speaking = false;
            }
            if (stopped) return;
            if (gapMs > 0) {
                boolean more;
                synchronized (this) { more = !pending.isEmpty(); }
                if (more) {
                    try {
                        Thread.sleep(gapMs);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }
    }

    /** Waits while the queue is paused, without spinning and without holding the lock a caller needs. */
    private void awaitUnpaused() {
        while (paused && !stopped) {
            synchronized (this) {
                if (!paused || stopped) return;
                try {
                    wait(200);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }
}
