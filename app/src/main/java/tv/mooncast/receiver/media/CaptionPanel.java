package tv.mooncast.receiver.media;

import android.view.KeyEvent;
import tv.mooncast.receiver.media.SubtitleStyle.Appearance;
import tv.mooncast.receiver.media.SubtitleStyle.Colour;
import tv.mooncast.receiver.media.SubtitleStyle.Size;

/**
 * Remote navigation of the side panel of the subtitles, the pages of the reference player.
 * Its first page lists the subtitles of the current video as {@link TelevisionTracks#menu}
 * lists them, "Off" first, or one row that says there are none, which cannot be chosen;
 * then "Size" and "Appearance", which open their pages. Size lists the four sizes;
 * Appearance the three looks and the custom one, which opens its own page: the colour of
 * the words, the colour of the plate and its opacity, each a page of its own, and the
 * shadow, turned on and off where it stands.
 *
 * <p>A page opens with the highlight on its row chosen, or on its first. Up and Down move
 * the highlight over the rows that can be chosen; OK applies the highlighted row, and the
 * panel stays open with its mark there; a style chosen is handed over at once
 * ({@link Styles}). Back goes up one page, the highlight back on the row that opened it,
 * and from the first page closes the panel; closing never commits the highlighted row. The
 * keys that play and pause are the video's, the panel open; no other playback key escapes
 * it ({@link TrackMenu#stilled}).
 */
public final class CaptionPanel {
    /** The pages of the panel; each but the first opens from a row of another. */
    public enum Page { SUBTITLES, SIZE, APPEARANCE, CUSTOM, TEXT_COLOUR, BACKGROUND_COLOUR, OPACITY }

    /** The rows of the custom look, in order. */
    public static final int TEXT_ROW = 0;
    public static final int BACKGROUND_ROW = 1;
    public static final int OPACITY_ROW = 2;
    public static final int SHADOW_ROW = 3;

    /** Is handed each style chosen in the panel, as soon as it is. */
    public interface Styles { void chosen(SubtitleStyle style); }

    private TelevisionTracks.Menu entries;
    private SubtitleStyle style = SubtitleStyle.DEFAULT;
    private Page page = Page.SUBTITLES;
    private int cursor;

    public boolean open() { return entries != null; }
    public Page page() { return page; }
    public int cursor() { return cursor; }
    public TelevisionTracks.Menu entries() { return entries; }
    public SubtitleStyle style() { return style; }

    /** True when the panel lists subtitles: "Off" alone says that none is available. */
    public boolean available() { return open() && entries.choices.size() > 1; }

    /** How many rows of the first page the subtitles take: one that says so when none. */
    public int languages() { return available() ? entries.choices.size() : 1; }

    /** The row of the first page that opens the sizes, and the one after it, the looks. */
    public int sizeRow() { return languages(); }
    public int appearanceRow() { return languages() + 1; }

    /** How many rows the page shown has. */
    public int rows() {
        switch (page) {
            case SUBTITLES: return languages() + 2;
            case SIZE: return Size.values().length;
            case APPEARANCE: return Appearance.values().length;
            case CUSTOM: return SHADOW_ROW + 1;
            case OPACITY: return SubtitleStyle.OPACITIES.length;
            default: return Colour.values().length;
        }
    }

    /** False only for the row of the first page that says there are no subtitles. */
    public boolean enabled(int row) {
        return page != Page.SUBTITLES || available() || row >= languages();
    }

    /** Whether a row of the page shown is the one chosen, and marked. */
    public boolean chosen(int row) { return open() && row >= 0 && row == chosen(page); }

    /** The row of {@code of} chosen now, or -1 for none. */
    private int chosen(Page of) {
        switch (of) {
            case SUBTITLES: return available() ? entries.selected : -1;
            case SIZE: return style.size.ordinal();
            case APPEARANCE: return style.appearance.ordinal();
            case CUSTOM: return style.shadow ? SHADOW_ROW : -1;
            case TEXT_COLOUR: return style.text.ordinal();
            case BACKGROUND_COLOUR: return style.background.ordinal();
            default:
                for (int i = 0; i < SubtitleStyle.OPACITIES.length; i++) {
                    if (SubtitleStyle.OPACITIES[i] == style.opacity) return i;
                }
                return -1;
        }
    }

    /** Opened on its first page, the highlight on the subtitles shown. */
    public void open(TelevisionTracks.Menu entries, SubtitleStyle style) {
        this.entries = entries;
        this.style = style;
        page = Page.SUBTITLES;
        cursor = available() ? Math.max(0, entries.selected) : sizeRow();
    }

    /**
     * The subtitles changed while the panel is open, chosen here, by the sender, or for the
     * next video: on the first page the highlight stays on the same subtitles while they are
     * listed, or on the same row after them, and goes to the ones shown otherwise. Another
     * page stays as it is.
     */
    public void refresh(TelevisionTracks.Menu now) {
        if (!open()) return;
        if (page != Page.SUBTITLES) {
            entries = now;
            return;
        }
        int after = cursor - languages();
        String highlighted = after < 0 && available() ? entries.choices.get(cursor).key : null;
        entries = now;
        if (after >= 0) {
            cursor = languages() + after;
            return;
        }
        cursor = available() ? Math.max(0, now.selected) : sizeRow();
        if (highlighted == null || !available()) return;
        for (int i = 0; i < now.choices.size(); i++) {
            if (now.choices.get(i).key.equals(highlighted)) cursor = i;
        }
    }

    public void close() {
        entries = null;
        page = Page.SUBTITLES;
    }

    /** Back: up one page, or closed from the first. False when the panel was not open. */
    public boolean back() {
        if (!open()) return false;
        switch (page) {
            case SUBTITLES: close(); break;
            case SIZE: show(Page.SUBTITLES, sizeRow()); break;
            case APPEARANCE: show(Page.SUBTITLES, appearanceRow()); break;
            case CUSTOM: show(Page.APPEARANCE, Appearance.CUSTOM.ordinal()); break;
            case TEXT_COLOUR: show(Page.CUSTOM, TEXT_ROW); break;
            case BACKGROUND_COLOUR: show(Page.CUSTOM, BACKGROUND_ROW); break;
            default: show(Page.CUSTOM, OPACITY_ROW); break;
        }
        return true;
    }

    public boolean key(int key, TelevisionTracks tracks, Styles styles) {
        if (!open()) return false;
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_UP:
                move(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                move(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                apply(cursor, tracks, styles);
                return true;
            case KeyEvent.KEYCODE_BACK:
                return back();
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                return false;
            default:
                return TrackMenu.stilled(key);
        }
    }

    /** A touch of a row: it takes the highlight and is applied, as OK applies it. */
    public void touched(int row, TelevisionTracks tracks, Styles styles) {
        if (!open() || row < 0 || row >= rows() || !enabled(row)) return;
        cursor = row;
        apply(row, tracks, styles);
    }

    public Overlay hold(Overlay shown) { return open() ? shown.withTrackMenu() : shown; }

    /** The highlight to the next row that can be chosen that way, if any. */
    private void move(int step) {
        for (int row = cursor + step; row >= 0 && row < rows(); row += step) {
            if (enabled(row)) {
                cursor = row;
                return;
            }
        }
    }

    private void apply(int row, TelevisionTracks tracks, Styles styles) {
        if (!enabled(row)) return;
        switch (page) {
            case SUBTITLES:
                if (row == sizeRow()) show(Page.SIZE, -1);
                else if (row == appearanceRow()) show(Page.APPEARANCE, -1);
                else tracks.choose(entries.choices.get(row));
                break;
            case SIZE:
                chose(style.with(Size.values()[row]), styles);
                break;
            case APPEARANCE:
                Appearance look = Appearance.values()[row];
                chose(style.with(look), styles);
                if (look == Appearance.CUSTOM) show(Page.CUSTOM, -1);
                break;
            case CUSTOM:
                if (row == TEXT_ROW) show(Page.TEXT_COLOUR, -1);
                else if (row == BACKGROUND_ROW) show(Page.BACKGROUND_COLOUR, -1);
                else if (row == OPACITY_ROW) show(Page.OPACITY, -1);
                else chose(style.withShadow(!style.shadow), styles);
                break;
            case TEXT_COLOUR:
                chose(style.withText(Colour.values()[row]), styles);
                break;
            case BACKGROUND_COLOUR:
                chose(style.withBackground(Colour.values()[row]), styles);
                break;
            default:
                chose(style.withOpacity(SubtitleStyle.OPACITIES[row]), styles);
                break;
        }
    }

    /**
     * Shows a page, the highlight on {@code row}, or for -1 on its row chosen; the custom
     * page, whose rows open pages, on its first.
     */
    private void show(Page next, int row) {
        page = next;
        int marked = next == Page.CUSTOM ? -1 : chosen(next);
        cursor = row >= 0 ? row : Math.max(0, marked);
    }

    private void chose(SubtitleStyle now, Styles styles) {
        if (now.equals(style)) return;
        style = now;
        styles.chosen(now);
    }
}
