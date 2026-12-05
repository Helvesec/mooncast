package tv.mooncast.receiver.media;

import java.util.List;

/** A video catalog reached through the same boundary as the Media3 track reader. */
public final class ChoiceFixture {
    public static int applied;

    private ChoiceFixture() {}

    public static TelevisionTracks empty() { return new TelevisionTracks(() -> {}); }

    public static TelevisionTracks of() { return of(3); }

    public static TelevisionTracks of(int count) { return of(count, false); }

    public static TelevisionTracks withLongNames() { return of(3, true); }

    private static TelevisionTracks of(int count, boolean longNames) {
        TelevisionTracks tracks = new TelevisionTracks(() -> {});
        TelevisionTracks.Backend backend = () -> applied++;
        tracks.attach(backend);
        long video = tracks.video();
        TelevisionTracks.Kind q = TelevisionTracks.Kind.QUALITY;
        TelevisionTracks.Kind a = TelevisionTracks.Kind.AUDIO;
        TelevisionTracks.Kind s = TelevisionTracks.Kind.SUBTITLES;
        java.util.ArrayList<TelevisionTracks.Choice> heights = new java.util.ArrayList<>();
        for (int i = 0; i < count; i++) heights.add(new TelevisionTracks.Choice(
                q, "height:" + (2160 - i * 120), 2160 - i * 120, null, null,
                false, false, video));
        tracks.catalog(backend, q, heights, "height:2160");
        tracks.catalog(backend, a, List.of(
                new TelevisionTracks.Choice(a, "AUDIO:1:0", 0, "fr", "Français", false, false, video),
                new TelevisionTracks.Choice(a, "AUDIO:2:0", 0, "en", longNames
                        ? "Anglais (États-Unis) · description sonore originale" : "English",
                        false, false, video)),
                "AUDIO:2:0");
        tracks.catalog(backend, s, List.of(
                new TelevisionTracks.Choice(s, "SUBTITLES:3:0", 0, "fr", "Français", false, false, video),
                new TelevisionTracks.Choice(s, "SUBTITLES:4:0", 0, "en", longNames
                        ? "Anglais (États-Unis) · description sonore originale" : "English",
                        false, false, video)),
                null);
        return tracks;
    }

    /** The height the television owns now, 0 for Auto. */
    public static int height(TelevisionTracks tracks) {
        TelevisionTracks.Choice chosen = tracks.resolved(TelevisionTracks.Kind.QUALITY);
        return chosen == null ? 0 : chosen.height;
    }

    /** The sound language the television owns now, or null when it owns none. */
    public static String sound(TelevisionTracks tracks) {
        TelevisionTracks.Choice chosen = tracks.resolved(TelevisionTracks.Kind.AUDIO);
        return chosen == null ? null : chosen.language;
    }

    /** The subtitles the television owns: "off", a language, or null for none owned. */
    public static String text(TelevisionTracks tracks) {
        if (tracks.captionsOff()) return "off";
        TelevisionTracks.Choice chosen = tracks.resolved(TelevisionTracks.Kind.SUBTITLES);
        return chosen == null ? null : chosen.language;
    }
}
