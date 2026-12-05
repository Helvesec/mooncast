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
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.MissingResourceException;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MediaSelection;

/** HLS renditions leave media3 its quality choice while carrying the sender's language. */
public final class Media3SoundPreferencesTest {
    private static final String FRENCH = "Français (France) - original";
    private static final String ENGLISH = "American English - dubbed-auto";

    private static final class Player {
        TrackSelectionParameters parameters = new TrackSelectionParameters.Builder().build();
        final List<HudTracks> hud = new ArrayList<>();
        final List<TrackGroup> groups = new ArrayList<>();
        final Media3Sound audio;

        Player(SenderTracks sender) {
            ExoPlayer engine = (ExoPlayer) Proxy.newProxyInstance(ExoPlayer.class.getClassLoader(),
                    new Class<?>[] {ExoPlayer.class}, (p, method, args) -> {
                        switch (method.getName()) {
                            case "getTrackSelectionParameters": return parameters;
                            case "setTrackSelectionParameters":
                                parameters = (TrackSelectionParameters) args[0]; return null;
                            case "addListener": return null;
                            default: throw new AssertionError(method.getName());
                        }
                    });
            PlatformPlayer.Reports reports = (PlatformPlayer.Reports) Proxy.newProxyInstance(
                    PlatformPlayer.Reports.class.getClassLoader(),
                    new Class<?>[] {PlatformPlayer.Reports.class}, (p, method, args) -> {
                        if (method.getName().equals("onTracks")) hud.add((HudTracks) args[0]);
                        return null;
                    });
            audio = new Media3Sound(engine, sender, reports, new TrackNews(reports));
        }

        void group(String language, String label, int count) throws Exception {
            Format[] formats = new Format[count];
            for (int i = 0; i < count; i++) {
                formats[i] = new Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC)
                        .setLabel(label).setAverageBitrate((i + 1) * 64_000).build();
                field(formats[i], "language", language);
            }
            TrackGroup group = allocate(TrackGroup.class);
            field(group, "length", count);
            field(group, "id", label);
            field(group, "type", C.TRACK_TYPE_AUDIO);
            field(group, "formats", formats);
            groups.add(group);
        }

        void tracks(int selectedGroup, int selectedTrack) {
            List<Tracks.Group> found = new ArrayList<>();
            for (int g = 0; g < groups.size(); g++) {
                TrackGroup group = groups.get(g);
                int[] support = new int[group.length];
                boolean[] selected = new boolean[group.length];
                for (int t = 0; t < group.length; t++) {
                    support[t] = C.FORMAT_HANDLED;
                    selected[t] = g == selectedGroup && t == selectedTrack;
                }
                found.add(new Tracks.Group(group, group.length > 1, support, selected));
            }
            audio.onTracksChanged(new Tracks(found));
        }

        String playing() { return hud.get(hud.size() - 1).sound(Locale.ENGLISH); }
    }

    private static MediaSelection french() {
        return new MediaSelection(List.of(new MediaSelection.Group(MediaSelection.SOUND, false,
                MediaSelection.Option.of("fr-FR", FRENCH))));
    }

    @Test public void severalRenditionsPreferLanguageAndLabelWithoutHoldingAQuality()
            throws Exception {
        SenderTracks sender = new SenderTracks();
        Player player = new Player(sender);
        player.group("en-us", ENGLISH, 2);
        player.group("fr-fr", FRENCH, 2);
        player.tracks(0, 1);
        sender.say(french());
        assertTrue("the player chooses the quality", player.parameters.overrides.isEmpty());
        assertEquals(List.of("fr-fr"), player.parameters.preferredAudioLanguages);
        assertEquals(List.of(FRENCH), player.parameters.preferredAudioLabels);
        assertEquals("the HUD reports playback, not the request", ENGLISH, player.playing());
        player.tracks(1, 1);
        assertEquals("French (France) - original", player.playing());

        sender.forget();
        assertTrue(player.parameters.overrides.isEmpty());
        assertTrue(player.parameters.preferredAudioLanguages.isEmpty());
        assertTrue(player.parameters.preferredAudioLabels.isEmpty());
    }

    @Test public void aChoiceSaidBeforeThePlayerExistsIsReadWhenItIsCreated() throws Exception {
        SenderTracks sender = new SenderTracks();
        sender.say(french());
        Player player = new Player(sender);
        player.group("en-us", ENGLISH, 1);
        player.group("fr-fr", FRENCH, 1);
        player.tracks(0, 0);
        assertEquals(1, player.parameters.overrides.size());
        assertEquals(List.of(0), player.parameters.overrides.get(player.groups.get(1)).trackIndices);
        player.tracks(1, 0);
        assertEquals("French (France) - original", player.playing());
    }

    private final List<Field> changed = new ArrayList<>();
    private Class<?> unsafe;
    private Object memory;
    private Field languageCache;
    private Object previousLanguages;

    @Before public void androidBoundary() throws Exception {
        unsafe = Class.forName("sun.misc.Unsafe");
        Field singleton = unsafe.getDeclaredField("theUnsafe");
        singleton.setAccessible(true);
        memory = singleton.get(null);
        for (Field f : android.os.Build.class.getFields()) {
            if (f.getType() == String.class && Modifier.isStatic(f.getModifiers())
                    && f.get(null) == null) {
                write(f, "test-device");
                changed.add(f);
            }
        }
        // Util's lazy ISO map uses TextUtils, absent from the JVM Android stubs. Supply
        // that platform boundary only; production matching and selection still run.
        Class<?> util = Class.forName("androidx.media3.common.util.Util");
        Field extra = util.getDeclaredField("additionalIsoLanguageReplacements");
        extra.setAccessible(true);
        String[] additional = (String[]) extra.get(null);
        HashMap<String, String> languages = new HashMap<>();
        for (String iso2 : Locale.getISOLanguages()) {
            try {
                String iso3 = new Locale(iso2).getISO3Language();
                if (!iso3.isEmpty()) languages.put(iso3, iso2);
            } catch (MissingResourceException ignored) { }
        }
        for (int i = 0; i < additional.length; i += 2)
            languages.put(additional[i], additional[i + 1]);
        languageCache = util.getDeclaredField("languageTagReplacementMap");
        languageCache.setAccessible(true);
        previousLanguages = languageCache.get(null);
        languageCache.set(null, languages);
    }

    @After public void restoreAndroidBoundary() throws Exception {
        if (languageCache != null) languageCache.set(null, previousLanguages);
        for (Field f : changed) write(f, null);
    }

    private void write(Field f, Object value) throws Exception {
        Object base = unsafe.getMethod("staticFieldBase", Field.class).invoke(memory, f);
        long offset = (Long) unsafe.getMethod("staticFieldOffset", Field.class).invoke(memory, f);
        unsafe.getMethod("putObject", Object.class, long.class, Object.class)
                .invoke(memory, base, offset, value);
    }
}
