package tv.mooncast.receiver.media;

import static org.junit.Assert.*;

import androidx.media3.common.C;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MediaSelection;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.YoutubeRoutineSelections;

/** The phone's routine restatements and actual audio changes through the Media3 adapters. */
public final class YoutubeRoutineChoicesTest {
    private final Media3SoundPreferencesTest android = new Media3SoundPreferencesTest();
    private final SenderTracks sender = new SenderTracks();
    private Media3ChoiceFixture player;
    private MediaSelection cumulative = MediaSelection.NONE;

    @Before public void prepare() throws Exception { android.androidBoundary(); video("one"); }
    @After public void restore() throws Exception { android.restoreAndroidBoundary(); }

    private void video(String clip) throws Exception {
        if (player != null) player.close();
        sender.start(new PlaybackRequest("https://example.test/video.m3u8", 0, 0, 0, Map.of())
                .withSenderSession(clip).withSenderDevice("020000000001"));
        cumulative = MediaSelection.NONE;
        player = new Media3ChoiceFixture(sender);
        player.group(C.TRACK_TYPE_AUDIO, "en", "English");
        player.group(C.TRACK_TYPE_AUDIO, "fr", "Français");
        player.group(C.TRACK_TYPE_TEXT, "en", "English");
        player.group(C.TRACK_TYPE_TEXT, "fr", "Français");
        player.tracks(0, -1);
    }

    private void said(MediaSelection raw) {
        sender.requested(raw);
        cumulative = cumulative.then(raw);
        sender.say(cumulative);
    }

    private void choose(TelevisionTracks.Kind kind, int index) {
        assertTrue(sender.television().choose(sender.television().menu(kind).choices.get(index)));
    }

    private void keptFrenchChoices() {
        assertTrue(sender.television().owns(TelevisionTracks.Kind.AUDIO));
        assertTrue(sender.television().owns(TelevisionTracks.Kind.SUBTITLES));
        assertTrue(player.parameters.overrides.containsKey(player.groups.get(1)));
        assertTrue(player.parameters.overrides.containsKey(player.groups.get(3)));
        assertFalse(player.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
    }

    @Test public void routineSelectionsKeepTelevisionChoicesAcrossTheRecordedReplacements()
            throws Exception {
        // 08:48:25.037, then 08:48:30.130: initial automatic choices and a bare sbtl group.
        said(YoutubeRoutineSelections.handover());
        said(YoutubeRoutineSelections.restated());
        choose(TelevisionTracks.Kind.AUDIO, 1);
        choose(TelevisionTracks.Kind.SUBTITLES, 2);
        // 08:48:37.969, then 08:48:41.950: the same order on the replacement video.
        video("two");
        said(YoutubeRoutineSelections.handover());
        keptFrenchChoices();
        said(YoutubeRoutineSelections.restated());
        keptFrenchChoices();
        // 08:51:27.763, then 08:51:30.834: an automatic option restated without its flag.
        video("three");
        said(YoutubeRoutineSelections.englishHandover());
        keptFrenchChoices();
        said(YoutubeRoutineSelections.englishRestated());
        keptFrenchChoices();
    }

    @Test public void eachRealViewerAudioChangeWinsWithoutTakingBackTheSubtitles() {
        said(YoutubeRoutineSelections.englishHandover());
        choose(TelevisionTracks.Kind.SUBTITLES, 2);
        // Four successive language changes, 08:50:33.896, :39.364, :47.249, 08:51:00.202.
        for (boolean french : new boolean[] {true, false, true, false}) {
            choose(TelevisionTracks.Kind.AUDIO, french ? 0 : 1);
            said(YoutubeRoutineSelections.viewerSound(french));
            assertFalse(sender.television().owns(TelevisionTracks.Kind.AUDIO));
            assertTrue(player.parameters.overrides.containsKey(player.groups.get(french ? 1 : 0)));
            assertTrue(player.parameters.overrides.containsKey(player.groups.get(3)));
        }
    }

    @Test public void emptyGroupsDoNotForgetTheLastNamedOption() {
        said(YoutubeRoutineSelections.englishHandover());
        choose(TelevisionTracks.Kind.AUDIO, 1);
        said(new MediaSelection(List.of(new MediaSelection.Group(MediaSelection.SOUND,
                false, null))));
        said(YoutubeRoutineSelections.englishRestated());
        assertTrue(sender.television().owns(TelevisionTracks.Kind.AUDIO));
    }

    @Test public void endingTheSessionForgetsTheLastNamedOption() {
        said(YoutubeRoutineSelections.englishHandover());
        sender.television().endSession();
        choose(TelevisionTracks.Kind.AUDIO, 1);
        said(YoutubeRoutineSelections.englishRestated());
        assertFalse(sender.television().owns(TelevisionTracks.Kind.AUDIO));
    }
}
