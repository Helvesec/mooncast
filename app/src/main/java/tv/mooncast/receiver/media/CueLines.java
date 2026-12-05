package tv.mooncast.receiver.media;

import java.util.ArrayList;
import java.util.List;

/**
 * The lines a caption is written in. Its own line breaks are kept: whoever wrote it
 * broke it where the sentence breaks. A line that is wider than its place is broken
 * again, between two words, and into lines of about the same width rather than a full
 * one and a word left over; a word wider than the place by itself is cut. Runs of spaces
 * become one, and a line without a word is no line.
 *
 * <p>How wide words are is asked of whoever draws them, so the rule is tested without a
 * screen.
 */
public final class CueLines {
    /** How wide a piece of text is when it is drawn, in the unit of the place given. */
    public interface Measure {
        float width(String text);
    }

    /** How finely the width of even lines is sought: in so many halvings of the place. */
    private static final int HALVINGS = 10;

    private CueLines() {}

    /** @param widest the width no line may pass */
    public static List<String> of(String text, float widest, Measure measure) {
        List<String> lines = new ArrayList<>();
        for (String written : text.split("\n")) {
            List<String> words = new ArrayList<>();
            for (String word : written.trim().split("\\s+")) {
                if (!word.isEmpty()) words.add(word);
            }
            if (words.isEmpty()) continue;
            List<String> broken = broken(words, widest, measure);
            if (broken.size() > 1) {
                // As narrow as it gets without one more line: the lines come out even.
                // Never so narrow that a word which fits its place is cut for it.
                float tooNarrow = 0;
                for (String word : words) {
                    tooNarrow = Math.max(tooNarrow, Math.min(measure.width(word), widest));
                }
                float enough = widest;
                for (int i = 0; i < HALVINGS; i++) {
                    float tried = (tooNarrow + enough) / 2;
                    List<String> narrower = broken(words, tried, measure);
                    if (narrower.size() <= broken.size()) {
                        broken = narrower;
                        enough = tried;
                    } else {
                        tooNarrow = tried;
                    }
                }
            }
            lines.addAll(broken);
        }
        return lines;
    }

    /** Each line takes the words that fit it, in their order. */
    private static List<String> broken(List<String> words, float widest, Measure measure) {
        List<String> lines = new ArrayList<>();
        String line = "";
        for (String word : words) {
            String longer = line.isEmpty() ? word : line + " " + word;
            if (measure.width(longer) <= widest) {
                line = longer;
                continue;
            }
            if (!line.isEmpty()) lines.add(line);
            line = word;
            while (measure.width(line) > widest) {
                int fits = fitting(line, widest, measure);
                lines.add(line.substring(0, fits));
                line = line.substring(fits);
            }
        }
        if (!line.isEmpty()) lines.add(line);
        return lines;
    }

    /**
     * How much of a word wider than the place fits it: one character at the least, so
     * that every word ends, and never half of a character written in two.
     */
    private static int fitting(String word, float widest, Measure measure) {
        int fits = word.offsetByCodePoints(0, 1);
        while (fits < word.length()) {
            int next = word.offsetByCodePoints(fits, 1);
            if (measure.width(word.substring(0, next)) > widest) break;
            fits = next;
        }
        return fits;
    }
}
