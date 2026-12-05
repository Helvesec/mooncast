package tv.mooncast.receiver.media;

import static org.junit.Assert.*;

import androidx.media3.common.C;
import androidx.media3.common.TrackGroup;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MediaSelection;
import tv.mooncast.receiver.airplay.PlaybackRequest;

/** The actual selection adapters over the qualities, languages and text of the emulator bench. */
public final class Media3TelevisionChoicesTest {
    private final Media3SoundPreferencesTest android = new Media3SoundPreferencesTest();
    private final SenderTracks sender = new SenderTracks();
    private Media3ChoiceFixture player;

    @Before public void prepare() throws Exception {
        android.androidBoundary();
        start("session-a", "020000000001");
        player = new Media3ChoiceFixture(sender);
    }

    @After public void restore() throws Exception { android.restoreAndroidBoundary(); }

    private void start(String session, String device) {
        sender.start(new PlaybackRequest("https://example.test/video.m3u8", 0, 0, 0,
                Map.of()).withSenderSession(session).withSenderDevice(device));
    }

    private TelevisionTracks.Choice choice(TelevisionTracks.Kind kind, int index) {
        return sender.television().menu(kind).choices.get(index);
    }

    private void select(TelevisionTracks.Kind kind, int index) {
        assertTrue(sender.television().choose(choice(kind, index)));
    }

    private void bench() throws Exception {
        String manifest = new String(Files.readAllBytes(
                Path.of("../bench/emulator/track-choices-ladder.m3u8")),
                java.nio.charset.StandardCharsets.UTF_8);
        Matcher size = Pattern.compile("RESOLUTION=\\d+x(\\d+)").matcher(manifest);
        java.util.ArrayList<Integer> heights = new java.util.ArrayList<>();
        while (size.find()) heights.add(Integer.parseInt(size.group(1)));
        assertEquals(List.of(720, 480, 234), heights);
        player.group(C.TRACK_TYPE_VIDEO, null, null,
                heights.stream().mapToInt(Integer::intValue).toArray());
        Matcher rendition = Pattern.compile("TYPE=(AUDIO|SUBTITLES),[^\\n]*NAME=\"([^\"]+)\","
                + "LANGUAGE=\"([^\"]+)\"").matcher(manifest);
        int count = 0;
        while (rendition.find()) {
            player.group(rendition.group(1).equals("AUDIO") ? C.TRACK_TYPE_AUDIO
                    : C.TRACK_TYPE_TEXT, rendition.group(3), rendition.group(2));
            count++;
        }
        assertEquals(4, count);
        player.tracks(1, -1);
    }

    @Test public void benchChoicesOverrideEachTypeWithoutTouchingPlayback() throws Exception {
        bench();
        assertEquals(List.of(0, 720, 480, 234), sender.television()
                .menu(TelevisionTracks.Kind.QUALITY).choices.stream().map(c -> c.height).toList());
        select(TelevisionTracks.Kind.QUALITY, 2);
        select(TelevisionTracks.Kind.AUDIO, 1);
        select(TelevisionTracks.Kind.SUBTITLES, 1);
        assertEquals(List.of(1), player.parameters.overrides.get(player.groups.get(0)).trackIndices);
        assertTrue(player.parameters.overrides.containsKey(player.groups.get(2)));
        assertTrue(player.parameters.overrides.containsKey(player.groups.get(3)));
        assertFalse(player.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
        // A selection acknowledgement must not restore the old sender language.
        player.tracks(2, 3);
        assertTrue(player.parameters.overrides.containsKey(player.groups.get(2)));
        assertEquals(1, sender.television().menu(TelevisionTracks.Kind.AUDIO).selected);
        assertEquals("English", choice(TelevisionTracks.Kind.SUBTITLES, 1)
                .label(Locale.ENGLISH, "Auto", "Off", "Track 1", "Forced"));
        select(TelevisionTracks.Kind.QUALITY, 0);
        assertFalse(player.parameters.overrides.containsKey(player.groups.get(0)));
        assertEquals(0, sender.television().menu(TelevisionTracks.Kind.QUALITY).selected);
        select(TelevisionTracks.Kind.SUBTITLES, 0);
        assertTrue(player.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
        assertEquals("Off", player.hud.get(player.hud.size() - 1)
                .captions(Locale.ENGLISH, "Off", "Forced"));
    }

    @Test public void onlySupportedDistinctHeightsAndReadableTextAreOffered() throws Exception {
        player.group(C.TRACK_TYPE_VIDEO, null, null, 2160, 1080, 1080, 720);
        player.supported.get(0)[0] = C.FORMAT_EXCEEDS_CAPABILITIES;
        player.group(C.TRACK_TYPE_AUDIO, null, null);
        player.tracks(1, -1);
        assertEquals(List.of(0, 1080, 720), sender.television()
                .menu(TelevisionTracks.Kind.QUALITY).choices.stream().map(c -> c.height).toList());
        assertEquals("Track 1", choice(TelevisionTracks.Kind.AUDIO, 0)
                .label(Locale.ENGLISH, "Auto", "Off", "Track 1", "Forced"));
        select(TelevisionTracks.Kind.QUALITY, 1);
        assertEquals(List.of(1, 2), player.parameters.overrides.get(player.groups.get(0)).trackIndices);
    }

    @Test public void localChoicesSurviveAutomaticSenderAndEquivalentNextVideo() throws Exception {
        bench();
        select(TelevisionTracks.Kind.QUALITY, 2);
        select(TelevisionTracks.Kind.AUDIO, 1);
        select(TelevisionTracks.Kind.SUBTITLES, 1);
        TelevisionTracks.Choice old = choice(TelevisionTracks.Kind.AUDIO, 0);
        player.sender(MediaSelection.SOUND, "en", true);
        player.sender(MediaSelection.SUBTITLES, null, true);
        assertTrue(player.parameters.overrides.containsKey(player.groups.get(2)));
        assertTrue(player.parameters.overrides.containsKey(player.groups.get(3)));
        player.close();
        start("another-clip-id", "020000000001");
        player = new Media3ChoiceFixture(sender);
        TrackGroup video = player.group(C.TRACK_TYPE_VIDEO, null, null, 720, 360, 240);
        TrackGroup french = player.group(C.TRACK_TYPE_AUDIO, "fr-FR", "French");
        TrackGroup englishText = player.group(C.TRACK_TYPE_TEXT, "en-US", "English");
        player.tracks(1, -1);
        assertFalse(sender.television().choose(old));
        assertEquals(List.of(1), player.parameters.overrides.get(video).trackIndices);
        assertTrue(player.parameters.overrides.containsKey(french));
        assertTrue(player.parameters.overrides.containsKey(englishText));
        assertEquals(360, sender.television().menu(TelevisionTracks.Kind.QUALITY)
                .choices.get(sender.television().menu(TelevisionTracks.Kind.QUALITY).selected).height);
    }

    @Test public void changedExplicitSenderTakesBackOnlyItsOwnType() throws Exception {
        bench();
        player.sender(MediaSelection.SOUND, "en", true);
        select(TelevisionTracks.Kind.AUDIO, 1);
        select(TelevisionTracks.Kind.QUALITY, 1);
        select(TelevisionTracks.Kind.SUBTITLES, 2);
        player.sender(MediaSelection.SOUND, "fr", false);
        assertFalse(sender.television().owns(TelevisionTracks.Kind.AUDIO));
        assertTrue(player.parameters.overrides.containsKey(player.groups.get(2)));
        assertTrue(player.parameters.overrides.containsKey(player.groups.get(0)));
        assertTrue(player.parameters.overrides.containsKey(player.groups.get(4)));
        select(TelevisionTracks.Kind.AUDIO, 0);
        player.sender(MediaSelection.SUBTITLES, "en", false);
        assertFalse(sender.television().owns(TelevisionTracks.Kind.SUBTITLES));
        assertTrue("an unchanged cumulative audio option is not a new audio request",
                player.parameters.overrides.containsKey(player.groups.get(1)));
    }

    @Test public void sessionEndRestoresAutoAndSenderAndAnotherDeviceStartsFresh() throws Exception {
        bench();
        player.sender(MediaSelection.SOUND, "en", false);
        select(TelevisionTracks.Kind.QUALITY, 1);
        select(TelevisionTracks.Kind.AUDIO, 1);
        select(TelevisionTracks.Kind.SUBTITLES, 2);
        sender.television().endSession();
        assertFalse(player.parameters.overrides.containsKey(player.groups.get(0)));
        assertTrue(player.parameters.overrides.containsKey(player.groups.get(1)));
        assertTrue(player.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
        select(TelevisionTracks.Kind.QUALITY, 2);
        player.close();
        start("session-b", "020000000002");
        player = new Media3ChoiceFixture(sender);
        bench();
        assertEquals(0, sender.television().menu(TelevisionTracks.Kind.QUALITY).selected);
        assertFalse(player.parameters.overrides.containsKey(player.groups.get(0)));
    }

    @Test public void missingLanguageFallsBackForThisVideoButPreferenceReturnsLater() throws Exception {
        bench();
        select(TelevisionTracks.Kind.AUDIO, 1);
        player.close();
        start("clip-2", "020000000001");
        player = new Media3ChoiceFixture(sender);
        player.group(C.TRACK_TYPE_AUDIO, "en", "English");
        player.tracks(0, -1);
        assertFalse(sender.television().owns(TelevisionTracks.Kind.AUDIO));
        player.close();
        start("clip-3", "020000000001");
        player = new Media3ChoiceFixture(sender);
        bench();
        assertTrue(player.parameters.overrides.containsKey(player.groups.get(2)));
    }

    @Test public void choosingQualityNeverReactivatesPicturesInAnAudioOnlyBubble() throws Exception {
        bench();
        player.parameters = player.parameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                .setMaxVideoSize(1920, 1080).build();
        select(TelevisionTracks.Kind.QUALITY, 1);
        assertTrue(player.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO));
        select(TelevisionTracks.Kind.QUALITY, 0);
        assertTrue(player.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO));
        assertEquals(1920, player.parameters.maxVideoWidth);
        assertEquals(1080, player.parameters.maxVideoHeight);
    }

    @Test public void aLostSupportedLanguageRestoresSenderSelectionImmediately() throws Exception {
        bench();
        player.sender(MediaSelection.SOUND, "en", false);
        select(TelevisionTracks.Kind.AUDIO, 1);
        player.supported.get(2)[0] = C.FORMAT_UNSUPPORTED_SUBTYPE;
        player.tracks(1, -1);
        assertFalse(sender.television().owns(TelevisionTracks.Kind.AUDIO));
        // English is now the only supported sound: the sender adapter leaves it automatic.
        assertFalse(player.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_AUDIO));
        assertFalse(player.parameters.overrides.containsKey(player.groups.get(2)));
        player.supported.get(2)[0] = C.FORMAT_HANDLED;
        player.tracks(1, -1);
        assertTrue(player.parameters.overrides.containsKey(player.groups.get(2)));
    }

    @Test public void unknownLanguageIsNotCarriedToAnotherUnrelatedTrack() throws Exception {
        player.group(C.TRACK_TYPE_AUDIO, null, "Producer label");
        player.tracks(0, -1);
        assertEquals("Piste 1", choice(TelevisionTracks.Kind.AUDIO, 0)
                .label(Locale.FRENCH, "Auto", "Désactivés", "Piste 1", "Forcés"));
        select(TelevisionTracks.Kind.AUDIO, 0);
        player.close();
        start("clip-2", "020000000001");
        player = new Media3ChoiceFixture(sender);
        player.group(C.TRACK_TYPE_AUDIO, null, "Another track");
        player.tracks(0, -1);
        assertFalse(sender.television().owns(TelevisionTracks.Kind.AUDIO));
    }

    @Test public void subtitleOffSurvivesReplacementAndAutomaticRequests() throws Exception {
        bench();
        select(TelevisionTracks.Kind.SUBTITLES, 0);
        player.close();
        start("clip-2", "020000000001");
        player = new Media3ChoiceFixture(sender);
        bench();
        player.sender(MediaSelection.SUBTITLES, "fr", true);
        assertTrue(player.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
        player.sender(MediaSelection.SUBTITLES, "fr", false);
        assertTrue(player.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
        player.sender(MediaSelection.SUBTITLES, "en", false);
        assertFalse(player.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
        assertTrue(player.parameters.overrides.containsKey(player.groups.get(3)));
    }

    @Test public void selectedTrackFeedbackNeverBrieflyRestoresTheSenderChoice() throws Exception {
        bench();
        player.sender(MediaSelection.SOUND, "en", true);
        player.sender(MediaSelection.SUBTITLES, null, true);
        select(TelevisionTracks.Kind.AUDIO, 1);
        select(TelevisionTracks.Kind.SUBTITLES, 1);
        player.writes.clear();
        player.hud.clear();
        player.tracks(2, 3);
        assertFalse(player.writes.isEmpty());
        for (androidx.media3.common.TrackSelectionParameters write : player.writes) {
            assertTrue(write.overrides.containsKey(player.groups.get(2)));
            assertTrue(write.overrides.containsKey(player.groups.get(3)));
            assertFalse(write.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
        }
        for (HudTracks shown : player.hud) {
            assertEquals("English", shown.captions(Locale.ENGLISH, "Off", "Forced"));
        }
    }

    @Test public void distinguishableTracksWithinOneGroupRemainSeparateChoices() throws Exception {
        TrackGroup group = player.group(C.TRACK_TYPE_AUDIO, "en", "English", 0, 0);
        tv.mooncast.receiver.AndroidBoundaries.field(group.getFormat(1), "language", "fr");
        tv.mooncast.receiver.AndroidBoundaries.field(group.getFormat(1), "label", "Français");
        player.tracks(0, -1);
        assertEquals(2, sender.television().menu(TelevisionTracks.Kind.AUDIO).choices.size());
        select(TelevisionTracks.Kind.AUDIO, 1);
        assertEquals(List.of(1), player.parameters.overrides.get(group).trackIndices);
    }
    @Test public void reorderedGroupsDoNotMoveLocalPreferenceToAnotherLanguage() throws Exception {
        bench();
        select(TelevisionTracks.Kind.AUDIO, 1);
        TelevisionTracks.Choice stale = choice(TelevisionTracks.Kind.AUDIO, 1);
        java.util.Collections.swap(player.groups, 1, 2);
        java.util.Collections.swap(player.supported, 1, 2);
        player.tracks(1, -1);
        assertTrue(player.parameters.overrides.containsKey(player.groups.get(1)));
        assertFalse(sender.television().choose(stale));
    }

    @Test public void explicitInitialChoiceBeforePlayerBirthTakesBackLocalPreference()
            throws Exception {
        bench();
        select(TelevisionTracks.Kind.AUDIO, 1);
        select(TelevisionTracks.Kind.SUBTITLES, 2);
        player.close();
        MediaSelection initial = new MediaSelection(List.of(new MediaSelection.Group(
                MediaSelection.SOUND, false, MediaSelection.Option.of("en", null))));
        PlaybackRequest request = new PlaybackRequest("https://example.test/next.m3u8",
                0, 0, 0, Map.of()).withSenderSession("next").withSenderDevice("020000000001");
        sender.start(request);
        sender.requested(initial);
        sender.say(initial);
        player = new Media3ChoiceFixture(sender);
        bench();
        assertFalse(sender.television().owns(TelevisionTracks.Kind.AUDIO));
        assertTrue(player.parameters.overrides.containsKey(player.groups.get(1)));
        assertTrue(player.parameters.overrides.containsKey(player.groups.get(4)));
    }

    @Test public void replayedCumulativeSenderChoiceDoesNotReplaceTheTelevisionChoice()
            throws Exception {
        bench();
        MediaSelection earlier = new MediaSelection(List.of(new MediaSelection.Group(
                MediaSelection.SOUND, false, MediaSelection.Option.of("en", null))));
        sender.requested(earlier);
        sender.say(earlier);
        select(TelevisionTracks.Kind.AUDIO, 1);
        select(TelevisionTracks.Kind.QUALITY, 2);
        player.close();
        PlaybackRequest request = new PlaybackRequest("https://example.test/same.m3u8",
                0, 0, 0, Map.of()).withSenderSession("replay").withSenderDevice("020000000001");
        tv.mooncast.receiver.AndroidBoundaries.field(request, "selection", earlier);
        sender.start(request);
        sender.say(request.selection);
        player = new Media3ChoiceFixture(sender);
        bench();
        assertTrue(sender.television().owns(TelevisionTracks.Kind.AUDIO));
        assertTrue(player.parameters.overrides.containsKey(player.groups.get(2)));
        assertEquals(List.of(1), player.parameters.overrides.get(player.groups.get(0)).trackIndices);
    }

    @Test public void actualPlayerOwnsTheAdaptersInTheirCallbackOrder() throws Exception {
        String source = new String(Files.readAllBytes(Path.of(
                "src/main/java/tv/mooncast/receiver/media/Media3Player.java")),
                java.nio.charset.StandardCharsets.UTF_8);
        int captions = source.indexOf("captions = new Media3Captions(");
        int audio = source.indexOf("sound = new Media3Sound(");
        int local = source.indexOf("television = new Media3Choices(player, chosen, tracks, board);");
        assertTrue(captions >= 0 && audio > captions && local > audio);
        int release = source.indexOf("television.release();");
        assertTrue(release > source.indexOf("sound.release();"));
        assertTrue(release < source.indexOf("player.release();"));
    }

    @Test public void closedChannelOnlyEndsTheCurrentMediaSessionChoices() throws Exception {
        bench();
        select(TelevisionTracks.Kind.QUALITY, 2);
        select(TelevisionTracks.Kind.AUDIO, 1);
        player.close();
        start("current-clip", "020000000001");
        player = new Media3ChoiceFixture(sender);
        bench();
        sender.ended("session-a");
        assertTrue(sender.television().owns(TelevisionTracks.Kind.AUDIO));
        assertTrue(player.parameters.overrides.containsKey(player.groups.get(0)));
        sender.ended("current-clip");
        assertFalse(sender.television().owns(TelevisionTracks.Kind.AUDIO));
        assertFalse(player.parameters.overrides.containsKey(player.groups.get(0)));
    }

}
