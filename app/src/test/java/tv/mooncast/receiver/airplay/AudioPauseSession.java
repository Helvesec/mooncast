package tv.mooncast.receiver.airplay;

import java.net.InetAddress;
import java.util.Map;

/** Opens real session streams without a sender or an Android audio device. */
public final class AudioPauseSession implements AutoCloseable {
    private final MirrorSession session;

    public AudioPauseSession(MediaSink sink) throws Exception {
        this(sink, true);
    }

    public AudioPauseSession(MediaSink sink, boolean withSound) throws Exception {
        InetAddress local = InetAddress.getLoopbackAddress();
        ReceiverConfig config = ReceiverConfig.builder("Test", ReceiverIdentity.generate())
                .bindAddress(local).build();
        session = new MirrorSession(new AirPlayReceiver(config, sink), local, local,
                null, new byte[16], "Phone", "", null, () -> {});
        try {
            session.open(0);
            session.info().clock.onExchange(0, 0, 0, 0);
            if (withSound) audioSetup();
        } catch (Exception failure) {
            session.close();
            throw failure;
        }
    }

    public SessionInfo info() { return session.info(); }
    public void audioSetup() throws Exception { session.setupStream(Map.of("type", 96L, "ct", 2L)); }
    public void screenSetup() throws Exception { session.setupStream(Map.of("type", 110L)); }
    public void caps(int value) {
        TrackPlaybackState state = TrackPlaybackState.fromCaps(value);
        if (state != null) session.tellTrackPlaybackState(state);
    }
    public void state(TrackPlaybackState state) { session.tellTrackPlaybackState(state); }
    @Override public void close() { session.close(); }
}
