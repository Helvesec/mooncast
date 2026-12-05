package tv.mooncast.receiver.harness;

import static org.junit.Assert.*;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.AirPlayReceiver;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.MediaSelection;
import tv.mooncast.receiver.airplay.MediaSink;
import tv.mooncast.receiver.airplay.Photo;
import tv.mooncast.receiver.airplay.PlaybackListener;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackSink;
import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverConfig;
import tv.mooncast.receiver.airplay.ReceiverIdentity;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderRefusalException;
import tv.mooncast.receiver.airplay.SenderResource;
import tv.mooncast.receiver.airplay.SenderResources;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.protocol.BplistCodec;

/** Recorded playlist and song handovers, sent through the receiver on loopback. */
public class RecordedHandoversTest {
    static final String PHONE = "02:00:00:00:00:01";
    static final String MASTER = "mlhls://localhost/master.m3u8";
    static final String YTM = "com.google.ios.youtubemusic";
    static final String PLIST = "application/x-apple-binary-plist";
    static final byte[] PLAYLIST = ("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000000,"
            + "RESOLUTION=1920x1080\nitag/232/mediadata.m3u8\n").getBytes(StandardCharsets.UTF_8);

    @Rule public final Timeout limit = Timeout.seconds(300);

    /** Lines with the ms since the start of the passage and the step they fall in. */
    static final class Recorder {
        volatile long t0 = System.nanoTime();
        volatile int step = -1;
        private final List<String> lines = new ArrayList<>();

        synchronized void add(String kind, String what) {
            lines.add(String.format(Locale.ROOT, "%7d\t%d\t%s\t%s",
                    (System.nanoTime() - t0) / 1_000_000L, step, kind, what));
        }

        synchronized List<String> lines() { return new ArrayList<>(lines); }
    }

    static String brief(Object value) {
        String text = String.valueOf(value);
        return text.length() > 8 && text.charAt(8) == '-' ? text.substring(0, 8) : text;
    }

    /** The playback sink, as the app would be told, with an app that reports and fetches. */
    static final class ProbeSink implements PlaybackSink {
        final Recorder rec;
        final long appDelayMs;
        final ScheduledExecutorService app = Executors.newSingleThreadScheduledExecutor();
        final List<PlaybackListener> listeners = new ArrayList<>();
        final Map<String, Integer> byUuid = new LinkedHashMap<>();

        ProbeSink(Recorder rec, long appDelayMs) {
            this.rec = rec;
            this.appDelayMs = appDelayMs;
        }

        @Override public boolean playsThroughSender() { return true; }

        @Override public void onPlay(PlaybackRequest request, PlaybackListener listener) {
            onPlay(request, listener, null);
        }

        @Override public void onPlay(PlaybackRequest request, PlaybackListener listener,
                SenderResources sender) {
            int k;
            String uuid = brief(request.parameters.get("uuid"));
            synchronized (this) {
                listeners.add(listener);
                k = listeners.size() - 1;
                byUuid.put(uuid, k);
            }
            rec.add("sink", "play\tk=" + k + "\tuuid=" + uuid + "\tstart=" + request.startSeconds
                    + "\tfrac=" + request.startFraction + "\trate=" + request.rate
                    + "\tclient=" + request.parameters.get("clientBundleID")
                    + "\tdevice=" + request.senderDevice + "\tsession="
                    + brief(request.senderSession) + "\tselection=" + request.selection);
            app.schedule(() -> {
                listener.onPlaybackStatus(PlaybackStatus.LOADING);
                rec.add("app", "k=" + k + " reported LOADING");
                if (sender != null) {
                    Thread fetch = new Thread(() -> fetch(k, sender), "probe-fetch-" + k);
                    fetch.setDaemon(true);
                    fetch.start();
                }
            }, appDelayMs, TimeUnit.MILLISECONDS);
        }

        private void fetch(int k, SenderResources sender) {
            rec.add("app", "k=" + k + " fetch asked " + MASTER);
            try {
                SenderResource got = sender.fetch(MASTER, 1_500);
                rec.add("app", "k=" + k + " fetch given status " + got.status + ", "
                        + (got.data == null ? 0 : got.data.length) + " bytes");
            } catch (SenderRefusalException refused) {
                rec.add("app", "k=" + k + " fetch refused " + refused.reason() + ": "
                        + refused.getMessage());
            } catch (InterruptedException interrupted) {
                rec.add("app", "k=" + k + " fetch interrupted");
            }
        }

        /** Reports {@code status} for the video named {@code uuid}, as its player would. */
        void report(String uuid, PlaybackStatus status) {
            PlaybackListener listener;
            synchronized (this) {
                Integer k = byUuid.get(uuid);
                if (k == null) {
                    rec.add("app", "no play for " + uuid + " to report " + status);
                    return;
                }
                listener = listeners.get(k);
            }
            listener.onPlaybackStatus(status);
            rec.add("app", "reported " + status + " for " + uuid);
        }

        @Override public void onSeek(double positionSeconds) {
            rec.add("sink", "seek\t" + positionSeconds);
        }

        @Override public void onRate(double rate) { rec.add("sink", "rate\t" + rate); }

        @Override public void onMuted(boolean muted) { rec.add("sink", "muted\t" + muted); }

        @Override public void onVolume(double decibels) { rec.add("sink", "volume\t" + decibels); }

        @Override public void onSelection(MediaSelection chosen) {
            rec.add("sink", "selection\t" + chosen);
        }

        @Override public void onStop() { rec.add("sink", "stop"); }

        @Override public void onTakenBack() { rec.add("sink", "takenBack"); }

        @Override public void onQueued() { rec.add("sink", "queued"); }

        @Override public PlaybackState playbackState() { return PlaybackState.NOT_READY; }

        @Override public void onPhoto(Photo photo) { rec.add("sink", "photo"); }

        @Override public void onPhotoCleared() { rec.add("sink", "photoCleared"); }
    }

    /** One replay: a receiver, the phone's RTSP session, and its media sessions. */
    final class Passage implements AutoCloseable {
        final String name;
        final long appDelayMs;
        final Recorder rec = new Recorder();
        final CollectingSink collected = new CollectingSink();
        final ProbeSink playback;
        final AirPlayReceiver receiver;
        final String host = InetAddress.getLoopbackAddress().getHostAddress();
        FakeSender phone;
        final Map<String, PlaybackSender> sessions = new LinkedHashMap<>();
        long startNs;
        int steps;

        Passage(String name, long appDelayMs) throws Exception {
            this.name = name;
            this.appDelayMs = appDelayMs;
            playback = new ProbeSink(rec, appDelayMs);
            collected.keepSessionsUnder(true);
            MediaSink timed = (MediaSink) Proxy.newProxyInstance(
                    MediaSink.class.getClassLoader(), new Class<?>[] {MediaSink.class},
                    (proxy, method, args) -> {
                        String call = method.getName();
                        if (!call.equals("onAudioFrame") && !call.equals("onVideoFrame")) {
                            rec.add("media", call + describe(args));
                        }
                        try {
                            return method.invoke(collected, args);
                        } catch (InvocationTargetException thrown) {
                            throw thrown.getCause();
                        }
                    });
            ReceiverConfig.Builder builder = ReceiverConfig
                    .builder("Fixture", ReceiverIdentity.generate())
                    .bindAddress(InetAddress.getLoopbackAddress())
                    .controlPort(0)
                    .log(new ReceiverLog() {
                        @Override public void info(String message) { rec.add("log", message); }

                        @Override public void warn(String message, Throwable cause) {
                            rec.add("log", "! " + message + (cause == null ? "" : ": " + cause));
                        }
                    })
                    .mediaPlayback(true);
            receiver = new AirPlayReceiver(builder.build(), timed, playback);
            receiver.start();
        }

        String describe(Object[] args) {
            if (args == null) return "";
            StringBuilder said = new StringBuilder();
            for (Object arg : args) {
                said.append('\t');
                if (arg instanceof SessionInfo) said.append(((SessionInfo) arg).senderName);
                else if (arg instanceof TrackInfo) said.append("track ").append(((TrackInfo) arg).title);
                else if (arg instanceof byte[]) said.append(((byte[]) arg).length).append(" bytes");
                else if (arg instanceof AudioFormat) said.append(((AudioFormat) arg).codec);
                else said.append(arg);
            }
            return said.toString();
        }

        /** The phone's RTSP session, open without a stream as at 22:21:29 and 22:51:00. */
        void phoneSession() throws Exception {
            phone = new FakeSender(host, receiver.port(),
                    new FakeSender.Options().name("Phone").device(PHONE));
            phone.connect();
            phone.info();
            phone.pair();
            phone.setupSession();
            phone.record();
        }

        void begin() {
            startNs = System.nanoTime();
            rec.t0 = startNs;
            rec.add("BEGIN", name + " appDelayMs=" + appDelayMs);
        }

        void at(long logMs, String what) throws InterruptedException {
            long waitNs = startNs + logMs * 1_000_000L - System.nanoTime();
            if (waitNs > 0) Thread.sleep(waitNs / 1_000_000L, (int) (waitNs % 1_000_000L));
            rec.step = steps++;
            rec.add("STEP", logMs + "\t" + what);
        }

        PlaybackSender reverse(String session) throws Exception {
            PlaybackSender sender = new PlaybackSender(host, receiver.port(), PHONE);
            sender.answerResources(address -> PlaybackSender.Resource.given(PLAYLIST));
            sender.openEvents();
            sessions.put(session, sender);
            return sender;
        }

        PlaybackSender s(String session) { return sessions.get(session); }

        void play(String session, String uuid, Double startSeconds, Double startFraction)
                throws Exception {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("mightSupportStorePastisKeyRequests", Boolean.TRUE);
            body.put("playbackRestrictions", 0L);
            body.put("playerItemLoggingID", "I/PRB.01");
            body.put("volume", 1.0);
            body.put("secureConnectionMs", 0L);
            body.put("playerLoggingID", "P/TV");
            if (startSeconds != null) body.put("Start-Position-Seconds", startSeconds);
            body.put("Content-Location", MASTER);
            body.put("uuid", uuid);
            body.put("allowedCommonMediaClientDataKeys", 0L);
            body.put("infoMs", 91L);
            body.put("streamType", 1L);
            body.put("connectMs", 8L);
            if (startFraction != null) body.put("Start-Position", startFraction);
            body.put("mediaType", "streaming");
            body.put("authMs", 0L);
            body.put("bonjourMs", 0L);
            body.put("referenceRestrictions", 2L);
            body.put("model", "iPhone18,1");
            body.put("postAuthMs", 0L);
            body.put("clientBundleID", YTM);
            body.put("clientProcName", "YouTubeMusic");
            body.put("osBuildVersion", "24B156");
            body.put("rate", 1.0);
            send(session, "POST", "/play", PLIST, BplistCodec.write(body));
        }

        void insert(String session, String uuid) throws Exception {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("uuid", uuid);
            item.put("playerItemLoggingID", "I/INS.01");
            item.put("playbackRestrictions", 0L);
            item.put("mediaType", "streaming");
            item.put("mightSupportStorePastisKeyRequests", Boolean.TRUE);
            item.put("allowedCommonMediaClientDataKeys", 0L);
            item.put("playerLoggingID", "P/TV");
            item.put("streamType", 1L);
            item.put("referenceRestrictions", 2L);
            item.put("clientBundleID", YTM);
            item.put("clientProcName", "YouTubeMusic");
            item.put("Content-Location", MASTER);
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("item", item);
            Map<String, Object> action = new LinkedHashMap<>();
            action.put("type", "playlistInsert");
            action.put("params", params);
            send(session, "POST", "/action", PLIST, BplistCodec.write(action));
        }

        void remove(String session, String uuid) throws Exception {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("uuid", uuid);
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("item", item);
            Map<String, Object> action = new LinkedHashMap<>();
            action.put("type", "playlistRemove");
            action.put("params", params);
            send(session, "POST", "/action", PLIST, BplistCodec.write(action));
        }

        void property(String session, String name, Object value) throws Exception {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("value", value);
            send(session, "PUT", "/setProperty?" + name, PLIST, BplistCodec.write(body));
        }

        void selection(String session, boolean withSubtitles, long persistent,
                boolean named) throws Exception {
            List<Object> groups = new ArrayList<>();
            Map<String, Object> sound = new LinkedHashMap<>();
            sound.put("MediaSelectionGroupMediaType", "soun");
            sound.put("MediaSelectionOptionsLanguageCode", "und");
            if (named) sound.put("MediaSelectionOptionsName", "Default");
            sound.put("AutomaticallySelected", Boolean.TRUE);
            sound.put("MediaSelectionOptionsPersistentID", persistent);
            groups.add(sound);
            if (withSubtitles) {
                Map<String, Object> subtitles = new LinkedHashMap<>();
                subtitles.put("MediaSelectionGroupMediaType", "sbtl");
                subtitles.put("AutomaticallySelected", Boolean.TRUE);
                groups.add(subtitles);
            }
            property(session, "selectedMediaArray", groups);
        }

        void noTimes(String session) throws Exception {
            property(session, "actionAtItemEnd", 1L);
            Map<String, Object> none = new LinkedHashMap<>();
            none.put("flags", 0L);
            none.put("value", 0L);
            none.put("epoch", 0L);
            none.put("timescale", 0L);
            property(session, "forwardEndTime", none);
            property(session, "reverseEndTime", none);
        }

        void send(String session, String method, String target, String type, byte[] body)
                throws Exception {
            int status = s(session).exchange(method, target, type, body).status();
            rec.add("reply", session + " " + method + " " + target + " -> " + status);
        }

        void rate(String session, double value) throws Exception {
            send(session, "POST", String.format(Locale.ROOT, "/rate?value=%f", value), null, null);
        }

        void scrub(String session, double position) throws Exception {
            send(session, "POST", String.format(Locale.ROOT, "/scrub?position=%f", position),
                    null, null);
        }

        void stop(String session) throws Exception { send(session, "POST", "/stop", null, null); }

        void close(String session) { s(session).closeEvents(); }

        void verify() throws IOException, InterruptedException {
            Thread.sleep(400);
            rec.step = -2;
            for (Map.Entry<String, PlaybackSender> each : sessions.entrySet()) {
                PlaybackSender sender = each.getValue();
                for (Map<String, Object> event : sender.events()) {
                    rec.add("sender", each.getKey() + " event " + event);
                }
                for (String asked : sender.resourceRequests()) {
                    rec.add("sender", each.getKey() + " resource " + asked);
                }
            }
            List<String> calls = rec.lines().stream().map(line -> line.split("\t", 4))
                    .filter(parts -> parts.length == 4 && parts[2].equals("sink"))
                    .map(parts -> parts[3].replaceAll("\\tdevice=[^\t]+", "")
                            .replaceAll("\\tsession=[^\t]+", "")).toList();
            try (var input = getClass().getResourceAsStream("handovers-" + name + ".txt")) {
                assertNotNull(input);
                assertEquals(name + " sink calls", new String(input.readAllBytes(),
                        StandardCharsets.UTF_8).lines().toList(), calls);
            }
            List<String> messages = new ArrayList<>();
            for (PlaybackSender sender : sessions.values()) {
                for (Map<String, Object> event : sender.events()) {
                    messages.add(event.containsKey("state")
                            ? event.get("sessionID") + ":" + event.get("state")
                            : event.get("sessionID") + ":resource");
                }
                for (String ignored : sender.resourceRequests()) messages.add("playlist");
            }
            List<String> expected = switch (name) {
                case "A" -> List.of("1:loading", "1:resource", "1:playing", "1:paused",
                        "playlist", "2:loading", "2:resource", "2:playing", "playlist");
                case "B" -> List.of("1:loading", "1:resource", "1:playing", "playlist",
                        "2:loading", "2:resource", "playlist", "3:loading", "3:resource",
                        "3:playing", "playlist", "4:loading", "4:resource", "4:playing",
                        "playlist");
                default -> List.of("1:loading", "1:resource", "1:playing", "playlist",
                        "2:loading", "2:resource", "2:playing", "2:stopped", "playlist");
            };
            assertEquals(name + " sender messages", expected, messages);
        }

        @Override public void close() {
            for (PlaybackSender sender : sessions.values()) sender.close();
            if (phone != null) phone.close();
            receiver.close();
            playback.app.shutdownNow();
        }
    }

    // ---- Passage A: 22:22:31.200 is 0 --------------------------------------------------

    private void passageA(long appDelayMs) throws Exception {
        try (Passage p = new Passage("A", appDelayMs)) {
            p.phoneSession();
            p.reverse("session-1");
            p.play("session-1", "item-1", 12.70609, 0.0);
            p.selection("session-1", false, 0, true);
            p.noTimes("session-1");
            p.rate("session-1", 1);
            Thread.sleep(300);
            p.playback.report("item-1", PlaybackStatus.PLAYING);
            p.rate("session-1", 0);
            p.playback.report("item-1", PlaybackStatus.PAUSED);
            Thread.sleep(200);
            p.begin();
            p.at(10, "playlistRemove item-1 (the paused video)");
            p.remove("session-1", "item-1");
            p.at(90, "event channel closed");
            p.close("session-1");
            // 87 s without a request in the log; the core is idle meanwhile: 3 s here.
            p.at(3_000, "reverse session-2 (87255 ms in the log)");
            p.reverse("session-2");
            p.at(3_010, "play item-1 again from 15.600002");
            p.play("session-2", "item-1", 15.600002, 0.049279920756816864);
            p.at(3_029, "selectedMediaArray");
            p.selection("session-2", false, 0, true);
            p.at(3_043, "end times and rate 1");
            p.noTimes("session-2");
            p.rate("session-2", 1);
            p.at(4_082, "the player plays");
            p.playback.report("item-1", PlaybackStatus.PLAYING);
            p.verify();
        }
    }

    // ---- Passage B and the toggles after it: 22:24:26.900 is 0 ---------------------------

    private void passageB(long appDelayMs) throws Exception {
        try (Passage p = new Passage("B", appDelayMs)) {
            p.phoneSession();
            p.reverse("session-2");
            p.play("session-2", "item-1", 15.600002, 0.049279920756816864);
            p.selection("session-2", false, 0, true);
            p.noTimes("session-2");
            p.rate("session-2", 1);
            Thread.sleep(300);
            p.playback.report("item-1", PlaybackStatus.PLAYING);
            Thread.sleep(200);
            p.begin();
            p.at(60, "playlistRemove item-1 (the video that plays)");
            p.remove("session-2", "item-1");
            p.at(69, "rate 1");
            p.rate("session-2", 1);
            p.at(80, "playlistInsert item-2");
            p.insert("session-2", "item-2");
            p.at(91, "scrub 41.285149");
            p.scrub("session-2", 41.285149);
            p.at(112, "mediaCharacteristics []");
            p.property("session-2", "mediaCharacteristicsForPreferredCustomMediaSelectionSchemes",
                    new ArrayList<>());
            p.at(122, "selectedMediaArray soun p1 + sbtl");
            p.selection("session-2", true, 1, false);
            p.at(132, "playlistRemove item-2 (the inserted one)");
            p.remove("session-2", "item-2");
            p.at(141, "stop");
            p.stop("session-2");
            p.at(151, "event channel closed");
            p.close("session-2");
            p.at(245, "SETUP audio stream (the song)");
            p.phone.setupAudio();
            p.at(801, "reverse session-3");
            p.reverse("session-3");
            p.at(814, "play item-3 from share 0");
            p.play("session-3", "item-3", null, null);
            p.at(849, "selectedMediaArray");
            p.selection("session-3", false, 0, true);
            p.at(893, "end times and rate 1");
            p.noTimes("session-3");
            p.rate("session-3", 1);
            p.at(1_296, "artwork");
            p.phone.setArtwork(new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff, 0x00});
            p.at(1_351, "playlistRemove item-3 (still loading)");
            p.remove("session-3", "item-3");
            p.at(1_362, "track information");
            p.phone.setTrackInfo("Song", "Artist", "");
            p.at(1_366, "rate 1");
            p.rate("session-3", 1);
            p.at(1_378, "playlistInsert item-4");
            p.insert("session-3", "item-4");
            p.at(1_390, "scrub 0");
            p.scrub("session-3", 0);
            p.at(1_402, "mediaCharacteristics []");
            p.property("session-3", "mediaCharacteristicsForPreferredCustomMediaSelectionSchemes",
                    new ArrayList<>());
            p.at(1_411, "selectedMediaArray soun p1 + sbtl");
            p.selection("session-3", true, 1, false);
            p.at(1_426, "playlistRemove item-4 (the inserted one)");
            p.remove("session-3", "item-4");
            p.at(1_437, "stop");
            p.stop("session-3");
            p.at(1_451, "event channel closed");
            p.close("session-3");
            p.at(3_994, "reverse session-4 (song to video)");
            p.reverse("session-4");
            p.at(4_007, "play item-5 from 0.135928");
            p.play("session-4", "item-5", 0.135928, 0.0);
            p.at(4_031, "end times and rate 1");
            p.noTimes("session-4");
            p.rate("session-4", 1);
            p.at(5_048, "the player plays");
            p.playback.report("item-5", PlaybackStatus.PLAYING);
            p.at(5_882, "TEARDOWN of the audio stream");
            p.phone.teardownStreams();
            p.at(6_992, "playlistRemove item-5 (video to song)");
            p.remove("session-4", "item-5");
            p.at(7_012, "rate 1");
            p.rate("session-4", 1);
            p.at(7_020, "playlistInsert item-6");
            p.insert("session-4", "item-6");
            p.at(7_032, "scrub 1.713095");
            p.scrub("session-4", 1.713095);
            p.at(7_049, "mediaCharacteristics []");
            p.property("session-4", "mediaCharacteristicsForPreferredCustomMediaSelectionSchemes",
                    new ArrayList<>());
            p.at(7_063, "selectedMediaArray soun p1 + sbtl");
            p.selection("session-4", true, 1, false);
            p.at(7_074, "playlistRemove item-6 (the inserted one)");
            p.remove("session-4", "item-6");
            p.at(7_083, "stop");
            p.stop("session-4");
            p.at(7_094, "event channel closed");
            p.close("session-4");
            p.at(7_192, "SETUP audio stream (the song)");
            p.phone.setupAudio();
            p.at(11_164, "reverse session-5 (song to video)");
            p.reverse("session-5");
            p.at(11_174, "play item-7 from 3.064665");
            p.play("session-5", "item-7", 3.064665, 0.0);
            p.at(11_197, "end times and rate 1");
            p.noTimes("session-5");
            p.rate("session-5", 1);
            p.at(12_115, "the player plays");
            p.playback.report("item-7", PlaybackStatus.PLAYING);
            p.at(12_997, "TEARDOWN of the audio stream");
            p.phone.teardownStreams();
            p.at(14_876, "playlistRemove item-7 (video to song)");
            p.remove("session-5", "item-7");
            p.at(14_891, "rate 1");
            p.rate("session-5", 1);
            p.at(14_902, "playlistInsert item-8");
            p.insert("session-5", "item-8");
            p.at(14_910, "scrub 5.342477");
            p.scrub("session-5", 5.342477);
            p.at(14_923, "mediaCharacteristics []");
            p.property("session-5", "mediaCharacteristicsForPreferredCustomMediaSelectionSchemes",
                    new ArrayList<>());
            p.at(14_932, "selectedMediaArray soun p1 + sbtl");
            p.selection("session-5", true, 1, false);
            p.at(14_942, "playlistRemove item-8 (the inserted one)");
            p.remove("session-5", "item-8");
            p.at(14_952, "stop");
            p.stop("session-5");
            p.at(14_964, "event channel closed");
            p.close("session-5");
            p.at(15_042, "SETUP audio stream (the song)");
            p.phone.setupAudio();
            p.verify();
        }
    }

    // ---- Passages D and E: 22:51:00.400 is 0; E at 22:56:09.432 ---------------------------

    private void passagesDandE(long appDelayMs) throws Exception {
        try (Passage p = new Passage("DE", appDelayMs)) {
            p.begin();
            p.at(34, "SETUP of the session, RECORD");
            p.phoneSession();
            p.at(757, "reverse session-6");
            p.reverse("session-6");
            p.at(769, "play item-9 from 102.856624188");
            p.play("session-6", "item-9", 102.856624188, 0.36414834856987);
            p.at(786, "selectedMediaArray");
            p.selection("session-6", false, 0, true);
            p.at(803, "end times and rate 1");
            p.noTimes("session-6");
            p.rate("session-6", 1);
            p.at(4_084, "the player plays (HOME follows in the app at 12175)");
            p.playback.report("item-9", PlaybackStatus.PLAYING);
            // 20 s of playback in the card, compressed: the core is told nothing meanwhile.
            p.at(6_000, "playlistRemove item-9 (next; 24499 in the log)");
            p.remove("session-6", "item-9");
            p.at(6_016, "stop");
            p.stop("session-6");
            p.at(6_027, "event channel closed");
            p.close("session-6");
            p.at(6_588, "reverse session-7");
            p.reverse("session-7");
            p.at(6_602, "play item-10 from share 0");
            p.play("session-7", "item-10", null, null);
            p.at(6_619, "mediaCharacteristics []");
            p.property("session-7", "mediaCharacteristicsForPreferredCustomMediaSelectionSchemes",
                    new ArrayList<>());
            p.at(6_650, "selectedMediaArray soun p0 + sbtl");
            p.selection("session-7", true, 0, true);
            p.at(6_658, "end times and rate 1");
            p.noTimes("session-7");
            p.rate("session-7", 1);
            p.at(7_821, "the player plays");
            p.playback.report("item-10", PlaybackStatus.PLAYING);
            // E: the clip ends in the card (22:56:09.432), compressed to 10 000 here.
            p.at(10_000, "E: the clip reached its end");
            p.playback.report("item-10", PlaybackStatus.ENDED);
            p.at(10_081, "E: playlistRemove item-10");
            p.remove("session-7", "item-10");
            p.at(10_090, "E: stop");
            p.stop("session-7");
            p.at(10_103, "E: event channel closed");
            p.close("session-7");
            p.at(10_431, "E: SETUP audio stream (the song)");
            p.phone.setupAudio();
            p.verify();
        }
    }

    @Test public void passageFClosesTheSessionWhenAnotherAppKeepsTheSound() throws Exception {
        try (Passage p = new Passage("F", 20)) {
            p.phoneSession();
            p.reverse("session-f");
            p.play("session-f", "item-f", 0.0, 0.0);
            Thread.sleep(300);
            p.playback.report("item-f", PlaybackStatus.PLAYING);
            SessionInfo target = p.collected.sessions().get(0);
            p.receiver.stopPlayback(target);
            p.receiver.closeSession(target);
            assertTrue(p.collected.awaitEvent("closed Phone", 5_000));
            assertTrue(p.phone.awaitClosedByReceiver(5_000));
            assertNotNull(p.s("session-f").awaitEvent(PlaybackTest.state("stopped"), 5_000));
            assertEquals(1, p.playback.listeners.size());
            assertTrue(target.over());
        }
    }

    @Test public void passageAWithAFreeMainThread() throws Exception { passageA(20); }

    @Test public void passageAWithABusyMainThread() throws Exception { passageA(150); }

    @Test public void passageBWithAFreeMainThread() throws Exception { passageB(20); }

    @Test public void passageBWithABusyMainThread() throws Exception { passageB(150); }

    @Test public void passagesDandEWithAFreeMainThread() throws Exception { passagesDandE(20); }
}
