package tv.mooncast.receiver;

import android.content.res.Resources;
import android.view.View;
import android.widget.TextView;
import java.util.Locale;
import tv.mooncast.receiver.hud.FocusFrame;
import tv.mooncast.receiver.media.HudFocus;
import tv.mooncast.receiver.media.HudTracks;
import tv.mooncast.receiver.media.TelevisionTracks;
import tv.mooncast.receiver.media.VideoSpeeds;

/** Choices beneath the playback bar, in a row or a measured stack. */
final class HudChoiceRows {
    private final Resources resources;
    private final FocusFrame[] rows = new FocusFrame[3];
    private final TextView[] words = new TextView[3];
    private final FocusFrame speed;
    private final TextView speedWords;
    private float shownSpeed;
    private final Runnable changed = this::refresh;
    private TelevisionTracks tracks;
    private HudTracks playing = HudTracks.UNKNOWN;

    HudChoiceRows(View root) {
        resources = root.getResources();
        speed = root.findViewById(R.id.media_hud_speed);
        speedWords = root.findViewById(R.id.media_hud_speed_words);
        speed.focusedGround(resources.getColor(R.color.hud_focus_ground, null));
        int[] ids = {R.id.media_hud_quality, R.id.media_hud_sound, R.id.media_hud_captions};
        int[] labels = {R.id.media_hud_quality_words, R.id.media_hud_sound_words,
                R.id.media_hud_captions_words};
        for (int i = 0; i < rows.length; i++) {
            rows[i] = root.findViewById(ids[i]);
            words[i] = root.findViewById(labels[i]);
            rows[i].focusedGround(resources.getColor(R.color.hud_focus_ground, null));
        }
        refresh();
    }

    void attach(TelevisionTracks next) {
        if (tracks != null) tracks.unwatch(changed);
        tracks = next;
        if (tracks != null) tracks.watch(changed);
        refresh();
    }

    void playing(HudTracks playing) { this.playing = playing; refresh(); }

    void speed(float rate) {
        if (shownSpeed == rate) return;
        shownSpeed = rate;
        speed.setVisibility(rate > 0 ? View.VISIBLE : View.GONE);
        if (rate > 0) speedWords.setText(resources.getString(
                R.string.hud_speed, speedLabel(resources, rate)));
    }

    void focus(HudFocus.Control focused) {
        rows[0].focused(focused == HudFocus.Control.QUALITY);
        rows[1].focused(focused == HudFocus.Control.AUDIO);
        rows[2].focused(focused == HudFocus.Control.SUBTITLES);
        speed.focused(focused == HudFocus.Control.SPEED);
    }

    private void refresh() {
        Locale locale = Locale.forLanguageTag(resources.getString(R.string.hud_words_language));
        String off = resources.getString(R.string.hud_captions_off);
        String[] selected = {null, playing.sound(locale), playing.captions(locale, off,
                resources.getString(R.string.hud_captions_forced))};
        int i = 0;
        for (TelevisionTracks.Kind kind : TelevisionTracks.Kind.values()) {
            if (tracks != null) {
                selected[i] = null;
                if (tracks.catalogKnown(kind)) {
                    TelevisionTracks.Menu menu = tracks.menu(kind);
                    if (kind == TelevisionTracks.Kind.AUDIO && !tracks.hasChoices(kind)) {
                        selected[i] = resources.getString(R.string.hud_auto);
                    } else if (menu.selected >= 0) selected[i] = label(resources,
                            menu.choices.get(menu.selected),
                            kind == TelevisionTracks.Kind.SUBTITLES
                                    ? menu.selected : menu.selected + 1);
                }
            }
            i++;
        }
        words(0, selected[0] == null ? ""
                : resources.getString(R.string.hud_quality) + " · " + selected[0]);
        words(1, selected[1] == null ? ""
                : resources.getString(R.string.hud_sound, selected[1]));
        words(2, selected[2] == null ? ""
                : resources.getString(R.string.hud_captions, selected[2]));
    }

    private void words(int row, String value) {
        if (!value.contentEquals(words[row].getText())) words[row].setText(value);
    }

    static String label(Resources resources, TelevisionTracks.Choice choice, int number) {
        return choice.label(Locale.forLanguageTag(resources.getString(R.string.hud_words_language)),
                resources.getString(R.string.hud_auto),
                resources.getString(R.string.hud_captions_off),
                resources.getString(R.string.hud_numbered_track, number),
                resources.getString(R.string.hud_captions_forced));
    }

    static String speedLabel(Resources resources, float rate) {
        return VideoSpeeds.label(rate,
                Locale.forLanguageTag(resources.getString(R.string.hud_words_language)),
                resources.getString(R.string.hud_speed_normal));
    }
}
