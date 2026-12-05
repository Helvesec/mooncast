package tv.mooncast.receiver.media;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.Player;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import tv.mooncast.receiver.airplay.MediaSelection;

/** Supported television choices mapped to this player's TrackGroups, never to a new player. */
@OptIn(markerClass = UnstableApi.class)
final class Media3Choices implements Player.Listener, SenderTracks.Reader,
        TelevisionTracks.Backend {
    private static final class Target {
        final TrackGroup group;
        final List<Integer> indices = new ArrayList<>();
        final Format format;

        Target(TrackGroup group, int index, Format format) {
            this.group = group;
            this.format = format;
            indices.add(index);
        }
    }

    private final Player player;
    private final SenderTracks sender;
    private final TelevisionTracks television;
    private final TrackNews news;
    private final CaptionBoard captions;
    private final Map<String, Target> targets = new HashMap<>();
    private boolean released;

    Media3Choices(Player player, SenderTracks sender, TrackNews news, CaptionBoard captions) {
        this.player = player;
        this.sender = sender;
        television = sender.television();
        this.news = news;
        this.captions = captions;
        television.attach(this);
        sender.read(this);
        player.addListener(this);
    }

    void release() {
        released = true;
        sender.leave(this);
        television.detach(this);
        player.removeListener(this);
    }

    @Override public void onChosen(MediaSelection chosen) { apply(); }

    @Override public void onTracksChanged(Tracks tracks) {
        if (released) return;
        targets.clear();
        EnumMap<TelevisionTracks.Kind, List<TelevisionTracks.Choice>> found =
                new EnumMap<>(TelevisionTracks.Kind.class);
        EnumMap<TelevisionTracks.Kind, String> playing =
                new EnumMap<>(TelevisionTracks.Kind.class);
        for (TelevisionTracks.Kind kind : TelevisionTracks.Kind.values()) {
            found.put(kind, new ArrayList<>());
        }
        int groupNumber = 0;
        for (Tracks.Group group : tracks.getGroups()) {
            TelevisionTracks.Kind kind = kind(group.getType());
            int groupId = groupNumber++;
            if (kind == null) continue;
            for (int i = 0; i < group.length; i++) {
                Format format = group.getTrackFormat(i);
                if (!group.isTrackSupported(i) || kind == TelevisionTracks.Kind.SUBTITLES
                        && Media3Captions.images(format)) continue;
                if (kind == TelevisionTracks.Kind.QUALITY && format.height <= 0) continue;
                String key = key(kind, group.getMediaTrackGroup(), groupId, i, format);
                Target target = targets.get(key);
                if (target == null) {
                    targets.put(key, new Target(group.getMediaTrackGroup(), i, format));
                    found.get(kind).add(new TelevisionTracks.Choice(kind, key,
                            format.height, format.language, format.label, false, false,
                            kind == TelevisionTracks.Kind.SUBTITLES
                                    && (format.selectionFlags & C.SELECTION_FLAG_FORCED) != 0,
                            television.video()));
                } else if (target.group == group.getMediaTrackGroup()) {
                    // Multiple bitrates of one content remain adaptive inside this choice.
                    target.indices.add(i);
                }
                if (group.isTrackSelected(i)) playing.put(kind, key);
            }
        }
        found.get(TelevisionTracks.Kind.QUALITY).sort((a, b) -> b.height - a.height);
        for (TelevisionTracks.Kind kind : TelevisionTracks.Kind.values()) {
            television.catalog(this, kind, found.get(kind), playing.get(kind));
        }
        // A local language may have disappeared. The original adapters then resume their
        // sender/system choice against the new catalog, rather than an obsolete override.
        sender.refresh();
        television.changed();
    }

    /** Only selection parameters change; position, rate and playWhenReady are untouched. */
    @Override public void apply() {
        if (released) return;
        TrackSelectionParameters.Builder wanted = player.getTrackSelectionParameters()
                .buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO);
        override(wanted, TelevisionTracks.Kind.QUALITY);
        if (television.owns(TelevisionTracks.Kind.AUDIO)) {
            wanted.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false);
            override(wanted, TelevisionTracks.Kind.AUDIO);
        }
        if (television.owns(TelevisionTracks.Kind.SUBTITLES)) {
            boolean off = television.captionsOff();
            wanted.clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, off);
            Target target = override(wanted, TelevisionTracks.Kind.SUBTITLES);
            if (off) {
                captions.say(List.of());
                news.captions(null);
            } else if (target != null) {
                Format format = target.format;
                news.captions(new CaptionTrack(format.language, format.label,
                        (format.selectionFlags & C.SELECTION_FLAG_FORCED) != 0,
                        false, false, false, true));
            }
        }
        player.setTrackSelectionParameters(wanted.build());
    }

    private Target override(TrackSelectionParameters.Builder wanted, TelevisionTracks.Kind kind) {
        TelevisionTracks.Choice choice = television.resolved(kind);
        Target target = choice == null ? null : targets.get(choice.key);
        if (target != null) {
            wanted.setOverrideForType(new TrackSelectionOverride(target.group, target.indices));
        }
        return target;
    }

    private static TelevisionTracks.Kind kind(int type) {
        if (type == C.TRACK_TYPE_VIDEO) return TelevisionTracks.Kind.QUALITY;
        if (type == C.TRACK_TYPE_AUDIO) return TelevisionTracks.Kind.AUDIO;
        if (type == C.TRACK_TYPE_TEXT) return TelevisionTracks.Kind.SUBTITLES;
        return null;
    }

    private String key(TelevisionTracks.Kind kind, TrackGroup group, int groupId, int index,
            Format format) {
        if (kind == TelevisionTracks.Kind.QUALITY) return "height:" + format.height;
        for (Map.Entry<String, Target> entry : targets.entrySet()) {
            Target target = entry.getValue();
            if (target.group == group && Objects.equals(target.format.language, format.language)
                    && Objects.equals(target.format.label, format.label)
                    && target.format.roleFlags == format.roleFlags
                    && target.format.selectionFlags == format.selectionFlags) {
                return entry.getKey();
            }
        }
        return kind + ":" + groupId + ":" + index;
    }

}
