package decompilerfind;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Immutable results in logical, displayed text. No Program or UI references. */
final class Matches {
    /** Half-open Java text offsets within one logical Decompiler field. */
    record Hit(int line, int start, int end) {}

    private final List<String> lines;
    private final List<Hit> hits;

    private Matches(List<String> lines, List<Hit> hits) {
        this.lines = hits.isEmpty() ? List.of() : List.copyOf(lines);
        this.hits = hits; // private, exclusively owned after the scan
    }

    static Matches find(List<String> lines, String query, boolean matchCase) {
        return find(lines, query, matchCase, false);
    }

    static Matches find(List<String> lines, String query, boolean matchCase, boolean wholeWord) {
        if (query.isEmpty()) {
            return new Matches(List.of(), List.of());
        }
        List<Hit> found = new ArrayList<>();
        // Folding the strings ourselves could move offsets. Never interpret input as regex.
        int flags = Pattern.LITERAL;
        if (!matchCase) {
            flags |= Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
        }
        Matcher matcher = Pattern.compile(query, flags).matcher("");
        for (int i = 0; i < lines.size(); i++) {
            checkCancelled();
            String text = lines.get(i);
            matcher.reset(text);
            while (matcher.find()) {
                checkCancelled();
                int start = matcher.start();
                int end = matcher.end();
                if (wholeWord && (splitsWord(text, start) || splitsWord(text, end))) {
                    // A rejected candidate must not consume a later valid overlap, e.g.
                    // "a-a" in "xa-a-a". Skip only impossible starting boundaries.
                    int next = text.offsetByCodePoints(start, 1);
                    while (splitsWord(text, next)) {
                        checkCancelled();
                        next = text.offsetByCodePoints(next, 1);
                    }
                    matcher.region(next, text.length());
                    continue;
                }
                found.add(new Hit(i, start, end));
            }
        }
        return new Matches(lines, found);
    }

    private static void checkCancelled() {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException();
        }
    }

    // Test each edge of the literal. Punctuation, e.g. the '(' in "foo(", stays literal.
    private static boolean splitsWord(String text, int at) {
        return at > 0 && at < text.length() && word(text.codePointBefore(at)) &&
            word(text.codePointAt(at));
    }

    private static boolean word(int cp) {
        return cp == '_' || Character.isLetterOrDigit(cp) || switch (Character.getType(cp)) {
            case Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK,
                    Character.ENCLOSING_MARK -> true;
            default -> false;
        };
    }

    int size() {
        return hits.size();
    }

    /** -1 means no active result; the first step starts at the corresponding end. */
    int step(int active, boolean forward) {
        if (hits.isEmpty()) {
            return -1;
        }
        if (active < 0) {
            return forward ? 0 : size() - 1;
        }
        return Math.floorMod(active + (forward ? 1 : -1), size());
    }

    Hit get(int index) {
        return hits.get(index);
    }

    boolean sameLine(int line, String displayed) {
        return lines.get(line).equals(displayed);
    }

    /** Format only a requested row. Bound work even for very long lines and queries. */
    String context(int index) {
        Hit hit = get(index);
        String text = lines.get(hit.line());
        int left = hit.start();
        for (int n = 0; n < 12 && left > 0; n++) {
            left -= Character.charCount(text.codePointBefore(left));
        }
        int middle = advance(text, hit.start(), hit.end(), 24);
        int right = advance(text, hit.end(), text.length(), 18);
        // The fixed prefix prevents a cell starting with user-supplied Swing HTML.
        StringBuilder row = new StringBuilder("L").append(hit.line() + 1).append(':')
            .append(hit.start() + 1).append("  ");
        if (left > 0) {
            row.append('…');
        }
        appendPlain(row, text, left, hit.start());
        row.append('‹');
        appendPlain(row, text, hit.start(), middle);
        if (middle < hit.end()) {
            row.append('…');
        }
        row.append('›');
        appendPlain(row, text, hit.end(), right);
        if (right < text.length()) {
            row.append('…');
        }
        return row.toString();
    }

    private static int advance(String text, int at, int end, int limit) {
        for (int n = 0; n < limit && at < end; n++) {
            at += Character.charCount(text.codePointAt(at));
        }
        return at;
    }

    private static void appendPlain(StringBuilder out, String text, int start, int end) {
        for (int at = start; at < end;) {
            int cp = text.codePointAt(at);
            boolean control = Character.isISOControl(cp) || Character.getType(cp) == Character.FORMAT;
            out.appendCodePoint(control ? ' ' : cp);
            at += Character.charCount(cp);
        }
    }
}
