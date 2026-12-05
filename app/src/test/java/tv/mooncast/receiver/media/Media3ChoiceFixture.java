package tv.mooncast.receiver.media;

import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.exoplayer.ExoPlayer;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import tv.mooncast.receiver.airplay.MediaSelection;

/** Actual media3 objects; only its Android player boundary and caption settings are replaced. */
final class Media3ChoiceFixture {
    final SenderTracks sender;
    final List<Player.Listener> listeners = new ArrayList<>();
    final List<TrackGroup> groups = new ArrayList<>();
    final List<int[]> supported = new ArrayList<>();
    final List<HudTracks> hud = new ArrayList<>();
    final List<TrackSelectionParameters> writes = new ArrayList<>();
    TrackSelectionParameters parameters = new TrackSelectionParameters.Builder().build();
    int parameterWrites;
    final ExoPlayer engine = (ExoPlayer) Proxy.newProxyInstance(ExoPlayer.class.getClassLoader(),
            new Class<?>[] {ExoPlayer.class}, (p, method, args) -> {
                switch (method.getName()) {
                    case "getTrackSelectionParameters": return parameters;
                    case "setTrackSelectionParameters":
                        parameters = (TrackSelectionParameters) args[0];
                        writes.add(parameters);
                        parameterWrites++;
                        return null;
                    case "addListener": listeners.add((Player.Listener) args[0]); return null;
                    case "removeListener": listeners.remove(args[0]); return null;
                    // No seek, stop, prepare, rate or playWhenReady is permitted in this test.
                    default: throw new AssertionError("playback changed: " + method.getName());
                }
            });
    final PlatformPlayer.Reports reports = (PlatformPlayer.Reports) Proxy.newProxyInstance(
            PlatformPlayer.Reports.class.getClassLoader(),
            new Class<?>[] {PlatformPlayer.Reports.class}, (p, method, args) -> {
                if (method.getName().equals("onTracks")) hud.add((HudTracks) args[0]);
                return null;
            });
    final TrackNews news = new TrackNews(reports);
    final CaptionBoard board = new CaptionBoard();
    final Media3Sound audio;
    final Media3Captions captions = allocate(Media3Captions.class);
    final Media3Choices local;

    Media3ChoiceFixture(SenderTracks sender) throws Exception {
        this.sender = sender;
        field(captions, "player", engine);
        field(captions, "sender", sender);
        field(captions, "reports", reports);
        field(captions, "news", news);
        field(captions, "board", board);
        field(captions, "groups", new ArrayList<TrackGroup>());
        field(captions, "places", new ArrayList<Integer>());
        CaptionTurn turn = new CaptionTurn(captions, new CaptionSetting(false, List.of("en")));
        field(captions, "turn", turn);
        turn.chosen(sender.read(captions).choice(MediaSelection.SUBTITLES));
        listeners.add(captions);
        audio = new Media3Sound(engine, sender, reports, news);
        local = new Media3Choices(engine, sender, news, board);
    }

    TrackGroup group(int type, String language, String name, int... heights) throws Exception {
        Format[] formats = new Format[Math.max(1, heights.length)];
        for (int i = 0; i < formats.length; i++) {
            Format.Builder format = new Format.Builder().setLabel(name)
                    .setSampleMimeType(type == C.TRACK_TYPE_VIDEO ? MimeTypes.VIDEO_H264
                            : type == C.TRACK_TYPE_AUDIO ? MimeTypes.AUDIO_AAC : MimeTypes.TEXT_VTT);
            if (heights.length > 0) format.setHeight(heights[i]).setWidth(heights[i] * 16 / 9);
            formats[i] = format.build();
            field(formats[i], "language", language);
        }
        TrackGroup group = allocate(TrackGroup.class);
        field(group, "length", formats.length);
        field(group, "id", type + "-" + groups.size());
        field(group, "type", type);
        field(group, "formats", formats);
        groups.add(group);
        int[] support = new int[formats.length];
        java.util.Arrays.fill(support, C.FORMAT_HANDLED);
        supported.add(support);
        return group;
    }

    void tracks(int audioGroup, int textGroup) {
        List<Tracks.Group> found = new ArrayList<>();
        for (int g = 0; g < groups.size(); g++) {
            TrackGroup group = groups.get(g);
            boolean[] selected = new boolean[group.length];
            selected[0] = group.type == C.TRACK_TYPE_VIDEO || g == audioGroup || g == textGroup;
            found.add(new Tracks.Group(group, group.length > 1, supported.get(g), selected));
        }
        for (Player.Listener listener : new ArrayList<>(listeners)) {
            listener.onTracksChanged(new Tracks(found));
        }
    }

    void close() {
        local.release();
        audio.release();
        sender.leave(captions);
    }

    void sender(String kind, String language, boolean automatic) {
        MediaSelection raw = new MediaSelection(List.of(new MediaSelection.Group(kind, automatic,
                language == null ? null : MediaSelection.Option.of(language, null))));
        sender.requested(raw);
        sender.say(sender.read(ignored -> { }).then(raw));
    }
}
