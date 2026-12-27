package decompilerfind;

import java.util.List;
import java.util.Objects;

/** Dependency-free unit checks; all inputs are synthetic strings. */
public final class MatchesTest {
    private static int assertions;

    private static void same(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError("Expected " + expected + "; got " + actual);
        }
        assertions++;
    }

    private static void literal() {
        var lines = List.of("int a = a + 7;", "", "[a+b] [a+b] aaab", "a+b");
        Matches found = Matches.find(lines, "[a+b]", false);
        same(2, found.size());
        same(new Matches.Hit(2, 0, 5), found.get(0));
        same(new Matches.Hit(2, 6, 11), found.get(1));
        same(1, Matches.find(lines, "a + 7;", true).size());
        same(0, Matches.find(lines, "ba+b", false).size());
        same(0, Matches.find(lines, "", false).size());
        same(0, Matches.find(List.of(), "a", true).size());
        same(2, Matches.find(List.of("aaaaa"), "aa", true).size());
        same(1, Matches.find(List.of("x  y"), "  ", true).size());
    }

    private static void caseAndUnicode() {
        var text = List.of("Beacon beacon BEACON", "x\ud83d\ude80Å på å", "Beacon");
        same(4, Matches.find(text, "bEaCoN", false).size());
        same(0, Matches.find(text, "bEaCoN", true).size());
        same(2, Matches.find(text, "Beacon", true).size());
        var accents = Matches.find(text, "å", false);
        same(3, accents.size());
        same(new Matches.Hit(1, 3, 4), accents.get(0));
        same(new Matches.Hit(1, 8, 9), accents.get(2));
        same(2, Matches.find(text, "å", true).size());
        same(2, Matches.find(List.of("iI"), "i", false).size());
        System.out.println("PASS case option, Unicode case folding and UTF-16 offsets");
    }

    private static void wholeWords() {
        var sample = List.of("Beacon beacon BEACON BeaconValue");
        same(4, Matches.find(sample, "beacon", false, false).size());
        same(3, Matches.find(sample, "beacon", false, true).size());
        same(1, Matches.find(sample, "beacon", true, true).size());
        same(0, Matches.find(sample, "", false, true).size());
        same(0, Matches.find(List.of("fo", "o"), "foo", false, true).size());
        var embedded = List.of("_foo foo_bar 8foo foo2 αfoo foo中", "foo\u0301 \ud801\udc00foo");
        same(0, Matches.find(embedded, "foo", false, true).size());
        same(1, Matches.find(List.of("foo\u0301 foo"), "foo\u0301", true, true).size());
        same(3, Matches.find(List.of("foo", "(foo) + foo.bar"), "foo", true, true).size());
        same(1, Matches.find(List.of("xfoo(x) foo(y)"), "foo(", true, true).size());
        same(1, Matches.find(List.of("v[a+b]w"), "[a+b]", false, true).size());
        same(1, Matches.find(List.of("x  y"), "  ", true, true).size());
        String overlap = "xa-a-a";
        var accepted = Matches.find(List.of(overlap), "a-a", true, true);
        same(1, accepted.size());
        same(overlap.lastIndexOf("a-a"), accepted.get(0).start());
        same(2, Matches.find(List.of("+++++"), "++", true, true).size());
        System.out.println("PASS independent word/case filters, punctuation and rejected overlaps");
    }

    private static void contexts() {
        var input = new java.util.ArrayList<>(List.of("", "Beacon beacon"));
        var result = Matches.find(input, "beacon", false, true);
        input.clear();
        same("L2:1  ‹Beacon› beacon", result.context(0));
        same("L2:8  Beacon ‹beacon›", result.context(1));
        var markup = Matches.find(List.of("<html>\tneedle\n"), "needle", true, false);
        same("L1:8  <html> ‹needle› ", markup.context(0));
        String trail = "\ud83d\ude80".repeat(80);
        String needle = "X" + trail + "Z";
        String longLine = trail + needle + trail;
        var longMatch = Matches.find(List.of(longLine), needle, true, true);
        String row = longMatch.context(0);
        same(true, row.contains("‹X") && row.contains("…›") && row.endsWith("…"));
        same(true, row.length() < 160);
        same(false, row.codePoints().anyMatch(cp -> Character.getType(cp) == Character.SURROGATE));
        same(needle, longLine.substring(longMatch.get(0).start(), longMatch.get(0).end()));
        System.out.println("PASS bounded plain text contexts, original spans and one-based columns");
    }

    private static void movement() {
        Matches hits = Matches.find(List.of("abc", "xabc", "a abc"), "abc", false);
        same(0, hits.step(-1, true));
        same(2, hits.step(-1, false));
        same(1, hits.step(0, true));
        same(1, hits.step(2, false));
        same(2, hits.step(0, false));
        same(0, hits.step(2, true));
        same(0, Matches.find(List.of("one"), "ne", false).step(0, true));
        same(-1, Matches.find(List.of(""), "x", true).step(-1, false));
        System.out.println("PASS next, previous, both wraps, singleton, empty");
    }

    private static void cancellation() {
        Thread.currentThread().interrupt();
        try {
            Matches.find(List.of("stop"), "t", true);
            throw new AssertionError("Cancelled search returned stale hits");
        }
        catch (java.util.concurrent.CancellationException expected) {
            same(true, Thread.currentThread().isInterrupted());
        }
        finally {
            Thread.interrupted();
        }
        System.out.println("PASS cancellation before scanning a superseded snapshot");
    }

    public static void main(String[] args) {
        cancellation();
        movement();
        literal();
        caseAndUnicode();
        wholeWords();
        contexts();
        System.out.println("PASS literal, offsets, empty, absent, whitespace, logical rows, non-overlap: "
            + assertions + " assertions");
    }
}
