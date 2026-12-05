package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;

import java.util.Locale;
import org.junit.Test;

/**
 * The player's sound and subtitle labels used by the HUD choices: the sound that plays,
 * the language of the subtitles shown or that none is, as far as the player knows them;
 * nothing where it does not.
 */
public class HudTracksTest {
    private static final Locale FR = Locale.FRENCH;
    private static final String OFF = "Désactivés";
    private static final String FORCED = "Forcés";

    @Test public void beforeThePlayerToldItsTracksNothingIsSaid() {
        assertNull(HudTracks.UNKNOWN.sound(FR));
        assertNull(HudTracks.UNKNOWN.captions(FR, OFF, FORCED));
    }

    @Test public void theSoundThatPlaysIsNamed() {
        HudTracks played = HudTracks.UNKNOWN.withSound(new SoundTrack("fr", "Français", true));
        assertEquals("Français", played.sound(FR));
        assertEquals("French", played.sound(Locale.ENGLISH));
        assertNull("nothing is known yet of the subtitles", played.captions(FR, OFF, FORCED));
    }

    @Test public void aSoundThatSaysNothingOfItselfIsNotNamed() {
        assertNull(HudTracks.UNKNOWN.withSound(new SoundTrack("und", null, true)).sound(FR));
        assertNull(HudTracks.UNKNOWN.withSound(null).sound(FR));
    }

    @Test public void theSubtitlesShownAreNamedAndNoneShownAreOff() {
        HudTracks shown = HudTracks.UNKNOWN.withCaptions(caption("fr", "Français (SDH)"));
        assertEquals("Français (SDH)", shown.captions(FR, OFF, FORCED));
        assertEquals(OFF, shown.withoutCaptions().captions(FR, OFF, FORCED));
        assertNull("nothing is known yet of the sound", shown.sound(FR));
    }

    /**
     * Subtitles marked forced, read with no subtitles asked for, are not the whole of what is
     * said: they are named as the reference layout names them, "Français · Forcés", and not
     * as full subtitles of that language.
     */
    @Test public void subtitlesShownThatAreOnlyTheForcedOnesSaySo() {
        HudTracks forced = HudTracks.UNKNOWN.withCaptions(
                new CaptionTrack("fr", null, true, false, false, false, true));
        assertEquals("Français · Forcés", forced.captions(FR, OFF, FORCED));
        assertEquals("French · Forced", forced.captions(Locale.ENGLISH, "Off", "Forced"));
        assertNotEquals(forced, HudTracks.UNKNOWN.withCaptions(caption("fr", null)));
        assertEquals("full subtitles shown after the forced ones are not said forced",
                "Français", forced.withCaptions(caption("fr", null)).captions(FR, OFF, FORCED));
        assertEquals(OFF, forced.withoutCaptions().captions(FR, OFF, FORCED));
        assertNull("forced subtitles that say nothing of themselves are not named",
                HudTracks.UNKNOWN.withCaptions(new CaptionTrack(null, null, true, false, false,
                        false, true)).captions(FR, OFF, FORCED));
    }

    /**
     * Only a name already saying forced suppresses the qualifier, in either app language.
     */
    @Test public void forcedSubtitlesNamedByTheStreamAreNotSaidForcedTwice() {
        assertEquals("Français (forcés)", forced("fr", "Français (forcés)").captions(FR, OFF,
                FORCED));
        assertEquals("English (Forced)", forced("en", "English (Forced)")
                .captions(Locale.ENGLISH, "Off", "Forced"));
        assertEquals("a name without a language is said as it is", "Forcés",
                forced(null, "Forcés").captions(FR, OFF, FORCED));
        assertEquals("Français · Forcés", forced("fr", "French").captions(FR, OFF, FORCED));
        assertEquals("Français · Forcés", forced("fr", " français ").captions(FR, OFF, FORCED));
    }

    @Test public void detailedNamesStillDistinguishForcedSubtitles() {
        assertEquals("Français (SDH) · Forcés", forced("fr", "Français (SDH)")
                .captions(FR, OFF, FORCED));
        assertEquals("English - original · Forced", forced("en", "English - original")
                .captions(Locale.ENGLISH, "Off", "Forced"));
        assertEquals("CC1 · Forcés", forced(null, "CC1").captions(FR, OFF, FORCED));
        assertEquals("French (FORCED)", forced("fr", "Français (FORCED)")
                .captions(Locale.ENGLISH, "Off", "Forced"));
    }

    private static HudTracks forced(String language, String name) {
        return HudTracks.UNKNOWN.withCaptions(
                new CaptionTrack(language, name, true, false, false, false, true));
    }

    @Test public void subtitlesShownThatSayNothingOfThemselvesAreNotNamed() {
        assertNull(HudTracks.UNKNOWN.withCaptions(caption(null, null)).captions(FR, OFF, FORCED));
    }

    @Test public void twoThatSayTheSameAreEqualSoThatTheScreenIsToldOfAChangeOnly() {
        HudTracks one = HudTracks.UNKNOWN.withSound(new SoundTrack("en", "English", true))
                .withCaptions(caption("fr", "Français"));
        HudTracks same = HudTracks.UNKNOWN.withCaptions(caption("fr", "Français"))
                .withSound(new SoundTrack("en", "English", false));
        assertEquals(one, same);
        assertEquals(one.hashCode(), same.hashCode());
        assertNotEquals(one, one.withoutCaptions());
        assertNotEquals(one, one.withSound(new SoundTrack("fr", "Français", true)));
        assertNotEquals(HudTracks.UNKNOWN, HudTracks.UNKNOWN.withoutCaptions());
    }

    private static CaptionTrack caption(String language, String name) {
        return new CaptionTrack(language, name, false, false, false, false, true);
    }
}
