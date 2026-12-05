package tv.mooncast.receiver.media;

import static org.junit.Assert.*;

import androidx.media3.common.C;
import androidx.media3.common.TrackGroup;
import java.util.Locale;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;
import tv.mooncast.receiver.airplay.PlaybackRequest;

public final class Media3ForcedChoicesTest {
    private final Media3SoundPreferencesTest android = new Media3SoundPreferencesTest();
    private final SenderTracks sender = new SenderTracks();
    private Media3ChoiceFixture player;

    @Before public void prepare() throws Exception { android.androidBoundary(); next("one"); }
    @After public void restore() throws Exception { android.restoreAndroidBoundary(); }

    private void next(String clip) throws Exception {
        if (player != null) player.close();
        sender.start(new PlaybackRequest("https://example.test/video.m3u8", 0, 0, 0, Map.of())
                .withSenderSession(clip).withSenderDevice("020000000001"));
        player = new Media3ChoiceFixture(sender);
    }

    private TrackGroup text(String language, String label, boolean forced) throws Exception {
        TrackGroup group = player.group(C.TRACK_TYPE_TEXT, language, label);
        if (forced) AndroidBoundaries.field(group.getFormat(0), "selectionFlags",
                C.SELECTION_FLAG_FORCED);
        return group;
    }

    private TelevisionTracks.Choice choice(int at) {
        return sender.television().menu(TelevisionTracks.Kind.SUBTITLES).choices.get(at);
    }

    private void choose(int at) { assertTrue(sender.television().choose(choice(at))); }

    @Test public void forcedAndFullTracksHaveDifferentLabelsInBothLanguages() throws Exception {
        text("fr", "Français", true);
        text("fr", "Français", false);
        player.tracks(-1, 0);
        assertTrue(choice(1).forced);
        assertFalse(choice(2).forced);
        assertEquals("Français · Forcés", choice(1)
                .label(Locale.FRENCH, "Auto", "Désactivés", "Piste 1", "Forcés"));
        assertEquals("French · Forced", choice(1)
                .label(Locale.ENGLISH, "Auto", "Off", "Track 1", "Forced"));
        assertEquals("French", choice(2)
                .label(Locale.ENGLISH, "Auto", "Off", "Track 2", "Forced"));
        assertEquals(1, sender.television().menu(TelevisionTracks.Kind.SUBTITLES).selected);
        choose(1);
        assertEquals("French · Forced", player.hud.get(player.hud.size() - 1)
                .captions(Locale.ENGLISH, "Off", "Forced"));
    }

    @Test public void anUnknownLanguageKeepsForcedTracksDistinctFromFullOnes() throws Exception {
        for (String language : new String[] {null, "und"}) {
            next("unknown-" + language);
            text(language, null, false);
            text(language, null, true);
            player.tracks(-1, 1);
            assertEquals("Piste 1", choice(1)
                    .label(Locale.FRENCH, "Auto", "Désactivés", "Piste 1", "Forcés"));
            assertEquals("Piste 2 · Forcés", choice(2)
                    .label(Locale.FRENCH, "Auto", "Désactivés", "Piste 2", "Forcés"));
            assertEquals("Track 2 · Forced", choice(2)
                    .label(Locale.ENGLISH, "Auto", "Off", "Track 2", "Forced"));
        }
    }

    @Test public void onlyAnExistingForcedQualifierSuppressesTheSuffix()
            throws Exception {
        text("fr", "Français (forcés)", true);
        text("fr", "Français (SDH)", true);
        player.tracks(-1, 0);
        assertEquals("Français (forcés)", choice(1)
                .label(Locale.FRENCH, "Auto", "Désactivés", "Piste 1", "Forcés"));
        assertEquals("French (forcés)", choice(1)
                .label(Locale.ENGLISH, "Auto", "Off", "Track 1", "Forced"));
        assertEquals("Français (SDH) · Forcés", choice(2)
                .label(Locale.FRENCH, "Auto", "Désactivés", "Piste 2", "Forcés"));
        choose(1);
        assertEquals("French (forcés)", player.hud.get(player.hud.size() - 1)
                .captions(Locale.ENGLISH, "Off", "Forced"));
        choose(2);
        assertEquals("French (SDH) · Forced", player.hud.get(player.hud.size() - 1)
                .captions(Locale.ENGLISH, "Off", "Forced"));
    }

    @Test public void carriedFullTrackNeverBecomesAForcedTrackListedFirst() throws Exception {
        text("fr", null, false);
        player.tracks(-1, 0);
        choose(1);
        next("two");
        text("fr-FR", "Français", true);
        TrackGroup full = text("fr-FR", "Français (SDH)", false);
        player.tracks(-1, 0);
        assertFalse(sender.television().resolved(TelevisionTracks.Kind.SUBTITLES).forced);
        assertTrue(player.parameters.overrides.containsKey(full));
    }

    @Test public void exactTrackKeysCannotCarryFullSubtitlesOntoForcedOnes() throws Exception {
        text("fr", null, false);
        player.tracks(-1, 0);
        choose(1);
        TelevisionTracks.Choice previous = choice(1);
        AndroidBoundaries.field(player.groups.get(0).getFormat(0), "selectionFlags",
                C.SELECTION_FLAG_FORCED);
        TrackGroup full = text("fr", null, false);
        player.tracks(-1, 0);
        assertFalse(sender.television().choose(previous));
        assertFalse(sender.television().resolved(TelevisionTracks.Kind.SUBTITLES).forced);
        assertTrue(player.parameters.overrides.containsKey(full));
    }

    @Test public void deliberateForcedChoiceKeepsItsSubtypeOnAnotherVideo() throws Exception {
        text("fr", "Français", true);
        text("fr", "Français", false);
        player.tracks(-1, 0);
        choose(1);
        next("two");
        text("fr", "Français", false);
        TrackGroup forced = text("fr", "Français", true);
        player.tracks(-1, 0);
        assertTrue(sender.television().resolved(TelevisionTracks.Kind.SUBTITLES).forced);
        assertTrue(player.parameters.overrides.containsKey(forced));
    }
}
