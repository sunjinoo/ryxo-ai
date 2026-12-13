package com.ryxo.ai.test;

import com.ryxo.ai.chat.Conversation;
import com.ryxo.ai.chat.ConversationIndex;
import com.ryxo.ai.chat.ConversationStore;
import com.ryxo.ai.chat.Message;
import com.ryxo.ai.core.Util;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Measures what the history search returns, so a relevance floor can be set from numbers rather than taste.
 *
 * <p>The conversations are a fixture built here, never a copy of a real one: the same measurement has to be
 * reproducible after any change, and a person's conversations are not test data. For every question it prints the
 * terms it searched for, the best hit's score and title, and then the two groups side by side - the questions that
 * should retrieve nothing and the ones that should retrieve something real.
 *
 * <pre>
 *   java -cp "ryxo-probe.jar;ryxo-ai.jar;lib/*" com.ryxo.ai.test.RetrievalProbe
 * </pre>
 */
public final class RetrievalProbe {

    /** Conversations with content, so a question that should match has something to match. */
    private static final String[][] FIXTURE = {
            {"Bakery receipts", "We settled on a 58mm wide receipt for the bakery printer.",
                    "The thermal paper order arrives on Tuesday."},
            {"Weekend in Alexandria", "We booked the Cecil hotel in Alexandria for the weekend.",
                    "The train leaves Cairo at seven in the morning."},
            {"Renaming script", "The python script renames every photo by its date taken.",
                    "It skips files that already have the right name."},
            {"The cat's medicine", "She takes half a tablet every morning with food.",
                    "The vet wants to see her again in three weeks."},
            {"Car service", "The garage said the brakes need replacing before winter.",
                    "The appointment is on the fourteenth at nine."},
            {"Molokhia recipe", "The molokhia cooks for fifteen minutes and no longer.",
                    "Garlic and coriander go in at the end."},
    };

    /** Questions that share no content word with the fixture, so a search for them should find nothing. */
    private static final String[] NOTHING = {
            "What is 26 plus 16?",
            "hello there",
            "What is the capital of Egypt?",
            "translate good morning into French",
            "What is 17 times 3?",
            "who won the world cup in 2018",
            "recommend a book about the sea",
            "what time is it",
    };

    /** Questions whose answer exists in one of the conversations above. */
    private static final String[] SOMETHING = {
            "what width did we pick for the bakery receipt?",
            "which hotel are we staying in for the weekend?",
            "what does the python script do to the photos?",
            "when does the cat take her medicine?",
            "what did the garage say about the car?",
            "how long does the molokhia cook for?",
            "what time does the train leave Cairo?",
            "when do the brakes get replaced?",
    };

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("ryxo-retrieval-probe");
        try {
            ConversationStore store = new ConversationStore(dir);
            for (String[] row : FIXTURE) {
                Conversation c = store.create("probe");
                c.title = row[0];
                // Every row is a question and its answer: a conversation with no answer is not a source, so a
                // fixture of questions alone would measure nothing.
                for (int i = 1; i < row.length; i++) {
                    c.messages.add(Message.user(i == 1 ? "Tell me about " + row[0].toLowerCase() + "."
                            : "And anything else about " + row[0].toLowerCase() + "?"));
                    c.messages.add(Message.assistant(row[i], "probe"));
                }
                store.save(c);
            }
            ConversationIndex index = new ConversationIndex(store);
            System.out.println("| group | question | terms | best score | best conversation | hits |");
            System.out.println("| --- | --- | --- | --- | --- | --- |");
            List<double[]> nothingScores = new ArrayList<double[]>();
            List<double[]> somethingScores = new ArrayList<double[]>();
            for (String q : NOTHING) {
                nothingScores.add(row(index, "should find nothing", q));
            }
            for (String q : SOMETHING) {
                somethingScores.add(row(index, "should find something", q));
            }
            System.out.println();
            System.out.println("should find nothing: best score from " + low(nothingScores) + " to " + high(nothingScores)
                    + ", " + countHits(nothingScores) + " of " + nothingScores.size() + " returned any hit");
            System.out.println("should find something: best score from " + low(somethingScores) + " to "
                    + high(somethingScores) + ", " + countHits(somethingScores) + " of " + somethingScores.size()
                    + " returned any hit");
        } finally {
            Util.deleteTree(dir);
        }
    }

    private static double[] row(ConversationIndex index, String group, String question) {
        List<String> terms = ConversationIndex.terms(question);
        List<ConversationIndex.Hit> hits = index.search(question, 3, "");
        double best = hits.isEmpty() ? 0 : hits.get(0).score;
        String title = hits.isEmpty() ? "" : hits.get(0).title;
        System.out.println("| " + group + " | " + question + " | " + String.join(" ", terms) + " | " + best + " | "
                + title + " | " + hits.size() + " |");
        return new double[]{best};
    }

    private static String low(List<double[]> rows) {
        double v = Double.MAX_VALUE;
        for (double[] r : rows) v = Math.min(v, r[0]);
        return v == Double.MAX_VALUE ? "n/a" : String.valueOf(v);
    }

    private static String high(List<double[]> rows) {
        double v = 0;
        for (double[] r : rows) v = Math.max(v, r[0]);
        return String.valueOf(v);
    }

    private static int countHits(List<double[]> rows) {
        int n = 0;
        for (double[] r : rows) if (r[0] > 0) n++;
        return n;
    }
}
