package tv.mooncast.receiver.playback;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.TestSessions;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.airplay.VideoFormat;
import tv.mooncast.receiver.airplay.VideoFrame;

/**
 * A telephone that plays music to the real sink, renderer, player and playback, all on one
 * simulated clock. It sends 1.75 s ahead and never stops: its app makes music or silence,
 * which is all the stream shows of a pause. What it tells besides comes when a test says.
 */
final class PausedMusicRig {
    static final long MS = 1_000_000L;
    static final int RATE = SimulatedOutput.RATE;
    static final int FRAME = SentFrames.FRAME;
    static final long LEAD = RATE * 7L / 4;
    static final long TRACK_MS = 400_000;

    private record Task(long at, int order, Runnable run) implements Comparable<Task> {
        @Override public int compareTo(Task other) {
            int time = Long.compare(at, other.at);
            return time != 0 ? time : Integer.compare(order, other.order);
        }
    }

    final SimulatedOutput.Clock time = new SimulatedOutput.Clock();
    final long origin = time.now;
    final List<String> log = new java.util.concurrent.CopyOnWriteArrayList<>();
    final List<SimulatedOutput> outputs = new ArrayList<>();
    final PlaybackSink sink;
    final AudioRenderer renderer;
    final SessionInfo session;
    final SenderClock clock = new SenderClock();
    final ReceiverLog lines;
    final PlaybackDelay delay;
    private final PriorityQueue<Task> tasks = new PriorityQueue<>();
    private int order;
    private AudioPlayer player;
    private Consumer<MusicCommand> orders;
    long elapsedNs;
    AudioFormat format = new AudioFormat(AudioFormat.Codec.PCM, RATE, 2, FRAME);

    /** The stream in progress. */
    private boolean open;
    private long base = 40_000_000L;
    private long openedNs;
    private long sentFrames;
    /** The first packet can arrive later than SETUP while keeping the sender's lead. */
    int firstPacketDelayMs;
    /** Network audio can trail the control connection without changing when sound is due. */
    int audioDeliveryLagMs;
    /** What the app makes from each place of the stream on: a place in the music, or silence. */
    private final List<long[]> made = new ArrayList<>();
    /** How far the app is in the music. */
    long place = 60L * RATE;
    private boolean making;
    /** When its music goes on, known to the app before it does. */
    private long resumesNs;
    /** Told to the sender's own clock of the track: how far it is from the sound, in ms. */
    long placeOffMs;
    /**
     * Where in the music the first track ends and the next one, "B", begins; its title and
     * its place are told once the app's clock is 0.2 s into it, as an iPhone does.
     */
    long trackEnds = Long.MAX_VALUE;
    static final long NEXT_TRACK_MS = 200_000;
    /** When the title of the next track was told, or {@link Long#MIN_VALUE}. */
    long nextTrackToldNs = Long.MIN_VALUE;
    boolean tellsPlaces = true;
    private boolean delivering;
    /** Frames withheld by their number in the stream. */
    java.util.function.LongPredicate loses = frame -> false;
    /** When each place of the music was first due, noted only when asked. */
    Map<Long, Long> dueOfPlace;
    /** Optional deterministic PCM, indexed by the sender's musical place. */
    java.util.function.LongToIntFunction musicSample;
    /** Optional real receiver transport for the stream under test. */
    Consumer<AudioFrame> transport;
    int previewDelayMs;

    PausedMusicRig() {
        delay = new PlaybackDelay();
        PlaybackStats stats = new PlaybackStats(false);
        lines = new ReceiverLog() {
            @Override public void info(String message) {
                log.add((time.now - origin) / MS + " " + message);
            }
            @Override public void warn(String message, Throwable cause) {
                throw new AssertionError(message, cause);
            }
        };
        renderer = new AudioRenderer(delay, stats, lines, new AudioPlayer.Devices() {
            @Override public AudioDecoder decoder(AudioFormat wanted) {
                if (previewDelayMs == 0) return new PcmDecoder();
                return new AudioDecoder() {
                    final PcmDecoder pcm = new PcmDecoder();
                    boolean delayed;
                    @Override public void decode(byte[] bytes, long tag, Output output) {
                        if (!delayed && Thread.currentThread().getName().equals("music-join-preparation")) {
                            delayed = true;
                            try { Thread.sleep(previewDelayMs); }
                            catch (InterruptedException stopped) { throw new AssertionError(stopped); }
                        }
                        pcm.decode(bytes, tag, output);
                    }
                    @Override public void reset() { pcm.reset(); }
                    @Override public void release() { pcm.release(); }
                };
            }
            @Override public PcmOutput output(AudioFormat wanted, ReceiverLog unused) {
                SimulatedOutput output = new SimulatedOutput(time);
                outputs.add(output);
                return output;
            }
            @Override public LongSupplier nanoTime() { return () -> time.now; }
            @Override public long elapsedNs() { return time.now + elapsedNs; }
            @Override public void start(AudioPlayer started, Thread thread) { player = started; }
        });
        sink = new PlaybackSink(new PlaybackSink.Pictures() {
            @Override public void onSessionOpened(SenderClock clock) {}
            @Override public void onFormat(VideoFormat format) {}
            @Override public void onFrame(VideoFrame frame) {}
            @Override public void onClosed() {}
            @Override public void onSessionClosed() {}
            @Override public void setCovered(boolean covered) {}
        }, renderer, delay, stats, new PlaybackSink.Host() {
            @Override public void onMusicOrders(Consumer<MusicCommand> taken) { orders = taken; }
            @Override public void onSessionOpened(SessionInfo info) {}
            @Override public void onSessionClosed() {}
        });
        clock.onExchange(time.now, time.now, time.now, time.now);
        session = TestSessions.of("Phone", clock);
        sink.onSessionOpened(session);
        time.meanwhile = this::deliver;
    }

    // ---- The sender ----

    /** Opens a stream that counts its samples from {@code from}; its app plays on if asked. */
    void openStream(long from, boolean plays) {
        base = from;
        openedNs = time.now;
        // The first frame is due as long after it is sent as any other.
        sentFrames = (LEAD + firstPacketDelayMs * RATE / 1000L) / FRAME;
        made.clear();
        made.add(new long[] {from + sentFrames * FRAME, plays ? place : -1});
        making = plays;
        sink.onAudioFormat(format);
        open = true;
        deliver();
    }

    void closeStream() {
        if (making) place = placeMadeAt(head());
        making = false;
        open = false;
        sink.onAudioClosed();
        player = null;
    }

    /** The sample due now, and the next one to be sent. */
    long due() { return base + (time.now - openedNs) * RATE / 1_000_000_000L; }

    long head() { return headAt(time.now); }

    long musicHead() { return placeMadeAt(head()); }

    private long headAt(long ns) {
        return base + (ns - openedNs) * RATE / 1_000_000_000L + LEAD;
    }

    /** When a sample of the stream in progress is due. */
    long dueNs(long sample) { return openedNs + SentFrames.nanos(sample - base); }

    void appPauses() {
        long at = head();
        place = placeMadeAt(at);
        made.add(new long[] {at, -1});
        making = false;
    }

    void appPlays() {
        made.add(new long[] {head(), place});
        making = true;
    }

    void appPlaysIn(double ms) {
        resumesNs = time.now + Math.round(ms * 1e6);
        in(ms, this::appPlays);
    }

    /** The app goes elsewhere in its music. */
    void appMoves(long to) {
        place = to;
        if (making) made.add(new long[] {head(), to});
    }

    /** Another app is heard for a while in the stream of the paused one. */
    void otherApp(boolean heard) {
        made.add(new long[] {head(), heard ? 8_000L * RATE : -1});
    }

    private long placeMadeAt(long sample) {
        long[] last = null;
        for (long[] one : made) if (one[0] <= sample) last = one;
        return last == null || last[1] < 0 ? place : last[1] + sample - last[0];
    }

    void title(String title) { sink.onTrackInfo(new TrackInfo(title, "", "")); }

    void caps(boolean plays) {
        sink.onTrackPlaybackState(plays ? TrackPlaybackState.PLAYING
                : TrackPlaybackState.STOPPED);
    }

    /**
     * The place of the track at the sample due about now, by the app's own clock. Once the
     * next track is told, the place is of that one, as an iPhone tells the item it plays: a
     * sample before its beginning is at 0, in a range that is not known.
     */
    void tellPlace() {
        if (!tellsPlaces) return;
        long at = due() - RATE / 5;
        long sound = making ? place(at) : place + at - headAt(resumesNs);
        if (sound >= trackEnds || nextTrackToldNs != Long.MIN_VALUE) {
            long intoMs = (sound - trackEnds) * 1000 / RATE + placeOffMs;
            if (intoMs >= 0) {
                tell(intoMs, NEXT_TRACK_MS, at);
            } else {
                sink.onTrackProgress(new TrackProgress(0, NEXT_TRACK_MS, time.now,
                        at & 0xffffffffL, RATE, TrackProgress.Range.UNKNOWN));
            }
        } else {
            tell(sound * 1000 / RATE + placeOffMs,
                    trackEnds == Long.MAX_VALUE ? TRACK_MS : trackEnds * 1000 / RATE, at);
        }
    }

    void tell(long positionMs, long sample) { tell(positionMs, TRACK_MS, sample); }

    void tell(long positionMs, long durationMs, long sample) {
        sink.onTrackProgress(new TrackProgress(positionMs, durationMs, time.now,
                sample & 0xffffffffL, RATE));
    }

    /** The app's clock went into the next track: its title, then its place. */
    private void passTrack() {
        if (nextTrackToldNs != Long.MIN_VALUE || !making || place(due() - RATE / 5) < trackEnds) {
            return;
        }
        nextTrackToldNs = time.now;
        title("B");
        in(15, this::tellPlace);
    }

    /** The music at a sample of the stream, gone on backwards from the last the app made. */
    private long place(long sample) {
        long[] last = made.get(made.size() - 1);
        return last[1] + sample - last[0];
    }

    void ordered(MusicCommand command) { orders.accept(command); }

    /** Frames leave three at a time, as measured. */
    private void deliver() {
        if (delivering) return;
        delivering = true;
        while (!tasks.isEmpty() && tasks.peek().at <= time.now) {
            send();
            tasks.poll().run.run();
        }
        send();
        delivering = false;
    }

    private void send() {
        while (open && base + (sentFrames + 3) * FRAME
                <= head() - audioDeliveryLagMs * (long) RATE / 1000) {
            for (int i = 0; i < 3; i++, sentFrames++) {
                long at = base + sentFrames * FRAME;
                AudioFrame frame = SentFrames.frame(loses.test(sentFrames) ? null : payload(at),
                        at, dueNs(at));
                if (transport == null) sink.onAudioFrame(frame); else transport.accept(frame);
            }
        }
    }

    private byte[] payload(long at) {
        byte[] bytes = new byte[FRAME * 4];
        int from = made.size() - 1;
        while (from > 0 && made.get(from)[0] > at) from--;
        for (int i = 0; i < FRAME; i++) {
            while (from + 1 < made.size() && made.get(from + 1)[0] <= at + i) from++;
            long[] piece = made.get(from);
            if (piece[1] < 0) continue;
            long music = piece[1] + at + i - piece[0];
            if (dueOfPlace != null) dueOfPlace.putIfAbsent(music, dueNs(at + i));
            if (musicSample == null) {
                SimulatedOutput.sample(bytes, i, SimulatedOutput.left(music),
                        SimulatedOutput.right(music));
            } else {
                short sample = (short) musicSample.applyAsInt(music);
                SimulatedOutput.sample(bytes, i, sample, (short) (1 - sample));
            }
        }
        return bytes;
    }

    // ---- The time ----

    /** Says something is to happen that many milliseconds from now. */
    void in(double ms, Runnable run) {
        tasks.add(new Task(time.now + Math.round(ms * 1e6), order++, run));
    }

    void run(double ms) throws Exception {
        long until = time.now + Math.round(ms * 1e6);
        while (time.now < until) {
            long before = time.now;
            passTrack();
            deliver();
            if (player != null) {
                for (int turns = 0; turns < 8 && time.now == before; turns++) player.turn(false);
            }
            if (time.now == before) time.pass(MS);
        }
        for (SimulatedOutput output : outputs) output.advance();
    }

    AudioPlayer player() { return player; }

    // ---- What was heard ----

    /** Notes from now on when each place of the music sent is due. */
    void notesDues() { dueOfPlace = new HashMap<>(); }

    /** How far ahead of its deadline the earliest of what was heard since then came, in ns. */
    long mostAhead(long fromNs) {
        long most = 0;
        for (SimulatedOutput.Heard one : heard(fromNs, Long.MAX_VALUE)) {
            Long due = one.place() < 0 ? null : dueOfPlace.get(one.place());
            if (due != null) most = Math.max(most, due - one.atNs);
        }
        return most;
    }

    /** Everything heard, over the streams, in order. */
    List<SimulatedOutput.Heard> heard() {
        List<SimulatedOutput.Heard> all = new ArrayList<>();
        for (SimulatedOutput output : outputs) all.addAll(output.heard);
        return all;
    }

    /** What was heard between two instants. */
    List<SimulatedOutput.Heard> heard(long fromNs, long toNs) {
        List<SimulatedOutput.Heard> some = new ArrayList<>();
        for (SimulatedOutput.Heard one : heard()) {
            if (one.atNs >= fromNs && one.atNs < toNs) some.add(one);
        }
        return some;
    }

    /** The music plays for a while, as it does before a pause: its place and title are told. */
    void playFor(double ms, boolean placesPutRight) throws Exception {
        title("A");
        openStream(base, true);
        caps(true);
        run(50);
        tellPlace();
        run(4_000);
        if (placesPutRight) {
            appPauses();
            in(15, () -> caps(false));
            run(3_000);
            // Discarded, so that this pause is the same whether places are told or not.
            sink.onAudioFlush();
            appPlays();
            in(15, () -> caps(true));
            in(25, this::tellPlace);
        }
        run(ms);
    }
}
