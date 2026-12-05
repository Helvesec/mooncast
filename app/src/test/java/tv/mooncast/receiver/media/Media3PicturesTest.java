package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.exoplayer.ExoPlayer;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** The real media3 adapter stops only picture selection and keeps the clip's identity. */
public class Media3PicturesTest {
    private static final class Fixture {
        final List<String> reports = new ArrayList<>();
        final List<PlayerNews> news = new ArrayList<>();
        final List<TrackSelectionParameters> changes = new ArrayList<>();
        final Format video = new Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264)
                .setWidth(1280).setHeight(720).build();
        final Format audio = new Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build();
        TrackSelectionParameters parameters = new TrackSelectionParameters.Builder()
                .setMaxAudioBitrate(192_000)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build();
        Tracks tracks = Tracks.EMPTY;
        Format selectedVideo;
        final Media3Player target;
        final Class<?> memoryType;
        final Object memory;

        Fixture(Class<?> memoryType, Object memory) throws Exception {
            this.memoryType = memoryType;
            this.memory = memory;
            PlatformPlayer.Reports heard = (PlatformPlayer.Reports) Proxy.newProxyInstance(
                    PlatformPlayer.Reports.class.getClassLoader(),
                    new Class<?>[] {PlatformPlayer.Reports.class}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "onVideoTrack": reports.add("video"); break;
                            case "onLoaded": reports.add("loaded " + args[1] + "x" + args[2]); break;
                            case "onNews": news.add((PlayerNews) args[0]); break;
                            default: throw new AssertionError("unexpected report " + method.getName());
                        }
                        return null;
                    });
            ExoPlayer engine = (ExoPlayer) Proxy.newProxyInstance(ExoPlayer.class.getClassLoader(),
                    new Class<?>[] {ExoPlayer.class}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "getTrackSelectionParameters": return parameters;
                            case "setTrackSelectionParameters":
                                parameters = (TrackSelectionParameters) args[0];
                                changes.add(parameters);
                                return null;
                            case "getCurrentTracks": return tracks;
                            case "getVideoFormat": return selectedVideo;
                            case "getDuration": return 45_000L;
                            case "getCurrentPosition": return 0L;
                            case "isCurrentMediaItemDynamic": return false;
                            case "getCurrentTimeline": return Timeline.EMPTY;
                            default:
                                // A picture change must not pause, seek, reload or release sound.
                                throw new AssertionError("unexpected engine call " + method.getName());
                        }
                    });
            // Skip the Android engine constructor only: callbacks below execute the real adapter.
            target = (Media3Player) memoryType.getMethod("allocateInstance", Class.class)
                    .invoke(memory, Media3Player.class);
            StreamClock clock = new StreamClock();
            Media3Stream stream = new Media3Stream(engine, heard);
            set(target, "player", engine);
            set(target, "reports", heard);
            set(target, "course", new PlayerCourse(heard));
            set(target, "clock", clock);
            set(target, "stream", stream);
            set(target, "reload", new StreamReload(clock, stream));
            set(target, "pictures", new Media3Pictures());
            set(target, "qualities", new ArrayList<PictureSizes.Quality>());
        }

        void tracks(boolean videoSelected, int videoSupport, boolean audioSelected) throws Exception {
            tracks = new Tracks(List.of(group("video", video, videoSupport, videoSelected),
                    group("audio", audio, audioSelected ? C.FORMAT_HANDLED
                            : C.FORMAT_UNSUPPORTED_TYPE, audioSelected)));
            selectedVideo = videoSelected ? video : null;
            target.onTracksChanged(tracks);
        }

        private Tracks.Group group(String id, Format format, int support, boolean selected)
                throws Exception {
            // TrackGroup's constructor needs Android TextUtils. Populate its immutable data
            // instead; getFormat, type and all Tracks selection/support queries remain real.
            TrackGroup group = (TrackGroup) memoryType.getMethod("allocateInstance", Class.class)
                    .invoke(memory, TrackGroup.class);
            set(group, "length", 1);
            set(group, "id", id);
            set(group, "type", format == video ? C.TRACK_TYPE_VIDEO : C.TRACK_TYPE_AUDIO);
            set(group, "formats", new Format[] {format});
            return new Tracks.Group(group, false, new int[] {support},
                    new boolean[] {selected});
        }

        static Fixture create() throws Exception {
            return withAndroidDevice(Fixture::new);
        }
    }

    @Test public void hearingTheClipAloneDisablesOnlyVideoAndRestoresItOnReturn() throws Exception {
        Fixture f = Fixture.create();
        f.target.setPicturesNeeded(false);
        f.target.setPicturesNeeded(false);
        assertTrue(f.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO));
        assertFalse(f.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_AUDIO));
        assertTrue(f.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
        assertEquals(192_000, f.parameters.maxAudioBitrate);
        f.target.setPicturesNeeded(true);
        f.target.setPicturesNeeded(true);
        assertFalse(f.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO));
        assertFalse(f.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_AUDIO));
        assertTrue(f.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
        assertEquals(192_000, f.parameters.maxAudioBitrate);
        assertEquals("the actual media3 parameters were changed both ways", 2, f.changes.size());
    }

    @Test public void aClipHeardBeforePreparationIsStillAVideoWhenReady() throws Exception {
        Fixture f = Fixture.create();
        f.target.setPicturesNeeded(false);
        f.tracks(false, C.FORMAT_HANDLED, true);
        f.target.onPlaybackStateChanged(Player.STATE_READY);
        assertFalse("intentional omission is not an unsupported format",
                f.news.contains(PlayerNews.NO_PICTURE));
        assertTrue("video identity is reported before readiness",
                f.reports.indexOf("video") >= 0
                        && f.reports.indexOf("video") < f.reports.indexOf("loaded 0x0"));
    }

    @Test public void anUnselectedSupportedCallbackAfterReturnIsNotAFailure() throws Exception {
        Fixture f = Fixture.create();
        f.target.setPicturesNeeded(false);
        f.tracks(false, C.FORMAT_HANDLED, true);
        f.target.setPicturesNeeded(true);
        // Track selection runs asynchronously; the previous deselection can still be reported.
        f.tracks(false, C.FORMAT_HANDLED, true);
        assertFalse(f.news.contains(PlayerNews.NO_PICTURE));
        f.tracks(true, C.FORMAT_HANDLED, true);
        assertFalse(f.news.contains(PlayerNews.NO_PICTURE));
        f.tracks(false, C.FORMAT_UNSUPPORTED_TYPE, true);
        assertEquals("an unsupported video still reports its failure after a deliberate omission",
                List.of(PlayerNews.NO_PICTURE), f.news);
    }

    @Test public void anUnsupportedVideoAtReturnDoesNotWaitForAnImpossibleSelection()
            throws Exception {
        Fixture f = Fixture.create();
        f.target.setPicturesNeeded(false);
        f.tracks(false, C.FORMAT_HANDLED, true);
        f.target.setPicturesNeeded(true);
        f.tracks(false, C.FORMAT_UNSUPPORTED_TYPE, true);
        assertEquals(List.of(PlayerNews.NO_PICTURE), f.news);
    }

    @Test public void aQuickReturnToleratesSelectedThenUnselectedReportsStillInFlight()
            throws Exception {
        Fixture f = Fixture.create();
        f.tracks(true, C.FORMAT_HANDLED, true);
        f.target.setPicturesNeeded(false);
        f.target.setPicturesNeeded(true);
        // The prior selection can still be queued before the disable's deselection.
        f.tracks(true, C.FORMAT_HANDLED, true);
        f.tracks(false, C.FORMAT_HANDLED, true);
        assertFalse("a prior selected callback does not acknowledge the new selection",
                f.news.contains(PlayerNews.NO_PICTURE));
        f.tracks(true, C.FORMAT_HANDLED, true);
        assertTrue(f.news.isEmpty());
    }

    @Test public void hearingAloneNeverHidesAnUnsupportedSound() throws Exception {
        Fixture f = Fixture.create();
        f.target.setPicturesNeeded(false);
        f.tracks(false, C.FORMAT_HANDLED, false);
        assertEquals(List.of(PlayerNews.NO_SOUND), f.news);
    }

    @Test public void aPlayableVideoBeyondAdvertisedCapabilitiesCanReturn() throws Exception {
        Fixture f = Fixture.create();
        f.tracks(true, C.FORMAT_EXCEEDS_CAPABILITIES, true);
        f.target.setPicturesNeeded(false);
        f.target.setPicturesNeeded(true);
        f.tracks(false, C.FORMAT_EXCEEDS_CAPABILITIES, true);
        assertTrue("a delayed deselection does not make the playable video unsupported",
                f.news.isEmpty());
        f.tracks(true, C.FORMAT_EXCEEDS_CAPABILITIES, true);
        assertTrue(f.news.isEmpty());
    }

    @Test public void anOrdinaryUnsupportedVideoStillReportsItsFailure() throws Exception {
        Fixture f = Fixture.create();
        f.tracks(false, C.FORMAT_UNSUPPORTED_TYPE, true);
        assertEquals(List.of(PlayerNews.NO_PICTURE), f.news);
    }

    @Test public void withoutDeliberateOmissionASupportedUnselectedVideoStillReportsFailure()
            throws Exception {
        Fixture f = Fixture.create();
        f.tracks(false, C.FORMAT_HANDLED, true);
        assertEquals(List.of(PlayerNews.NO_PICTURE), f.news);
    }

    @Test public void anAudioOnlyAddressNeverAcquiresVideoIdentity() throws Exception {
        Fixture f = Fixture.create();
        f.tracks = new Tracks(List.of(f.group("audio", f.audio, C.FORMAT_HANDLED, true)));
        f.target.onTracksChanged(f.tracks);
        f.target.onPlaybackStateChanged(Player.STATE_READY);
        assertEquals(List.of("loaded 0x0"), f.reports);
        assertTrue(f.news.isEmpty());
    }

    private interface AndroidAction<T> {
        T run(Class<?> memoryType, Object memory) throws Exception;
    }

    private static <T> T withAndroidDevice(AndroidAction<T> action) throws Exception {
        Class<?> memoryType = Class.forName("sun.misc.Unsafe");
        Field singleton = memoryType.getDeclaredField("theUnsafe");
        singleton.setAccessible(true);
        Object memory = singleton.get(null);
        List<Field> changed = new ArrayList<>();
        try {
            // media3 initializes from Android device strings, absent in the JVM stubs.
            for (Field field : android.os.Build.class.getFields()) {
                if (field.getType() == String.class && Modifier.isStatic(field.getModifiers())
                        && field.get(null) == null) {
                    writeStatic(memoryType, memory, field, "test-device");
                    changed.add(field);
                }
            }
            return action.run(memoryType, memory);
        } finally {
            for (Field field : changed) writeStatic(memoryType, memory, field, null);
        }
    }

    private static void writeStatic(Class<?> memoryType, Object memory, Field field, Object value)
            throws Exception {
        Object base = memoryType.getMethod("staticFieldBase", Field.class).invoke(memory, field);
        long offset = (Long) memoryType.getMethod("staticFieldOffset", Field.class).invoke(memory, field);
        memoryType.getMethod("putObject", Object.class, long.class, Object.class)
                .invoke(memory, base, offset, value);
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
