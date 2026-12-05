package tv.mooncast.receiver.media;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.exoplayer.ExoPlayer;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MediaSelection;

/** Real media3 selection adapters: choices before preparation and during playback reach the HUD. */
public final class Media3SenderChoicesTest {
    private static final class Fixture {
        final SenderTracks sender = new SenderTracks();
        final List<HudTracks> hud = new ArrayList<>();
        TrackSelectionParameters parameters = new TrackSelectionParameters.Builder().build();
        final ExoPlayer engine = (ExoPlayer) Proxy.newProxyInstance(
                ExoPlayer.class.getClassLoader(), new Class<?>[] {ExoPlayer.class}, (p, m, a) -> {
                    switch (m.getName()) {
                        case "getTrackSelectionParameters": return parameters;
                        case "setTrackSelectionParameters":
                            parameters = (TrackSelectionParameters) a[0]; return null;
                        case "addListener": return null;
                        default: throw new AssertionError("unexpected player call " + m.getName());
                    }
                });
        final PlatformPlayer.Reports reports = (PlatformPlayer.Reports) Proxy.newProxyInstance(
                PlatformPlayer.Reports.class.getClassLoader(),
                new Class<?>[] {PlatformPlayer.Reports.class}, (p, m, a) -> {
                    if (m.getName().equals("onTracks")) hud.add((HudTracks) a[0]);
                    return null;
                });
        final TrackNews news = new TrackNews(reports);
        final Media3Sound audio = new Media3Sound(engine, sender, reports, news);
        final Media3Captions captions = allocate(Media3Captions.class);
        final List<TrackGroup> groups = new ArrayList<>();

        Fixture() throws Exception {
            // Only Android's caption-settings service is omitted; adapter callbacks are real.
            field(captions, "player", engine);
            field(captions, "sender", sender);
            field(captions, "reports", reports);
            field(captions, "news", news);
            field(captions, "board", new CaptionBoard());
            field(captions, "groups", new ArrayList<TrackGroup>());
            field(captions, "places", new ArrayList<Integer>());
            CaptionTurn turn = new CaptionTurn(captions, new CaptionSetting(false, List.of("en")));
            field(captions, "turn", turn);
            turn.chosen(sender.read(captions).choice(MediaSelection.SUBTITLES));
            groups.add(group("en", C.TRACK_TYPE_AUDIO));
            groups.add(group("fr", C.TRACK_TYPE_AUDIO));
            groups.add(group("en", C.TRACK_TYPE_TEXT));
            groups.add(group("fr", C.TRACK_TYPE_TEXT));
        }

        TrackGroup group(String language, int type) throws Exception {
            TrackGroup group = allocate(TrackGroup.class);
            Format format = new Format.Builder()
                    .setLabel(language.equals("fr") ? "French" : "English")
                    .setSampleMimeType(type == C.TRACK_TYPE_AUDIO
                            ? MimeTypes.AUDIO_AAC : MimeTypes.TEXT_VTT).build();
            field(format, "language", language);
            field(group, "length", 1);
            field(group, "id", type + language);
            field(group, "type", type);
            field(group, "formats", new Format[] {format});
            return group;
        }

        void tracks(int audioIndex, int captionIndex) {
            List<Tracks.Group> all = new ArrayList<>();
            for (int i = 0; i < groups.size(); i++) all.add(new Tracks.Group(groups.get(i), false,
                    new int[] {C.FORMAT_HANDLED}, new boolean[] {i == audioIndex || i == captionIndex}));
            Tracks found = new Tracks(all);
            audio.onTracksChanged(found);
            captions.onTracksChanged(found);
        }

        void choose(String sound, String text) {
            sender.say(new MediaSelection(List.of(choice(MediaSelection.SOUND, sound),
                    choice(MediaSelection.SUBTITLES, text))));
        }

        void selected(int audioIndex, int captionIndex) {
            assertTrue(parameters.overrides.containsKey(groups.get(audioIndex)));
            assertEquals(captionIndex < 0, parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
            if (captionIndex >= 0) assertTrue(parameters.overrides.containsKey(groups.get(captionIndex)));
        }
    }

    private static MediaSelection.Group choice(String kind, String language) {
        return new MediaSelection.Group(kind, false,
                language == null ? null : MediaSelection.Option.of(language, null));
    }

    @Test public void choicesBeforeAndDuringPlaybackControlActualParametersAndHud() throws Exception {
        Class<?> unsafe = Class.forName("sun.misc.Unsafe");
        Field singleton = unsafe.getDeclaredField("theUnsafe"); singleton.setAccessible(true);
        Object memory = singleton.get(null);
        List<Field> changed = new ArrayList<>();
        try {
            for (Field f : android.os.Build.class.getFields())
                if (f.getType() == String.class && Modifier.isStatic(f.getModifiers())
                        && f.get(null) == null) {
                    write(unsafe, memory, f, "test-device"); changed.add(f);
                }
            Fixture f = new Fixture();
            f.choose("fr", "en"); // Sent at handover, before the track list exists.
            f.tracks(0, -1);
            f.selected(1, 2);
            f.tracks(1, 2); // media3 acknowledges its selected sound.
            assertEquals("French", f.hud.get(f.hud.size() - 1).sound(Locale.ENGLISH));
            assertEquals("English", f.hud.get(f.hud.size() - 1)
                    .captions(Locale.ENGLISH, "Off", "Forced"));
            f.choose("en", "fr");
            f.selected(0, 3);
            f.tracks(0, 3);
            assertEquals("English", f.hud.get(f.hud.size() - 1).sound(Locale.ENGLISH));
            assertEquals("French", f.hud.get(f.hud.size() - 1)
                    .captions(Locale.ENGLISH, "Off", "Forced"));
            f.choose("en", null);
            f.selected(0, -1);
            assertEquals("Off", f.hud.get(f.hud.size() - 1)
                    .captions(Locale.ENGLISH, "Off", "Forced"));
        } finally {
            for (Field f : changed) write(unsafe, memory, f, null);
        }
    }

    private static void write(Class<?> unsafe, Object memory, Field f, Object value) throws Exception {
        Object base = unsafe.getMethod("staticFieldBase", Field.class).invoke(memory, f);
        long offset = (Long) unsafe.getMethod("staticFieldOffset", Field.class).invoke(memory, f);
        unsafe.getMethod("putObject", Object.class, long.class, Object.class)
                .invoke(memory, base, offset, value);
    }
}
