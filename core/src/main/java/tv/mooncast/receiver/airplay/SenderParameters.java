package tv.mooncast.receiver.airplay;

import tv.mooncast.receiver.net.HttpRequest;

/**
 * Reads what a sender sets with {@code SET_PARAMETER}: by the type of its body, a volume or
 * a progress ({@code text/parameters}), the description of the track it plays
 * ({@code application/x-dmap-tagged}) or the cover of that track (an image). Each request
 * leaves its line in the log, read or not.
 */
final class SenderParameters {
    /** Who acts on what was read; called on the thread of the control connection. */
    interface Listener {
        /** In decibels, as the sender wrote it. */
        void onVolume(double decibels);

        void onTrackInfo(TrackInfoReader.Reading reading);

        void onTrackPlaybackState(TrackPlaybackState state);

        /** The bytes of a JPEG or PNG file; null when the sender has no cover to show. */
        void onTrackArtwork(byte[] image);

        /** Three stream positions: the beginning of the track, where it is, its end. */
        default void onTrackProgress(long start, long current, long end) {}

        default void onTrackProgress(long start, long current, long end, long timestamp) {
            onTrackProgress(start, current, end);
        }
    }

    private static final String TEXT_PARAMETERS = "text/parameters";
    private static final String TRACK_INFO = "application/x-dmap-tagged";
    private static final String IMAGE = "image/";

    private final SenderJournal journal;
    private final Listener listener;

    SenderParameters(SenderJournal journal, Listener listener) {
        this.journal = journal;
        this.listener = listener;
    }

    void accept(HttpRequest request) {
        String type = request.header("Content-Type");
        byte[] body = request.body();
        if (type != null && type.startsWith(TEXT_PARAMETERS)) {
            journal.setParameter(request, SenderJournal.describeTextParameters(body));
            textParameters(body, request.header("RTP-Info"));
        } else if (type != null && type.startsWith(TRACK_INFO)) {
            TrackInfoReader.Reading reading = TrackInfoReader.read(body);
            if (reading == null) {
                journal.setParameter(request, "track information not read: over "
                        + TrackInfoReader.MAX_BYTES + " bytes");
                return;
            }
            if (reading.saysNothing) {
                // Bytes that are no description must not take the title off the screen.
                journal.setParameter(request, reading.description
                        + "; the track before stays");
            } else {
                journal.setParameter(request, reading.description);
                listener.onTrackInfo(reading);
            }
            // Its state belongs to this sheet, not to the content it replaces.
            if (reading.playbackState != null) {
                listener.onTrackPlaybackState(reading.playbackState);
            }
        } else if (type != null && type.startsWith(IMAGE)) {
            artwork(request);
        } else {
            journal.setParameter(request, SenderJournal.describeBody(request));
        }
    }

    private void textParameters(byte[] body, String rtpInfo) {
        FlushPoint anchor = FlushPoint.parse(rtpInfo);
        TextParameters parameters = TextParameters.read(body);
        if (parameters == null) return;
        for (TextParameters.Parameter parameter : parameters.kept) {
            String value = parameter.value;
            if (parameter.name.equals("volume")) {
                // An unreadable value leaves the volume as it is.
                Double volume = TextParameters.volume(value);
                if (volume != null) listener.onVolume(volume);
            } else if (parameter.name.equals("progress")) {
                // An unreadable progress leaves the last one in place.
                long[] positions = TextParameters.progress(value);
                if (positions != null) {
                    listener.onTrackProgress(positions[0], positions[1], positions[2],
                            anchor == null ? -1 : anchor.timestamp);
                }
            }
        }
    }

    /**
     * An image is the cover of the track, and an image of no bytes says that the track has
     * none. One that is not kept takes the place of the cover before it all the same: that
     * cover was the one of another track.
     */
    private void artwork(HttpRequest request) {
        byte[] image = request.body();
        String kind = imageKind(image);
        if (image.length == 0) {
            journal.setParameter(request, "no artwork");
            listener.onTrackArtwork(null);
        } else if (image.length > TrackInfo.MAX_ARTWORK_BYTES) {
            journal.setParameter(request, "artwork not kept: over "
                    + TrackInfo.MAX_ARTWORK_BYTES + " bytes");
            listener.onTrackArtwork(null);
        } else if (kind == null) {
            journal.setParameter(request, "artwork not kept: neither a JPEG nor a PNG file");
            listener.onTrackArtwork(null);
        } else {
            journal.setParameter(request, "artwork, " + kind);
            listener.onTrackArtwork(image);
        }
    }

    /** The kind of file the first bytes announce, whatever the type the sender wrote. */
    static String imageKind(byte[] image) {
        if (image.length >= 3 && (image[0] & 0xff) == 0xff && (image[1] & 0xff) == 0xd8
                && (image[2] & 0xff) == 0xff) {
            return "JPEG";
        }
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
        if (image.length < png.length) return null;
        for (int i = 0; i < png.length; i++) {
            if (image[i] != png[i]) return null;
        }
        return "PNG";
    }
}
