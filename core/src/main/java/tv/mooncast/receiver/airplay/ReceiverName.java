package tv.mooncast.receiver.airplay;

/**
 * The name a receiver can be announced under, made from whatever name it was given: the
 * name of a device is typed by its user, in any script, or comes from a factory.
 *
 * <p>Control characters are dropped, and those that space a text (tab, line feed, the
 * line and paragraph separators) count as spaces; every run of spaces becomes one space
 * and none is left at either end. An accent, a selector or a joiner with no character to
 * hang on, at the head of the name or after a space, is dropped. The name is then cut to
 * {@link #MAX_BYTES}: a DNS-SD instance name holds 63 bytes of UTF-8, and the record of
 * sound alone is named by twelve hexadecimal digits, an at sign and the name. The cut
 * falls between two characters as a reader sees them: never inside the bytes of one, nor
 * between a letter and its accents, the two halves of a flag, or the parts an emoji is
 * joined from.
 */
public final class ReceiverName {
    /** What the longest instance name leaves to the name: 63 bytes less "0123456789AB@". */
    public static final int MAX_BYTES = 50;

    private static final int JOINER = 0x200D;
    private static final int NON_JOINER = 0x200C;

    private ReceiverName() {}

    /**
     * The name {@code given} is announced as, or an empty string when nothing a reader
     * could see is left of it.
     */
    public static String announceable(String given) {
        String name = cut(spaced(given));
        return showsSomething(name) ? name : "";
    }

    /** {@code given} without control characters, its spaces single and none at an end. */
    private static String spaced(String given) {
        StringBuilder kept = new StringBuilder(given.length());
        boolean spaceDue = false;
        for (int i = 0; i < given.length(); ) {
            int point = given.codePointAt(i);
            i += Character.charCount(point);
            if (Character.isWhitespace(point) || Character.isSpaceChar(point)) {
                spaceDue = kept.length() > 0;
            } else if (!Character.isISOControl(point) && !loneSurrogate(point)
                    && !(hangsOn(point) && hangsOnNothing(point, kept, spaceDue))) {
                if (spaceDue) kept.append(' ');
                spaceDue = false;
                kept.appendCodePoint(point);
            }
        }
        return kept.toString();
    }

    /**
     * True when {@code point}, which hangs on a character, finds none after {@code kept}:
     * at the head of a name, after a space, or for a selector after a joiner, which is no
     * character to select a form of.
     */
    private static boolean hangsOnNothing(int point, StringBuilder kept, boolean spaceDue) {
        if (kept.length() == 0 || spaceDue) return true;
        char last = kept.charAt(kept.length() - 1);
        return variationSelector(point) && (last == JOINER || last == NON_JOINER);
    }

    private static boolean variationSelector(int point) {
        return (point >= 0xFE00 && point <= 0xFE0F) || (point >= 0xE0100 && point <= 0xE01EF);
    }

    /** Half of a pair, which no UTF-8 writes. */
    private static boolean loneSurrogate(int point) {
        return point >= Character.MIN_SURROGATE && point <= Character.MAX_SURROGATE;
    }

    /** False for a name made of spaces, joiners, selectors and accents alone. */
    private static boolean showsSomething(String name) {
        for (int i = 0; i < name.length(); ) {
            int point = name.codePointAt(i);
            i += Character.charCount(point);
            if (point != ' ' && !hangsOn(point)
                    && Character.getType(point) != Character.FORMAT) {
                return true;
            }
        }
        return false;
    }

    private static String cut(String name) {
        int end = 0;
        int bytes = 0;
        while (end < name.length()) {
            int next = characterEnd(name, end);
            int size = utf8Length(name, end, next);
            if (bytes + size > MAX_BYTES) break;
            bytes += size;
            end = next;
        }
        if (end == 0) end = pointsWithin(name, MAX_BYTES);
        return withoutLooseEnd(name, end);
    }

    /**
     * Where the character that starts at {@code start} ends: after its first code point
     * and all that hangs on it.
     */
    private static int characterEnd(String name, int start) {
        int first = name.codePointAt(start);
        int end = start + Character.charCount(first);
        if (regionalIndicator(first) && end < name.length()
                && regionalIndicator(name.codePointAt(end))) {
            end += 2;
        }
        while (end < name.length()) {
            int point = name.codePointAt(end);
            if (point == JOINER) {
                // Joins what comes before it to what comes after it.
                end += 1;
                if (end < name.length() && name.charAt(end) != ' ') {
                    end += Character.charCount(name.codePointAt(end));
                }
            } else if (hangsOn(point)) {
                end += Character.charCount(point);
            } else {
                break;
            }
        }
        return end;
    }

    /** True for what belongs to the code point before it and is never shown alone. */
    private static boolean hangsOn(int point) {
        switch (Character.getType(point)) {
            case Character.NON_SPACING_MARK:
            case Character.ENCLOSING_MARK:
            case Character.COMBINING_SPACING_MARK:
                // Accents, vowel signs, and the variation selectors.
                return true;
            default:
                return point == JOINER
                        || point == NON_JOINER
                        // The vowels and the finals of a Korean syllable written in parts.
                        || (point >= 0x1160 && point <= 0x11FF)
                        || (point >= 0xD7B0 && point <= 0xD7FB)
                        // The skin tones of an emoji.
                        || (point >= 0x1F3FB && point <= 0x1F3FF)
                        // The tags that spell the region of a flag.
                        || (point >= 0xE0020 && point <= 0xE007F);
        }
    }

    private static boolean regionalIndicator(int point) {
        return point >= 0x1F1E6 && point <= 0x1F1FF;
    }

    /**
     * How far whole code points go within {@code limit} bytes: for a first character that
     * is by itself longer than a name, a letter under more accents than fit.
     */
    private static int pointsWithin(String name, int limit) {
        int end = 0;
        int bytes = 0;
        while (end < name.length()) {
            int next = end + Character.charCount(name.codePointAt(end));
            bytes += utf8Length(name, end, next);
            if (bytes > limit) break;
            end = next;
        }
        return end;
    }

    /** The first {@code end} units of {@code name}, less a space or a joiner left last. */
    private static String withoutLooseEnd(String name, int end) {
        while (end > 0 && (name.charAt(end - 1) == ' ' || name.charAt(end - 1) == JOINER
                || name.charAt(end - 1) == NON_JOINER)) {
            end--;
        }
        return name.substring(0, end);
    }

    private static int utf8Length(String name, int from, int to) {
        int bytes = 0;
        for (int i = from; i < to; ) {
            int point = name.codePointAt(i);
            i += Character.charCount(point);
            bytes += point < 0x80 ? 1 : point < 0x800 ? 2 : point < 0x10000 ? 3 : 4;
        }
        return bytes;
    }
}
