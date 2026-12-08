package com.ryxo.ai.voice.tts;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Prepares Arabic text for a speech engine.
 *
 * It does what must be done before anything is spoken and refuses to do more: it removes what must not be read aloud
 * (code, links, markup, emoji), it spells numbers, times and percentages out in Egyptian Arabic because a speech model
 * reads digits badly or not at all, and it leaves English words exactly as they are, since a technical term kept in
 * English is pronounced better than a bad translation. It never translates, never changes the meaning and never drops
 * a sentence.
 *
 * The letter normalisation is this build's own: tatweel and diacritics are removed and the alef and yeh variants are
 * unified, which is what the Egyptian voice reads most reliably. Everything else is the handover's.
 */
public final class ArabicTextNormalizer {

    private static final Pattern CODE = Pattern.compile("```.*?```|`[^`]*`", Pattern.DOTALL);
    private static final Pattern MARKUP = Pattern.compile("\\[\\[[^]]*]]|[*_#>~|]+|\\[([^\\]]*)]\\([^)]*\\)");
    private static final Pattern LINK = Pattern.compile("https?://\\S+");
    private static final Pattern EMOJI = Pattern.compile("[\\p{So}\\p{Cs}\\x{1F000}-\\x{1FAFF}]+");
    private static final Pattern SPACES = Pattern.compile("[ \\t\\x0B\\f\\r]+");
    private static final Pattern TIME = Pattern.compile("\\b(\\d{1,2}):(\\d{2})\\b");
    private static final Pattern PERCENT = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*[%٪]");
    private static final Pattern NUMBER = Pattern.compile("\\d+(?:\\.\\d+)?");

    private static final String[] ONES = {"صفر", "واحد", "اتنين", "تلاتة", "أربعة", "خمسة", "ستة", "سبعة",
            "تمانية", "تسعة", "عشرة", "حداشر", "اتناشر", "تلاتاشر", "أربعتاشر", "خمستاشر", "ستاشر", "سبعتاشر",
            "تمنتاشر", "تسعتاشر"};
    private static final String[] TENS = {"", "", "عشرين", "تلاتين", "أربعين", "خمسين", "ستين", "سبعين",
            "تمانين", "تسعين"};
    private static final String[] HUNDREDS = {"", "مية", "ميتين", "تلتمية", "أربعمية", "خمسمية", "ستمية",
            "سبعمية", "تمنمية", "تسعمية"};

    private ArabicTextNormalizer() {}

    /** Strips what must not be spoken and unifies the letters the voice reads most reliably. */
    public static String clean(String text) {
        String t = text == null ? "" : text;
        t = CODE.matcher(t).replaceAll(" ");
        t = MARKUP.matcher(t).replaceAll(" ");
        t = LINK.matcher(t).replaceAll(" ");
        t = t.replace('\u0640', ' ');
        t = t.replaceAll("[\\u064B-\\u0652]", "");
        t = t.replace('\u0623', '\u0627').replace('\u0625', '\u0627').replace('\u0622', '\u0627');
        t = t.replace('\u0649', '\u064A');
        return t;
    }

    /** The text as it should be spoken. Empty input gives empty output, never a placeholder. */
    public static String normalize(String text) {
        if (text == null || text.isBlank()) return "";
        String s = clean(text);
        s = EMOJI.matcher(s).replaceAll(" ");
        s = s.replace("٪", "%").replace("&", " و ").replace("—", "،").replace("–", "،");
        s = TIME.matcher(s).replaceAll(m -> Matcher.quoteReplacement(time(m.group(1), m.group(2))));
        s = PERCENT.matcher(s).replaceAll(m -> Matcher.quoteReplacement(words(m.group(1)) + " في المية"));
        s = NUMBER.matcher(s).replaceAll(m -> Matcher.quoteReplacement(words(m.group())));
        s = SPACES.matcher(s).replaceAll(" ");
        s = s.replaceAll("\\s+([،.!؟?])", "$1").replaceAll("([،.!؟?])\\1+", "$1");
        return s.trim();
    }

    /**
     * Splits a long answer into pieces a synthesiser can handle one after another, at sentence ends where it can, so
     * a pause lands where a sentence ends rather than mid-word.
     */
    public static List<String> chunks(String text, int maxChars) {
        List<String> out = new ArrayList<String>();
        String s = normalize(text);
        if (s.isEmpty()) return out;
        int limit = Math.max(40, maxChars);
        while (s.length() > limit) {
            int cut = -1;
            for (int i = Math.min(limit, s.length() - 1); i > limit / 2; i--) {
                char c = s.charAt(i);
                if (c == '.' || c == '؟' || c == '!' || c == '،' || c == '\n') {
                    cut = i + 1;
                    break;
                }
            }
            if (cut < 0) {
                cut = s.lastIndexOf(' ', limit);
                if (cut < limit / 2) cut = limit;
            }
            out.add(s.substring(0, cut).trim());
            s = s.substring(cut).trim();
        }
        if (!s.isEmpty()) out.add(s);
        return out;
    }

    private static String time(String hour, String minute) {
        int h = Integer.parseInt(hour);
        int m = Integer.parseInt(minute);
        String hw = hourWords(h);
        if (m == 0) return "الساعة " + hw + " بالظبط";
        if (m == 15) return "الساعة " + hw + " و ربع";
        if (m == 30) return "الساعة " + hw + " و نص";
        if (m == 45) return "الساعة " + hw + " إلا ربع";
        return "الساعة " + hw + " و " + minutes(m);
    }

    /** Three to ten take the short form in front of a plural noun: خمس دقايق, not خمسة دقايق. */
    private static final String[] COUNTED = {"", "", "", "تلات", "أربع", "خمس", "ست", "سبع", "تمان", "تسع",
            "عشر"};

    /** Minutes as they are said, not as they are written: one minute, two minutes, three to ten minutes. */
    private static String minutes(int m) {
        if (m == 1) return "دقيقة واحدة";
        if (m == 2) return "دقيقتين";
        if (m >= 3 && m <= 10) return COUNTED[m] + " دقايق";
        return words(String.valueOf(m)) + " دقيقة";
    }

    /** The hour as it is said: one o'clock is واحدة, and a 24-hour clock is read as written, never shifted by hand. */
    private static String hourWords(int h) {
        return h == 1 ? "واحدة" : words(String.valueOf(h));
    }

    /** An integer or decimal in Egyptian Arabic words. Shapes it does not know are left alone rather than mangled. */
    public static String words(String digits) {
        if (digits == null || digits.isEmpty()) return "";
        boolean negative = digits.startsWith("-");
        String d = negative ? digits.substring(1) : digits;
        String fraction = "";
        int dot = d.indexOf('.');
        if (dot >= 0) {
            fraction = d.substring(dot + 1);
            d = d.substring(0, dot);
        }
        if (d.isEmpty() || d.length() > 12 || !d.chars().allMatch(Character::isDigit)) return digits;
        StringBuilder b = new StringBuilder();
        long value = Long.parseLong(d);
        if (negative) b.append("سالب ");
        if (value == 0) b.append(ONES[0]);
        else b.append(underBillion(value));
        if (!fraction.isEmpty()) {
            b.append(" فاصلة ");
            for (char c : fraction.toCharArray()) b.append(ONES[c - '0']).append(' ');
        }
        return b.toString().trim();
    }

    private static String underBillion(long v) {
        StringBuilder b = new StringBuilder();
        long millions = v / 1_000_000;
        long thousands = (v / 1000) % 1000;
        long rest = v % 1000;
        if (millions > 0) {
            b.append(underThousand(millions)).append(" مليون");
            if (thousands > 0 || rest > 0) b.append(" و ");
        }
        if (thousands > 0) {
            if (thousands == 1) b.append("ألف");
            else if (thousands == 2) b.append("ألفين");
            else if (thousands <= 10) b.append(underThousand(thousands)).append(" آلاف");
            else b.append(underThousand(thousands)).append(" ألف");
            if (rest > 0) b.append(" و ");
        }
        if (rest > 0) b.append(underThousand(rest));
        return b.toString();
    }

    private static String underThousand(long v) {
        StringBuilder b = new StringBuilder();
        int hundreds = (int) (v / 100);
        int remainder = (int) (v % 100);
        if (hundreds > 0) b.append(HUNDREDS[hundreds]);
        if (remainder > 0) {
            if (hundreds > 0) b.append(" و ");
            if (remainder < 20) b.append(ONES[remainder]);
            else {
                int tens = remainder / 10;
                int ones = remainder % 10;
                if (ones > 0) b.append(ONES[ones]).append(" و ").append(TENS[tens]);
                else b.append(TENS[tens]);
            }
        }
        return b.toString();
    }
}
