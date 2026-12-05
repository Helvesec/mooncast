package tv.mooncast.receiver.media;

import java.util.regex.Pattern;

/**
 * The title shown for a video or a sound played from its address: the one the media
 * carries in itself, as a file tagged with its title does and a radio that names what
 * it plays, or none. The address is never shown in its place: it says nothing to the
 * viewer, and it is where a video carries the token that gives access to it. A title
 * that is itself an address, as some files are tagged, is no title either.
 */
final class MediaTitle {
    /** The longest title shown; the screen cuts what does not fit its line anyway. */
    static final int LONGEST = 120;
    private static final Pattern ADDRESS =
            Pattern.compile("(?i)^([a-z][a-z0-9+.-]*://|www\\.)\\S*$");

    private MediaTitle() {}

    /**
     * @param title the title the media gives, or null
     * @param station the name of the station, for a radio that gives one, or null: shown
     *        when the media has no title of its own
     * @return what to show, or null for nothing
     */
    static String of(CharSequence title, CharSequence station) {
        String shown = clean(title);
        return shown != null ? shown : clean(station);
    }

    private static String clean(CharSequence said) {
        if (said == null) return null;
        StringBuilder kept = new StringBuilder();
        boolean gap = false;
        for (int i = 0; i < said.length(); i++) {
            char c = said.charAt(i);
            // A line break or a tab in a tag is a space on a line of the screen.
            if (Character.isWhitespace(c) || Character.isISOControl(c)) {
                gap = kept.length() > 0;
                continue;
            }
            if (gap) kept.append(' ');
            gap = false;
            kept.append(c);
        }
        if (kept.length() == 0 || ADDRESS.matcher(kept).matches()) return null;
        if (kept.length() <= LONGEST) return kept.toString();
        int cut = LONGEST - 1;
        // Never between the two halves of one character.
        if (Character.isHighSurrogate(kept.charAt(cut - 1))) cut--;
        return kept.substring(0, cut).trim() + "\u2026";
    }
}
