package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static tv.mooncast.receiver.airplay.TrackInfoReaderTest.item;
import static tv.mooncast.receiver.airplay.TrackInfoReaderTest.join;
import static tv.mooncast.receiver.airplay.TrackInfoReaderTest.listing;

import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import tv.mooncast.receiver.protocol.BplistCodec;

public final class VideoMetadataTest {
    private static final String YOUTUBE = "com.google.ios.youtube";
    private static final String YOUTUBE_MUSIC = "com.google.ios.youtubemusic";
    private static final String X = "com.atebits.Tweetie2";
    private static final String RTSP_DEVICE = "02:00:5e:10:00:01";
    private static final String VIDEO_DEVICE = "0x02005e100001";
    private static final String OTHER_DEVICE = "0x02005e100002";
    private static final byte[] EMPTY = {};
    private static final long FIRST_TIME = 10_000;
    private static final TrackInfo DESCRIPTION = new TrackInfo("Sample clip", "Sample channel", "");

    @Test public void anUnanchoredTitleAndChannelArriveDuringVideo() throws Exception {
        try (Trial trial = new Trial(); Socket audio = trial.connect(); Socket media = trial.connect()) {
            session(audio, RTSP_DEVICE);
            startAudio(audio);
            play(media, "video", VIDEO_DEVICE, YOUTUBE);

            describe(audio, "Sample clip", "Sample channel");

            assertEquals(List.of(new Update(trial.plays.get(0), DESCRIPTION)), trial.updates);
        }
    }

    @Test public void aPlayStartsWithTheLastTitleAndChannelReceivedJustBeforeIt() throws Exception {
        try (Trial trial = new Trial(); Socket audio = trial.connect(); Socket media = trial.connect()) {
            session(audio, RTSP_DEVICE);
            startAudio(audio);
            describe(audio, "Previous sample clip", "Previous sample channel");
            describe(audio, "Sample clip", "Sample channel");
            assertEquals(List.of(), trial.updates);

            play(media, "video", VIDEO_DEVICE, YOUTUBE_MUSIC);

            assertEquals(List.of(new Update(trial.plays.get(0), DESCRIPTION)), trial.updates);
        }
    }

    @Test public void anEarlierRtpTimestampDoesNotPreventTheLatestTitleFromWinning()
            throws Exception {
        try (Trial trial = new Trial(); Socket audio = trial.connect(); Socket media = trial.connect()) {
            session(audio, RTSP_DEVICE);
            startAudio(audio);
            flush(audio, FIRST_TIME);
            play(media, "video", VIDEO_DEVICE, YOUTUBE);
            describeAt(audio, FIRST_TIME, "Previous sample clip", "Previous sample channel");

            describeAt(audio, FIRST_TIME - 1, "Sample clip", "Sample channel");

            PlaybackListener video = trial.plays.get(0);
            assertEquals(List.of(new Update(video,
                    new TrackInfo("Previous sample clip", "Previous sample channel", "")),
                    new Update(video, DESCRIPTION)), trial.updates);
        }
    }

    @Test public void videoMetadataLeavesTheMusicDescriptionInPlaceUntilMusicReturns()
            throws Exception {
        try (Trial trial = new Trial(); Socket audio = trial.connect(); Socket media = trial.connect()) {
            session(audio, RTSP_DEVICE);
            startAudio(audio);
            describe(audio, "Synthetic track", "Synthetic artist");
            TrackInfo music = new TrackInfo("Synthetic track", "Synthetic artist", "Sample album");
            assertEquals(List.of(music), trial.audioTracks);
            play(media, "video", VIDEO_DEVICE, YOUTUBE);
            describe(audio, "Sample clip", "Sample channel");

            assertEquals(List.of(music), trial.audioTracks);
            PlaybackListener video = trial.plays.get(0);
            assertEquals(new Update(video, DESCRIPTION), trial.updates.get(trial.updates.size() - 1));

            http(media, "stop", "video", VIDEO_DEVICE, EMPTY, 200);
            describe(audio, "Next synthetic track", "Next synthetic artist");
            assertEquals(List.of(music,
                    new TrackInfo("Next synthetic track", "Next synthetic artist", "Sample album")),
                    trial.audioTracks);
        }
    }

    @Test public void aNewAudioStreamOnTheSameConnectionDescribesTheNextVideo()
            throws Exception {
        try (Trial trial = new Trial(); Socket audio = trial.connect(); Socket media = trial.connect()) {
            session(audio, RTSP_DEVICE);
            startAudio(audio);
            play(media, "video", VIDEO_DEVICE, YOUTUBE);
            assertEquals(List.of(), trial.updates);

            startAudio(audio);
            describe(audio, "Sample clip", "Sample channel");
            play(media, "video", VIDEO_DEVICE, YOUTUBE);

            assertEquals(List.of(new Update(trial.plays.get(1), DESCRIPTION)), trial.updates);
        }
    }

    @Test public void titleAndChannelCanArriveSeparatelyBeforePlay() throws Exception {
        try (Trial trial = new Trial(); Socket audio = trial.connect(); Socket media = trial.connect()) {
            session(audio, RTSP_DEVICE);
            startAudio(audio);
            flush(audio, FIRST_TIME);
            dmapAt(audio, FIRST_TIME, item("minm", "Sample clip"));
            dmapAt(audio, FIRST_TIME, item("asar", "Sample channel"));
            assertEquals(List.of(), trial.updates);

            play(media, "music-video", VIDEO_DEVICE, YOUTUBE_MUSIC);
            PlaybackListener first = trial.plays.get(0);
            assertEquals(List.of(new Update(first, DESCRIPTION)), trial.updates);
            describeAt(audio, FIRST_TIME, "Sample clip", "Sample channel");
            assertEquals(List.of(new Update(first, DESCRIPTION)), trial.updates);
        }
    }

    @Test public void youtubeTitleAndChannelArriveAfterPlayAndLateFlush() throws Exception {
        try (Trial trial = new Trial(); Socket audio = trial.connect(); Socket media = trial.connect()) {
            session(audio, RTSP_DEVICE);
            startAudio(audio);
            play(media, "video", VIDEO_DEVICE, YOUTUBE);
            assertEquals(List.of(), trial.updates);

            flush(audio, FIRST_TIME);
            describeAt(audio, FIRST_TIME, "Sample clip", "Sample channel");
            assertEquals(List.of(new Update(trial.plays.get(0), DESCRIPTION)), trial.updates);
            assertEquals(List.of(), trial.audioTracks);
        }
    }

    @Test public void anInterveningFlushKeepsTheEarlyDescriptionForPlay() throws Exception {
        try (Trial trial = new Trial(); Socket audio = trial.connect(); Socket media = trial.connect()) {
            session(audio, RTSP_DEVICE);
            startAudio(audio);
            flush(audio, FIRST_TIME);
            describeAt(audio, FIRST_TIME, "Sample clip", "Sample channel");
            flush(audio, FIRST_TIME + 1);
            play(media, "music-video", VIDEO_DEVICE, YOUTUBE_MUSIC);
            assertEquals(List.of(new Update(trial.plays.get(0), DESCRIPTION)), trial.updates);
            assertEquals(List.of(new TrackInfo("Sample clip", "Sample channel", "Sample album")),
                    trial.audioTracks);
        }
    }

    @Test public void aTitleIsKeptForFiveSecondsBeforePlay() {
        VideoMetadataSource source = new VideoMetadataSource();
        TrackInfoReader.Reading reading = TrackInfoReader.read(listing(
                item("minm", "Sample clip"), item("asar", "Sample channel")));
        long fiveSeconds = TimeUnit.SECONDS.toNanos(5);

        source.rememberForMusic(reading, 0, null);
        assertEquals(new VideoMetadataSource.Heading(DESCRIPTION, null),
                source.takeHeading(fiveSeconds, 0));

        source.rememberForMusic(reading, fiveSeconds, null);
        assertNull(source.takeHeading(2 * fiveSeconds + 1, 0));

        source.rememberForVideo(reading, fiveSeconds, 1);
        assertNull(source.takeHeading(2 * fiveSeconds + 1, 1));

        source.rememberForVideo(reading, fiveSeconds, 1);
        assertNull(source.takeHeading(2 * fiveSeconds, 2));
    }

    @Test public void theFirstPlayConsumesTheEarlyDescriptionRegardlessOfTheApp() throws Exception {
        try (Trial trial = new Trial(); Socket audio = trial.connect(); Socket media = trial.connect()) {
            session(audio, RTSP_DEVICE);
            startAudio(audio);
            flush(audio, FIRST_TIME);
            describeAt(audio, FIRST_TIME, "Sample clip", "Sample channel");
            play(media, "other-video", VIDEO_DEVICE, X);
            play(media, "music-video", VIDEO_DEVICE, YOUTUBE_MUSIC);
            assertEquals(List.of(new Update(trial.plays.get(0), DESCRIPTION)), trial.updates);
            assertEquals(List.of(new TrackInfo("Sample clip", "Sample channel", "Sample album")),
                    trial.audioTracks);
        }
    }

    @Test public void anExplicitClearAtANewTimestampInvalidatesTheEarlyHeading() throws Exception {
        try (Trial trial = new Trial(); Socket audio = trial.connect(); Socket media = trial.connect()) {
            session(audio, RTSP_DEVICE);
            startAudio(audio);
            flush(audio, FIRST_TIME);
            describeAt(audio, FIRST_TIME, "Sample clip", "Sample channel");
            dmapAt(audio, FIRST_TIME + 1, item("minm", ""), item("asar", ""));
            play(media, "music-video", VIDEO_DEVICE, YOUTUBE_MUSIC);
            assertEquals(List.of(), trial.updates);
        }
    }

    @Test public void aStoppedVideoDoesNotBlockMetadataForTheNextVideo()
            throws Exception {
        try (Trial trial = new Trial(); Socket audio = trial.connect(); Socket media = trial.connect()) {
            session(audio, RTSP_DEVICE);
            startAudio(audio);
            play(media, "first-video", VIDEO_DEVICE, YOUTUBE);
            http(media, "stop", "first-video", VIDEO_DEVICE, EMPTY, 200);
            flush(audio, FIRST_TIME);
            play(media, "second-video", VIDEO_DEVICE, YOUTUBE);
            describeAt(audio, FIRST_TIME, "Sample clip", "Sample channel");
            assertEquals(List.of(new Update(trial.plays.get(1), DESCRIPTION)), trial.updates);
        }
    }

    @Test public void titleAndChannelArriveAfterPlayAndSurviveAudioTeardownAndReplay()
            throws Exception {
        try (Trial trial = new Trial(); Socket audio = trial.connect();
                Socket reverse = trial.connect(); Socket media = trial.connect()) {
            session(audio, RTSP_DEVICE);
            startAudio(audio);
            flush(audio, 0xffff_fff0L);
            http(reverse, "reverse", "first", VIDEO_DEVICE, EMPTY, 101);
            play(media, "first", VIDEO_DEVICE, YOUTUBE);
            PlaybackListener first = trial.plays.get(0);
            assertEquals(List.of(), trial.updates);

            rtsp(audio, "SET_PARAMETER", "text/parameters", ascii("progress: 1/2/3\r\n"));
            rtsp(audio, "SET_PARAMETER", "image/jpeg",
                    new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff, 0});
            describeAt(audio, 15, "Sample clip", "Sample channel");
            teardownAudio(audio);
            describeAt(audio, 16, "Late clip", "Late channel");
            TrackInfo late = new TrackInfo("Late clip", "Late channel", "");
            assertEquals(List.of(new Update(first, DESCRIPTION), new Update(first, late)),
                    trial.updates);
            assertEquals(List.of(), trial.audioTracks);

            first.onPlaybackStatus(PlaybackStatus.ENDED);
            http(media, "rate?value=1", "first", VIDEO_DEVICE, EMPTY, 200);
            PlaybackListener replay = trial.plays.get(1);
            assertNotSame(first, replay);
            assertEquals(List.of(new Update(first, DESCRIPTION), new Update(first, late),
                    new Update(replay, late)), trial.updates);
        }
    }

    @Test public void aNewTitleCanReachAReplayedVideoWhileItsAudioStreamRemainsOpen()
            throws Exception {
        try (Trial trial = new Trial(); Socket audio = trial.connect(); Socket media = trial.connect()) {
            session(audio, RTSP_DEVICE);
            startAudio(audio);
            play(media, "video", VIDEO_DEVICE, YOUTUBE);
            describe(audio, "Sample clip", "Sample channel");
            PlaybackListener original = trial.plays.get(0);
            original.onPlaybackStatus(PlaybackStatus.ENDED);
            http(media, "rate?value=1", "video", VIDEO_DEVICE, EMPTY, 200);
            PlaybackListener replay = trial.plays.get(1);

            describe(audio, "Next sample clip", "Next sample channel");

            assertEquals(List.of(new Update(original, DESCRIPTION), new Update(replay, DESCRIPTION),
                    new Update(replay, new TrackInfo("Next sample clip", "Next sample channel", ""))),
                    trial.updates);
        }
    }

    @Test public void channelAndTitleAreIndependentAndOnlyExplicitEmptyFieldsClearThem()
            throws Exception {
        try (Trial trial = new Trial(); Socket audio = trial.connect();
                Socket media = trial.connect()) {
            session(audio, RTSP_DEVICE);
            startAudio(audio);
            flush(audio, FIRST_TIME);
            play(media, "video", VIDEO_DEVICE, YOUTUBE);
            PlaybackListener video = trial.plays.get(0);
            dmapAt(audio, FIRST_TIME, item("asal", "Not a channel"));
            dmapAt(audio, FIRST_TIME, item("asar", " Sample\nchannel "));
            dmapAt(audio, FIRST_TIME, item("minm", "Sample clip"));
            dmapAt(audio, FIRST_TIME, item("caps", new byte[] {3}));
            dmapAt(audio, FIRST_TIME, item("asal", "Not a channel"));
            dmapAt(audio, FIRST_TIME, item("mper", new byte[8]));
            dmapAt(audio, FIRST_TIME, join(item("minm", "Truncated clip"), new byte[] {1}));
            dmapAt(audio, FIRST_TIME, item("asar", ""));
            dmapAt(audio, FIRST_TIME, item("asar", ""));
            assertEquals(List.of(new Update(video, new TrackInfo("", "Sample channel", "")),
                    new Update(video, DESCRIPTION),
                    new Update(video, new TrackInfo("Sample clip", "", ""))), trial.updates);
        }
    }

    @Test public void aRecentDescriptionPassesToTheNextPlayOnlyOnce()
            throws Exception {
        try (Trial trial = new Trial(); Socket audio = trial.connect(); Socket media = trial.connect()) {
            session(audio, RTSP_DEVICE);
            startAudio(audio);
            play(media, "same-session", VIDEO_DEVICE, YOUTUBE);
            describe(audio, "Sample clip", "Sample channel");
            play(media, "same-session", VIDEO_DEVICE, YOUTUBE);
            PlaybackListener first = trial.plays.get(0);
            PlaybackListener second = trial.plays.get(1);
            assertEquals(List.of(new Update(first, DESCRIPTION), new Update(second, DESCRIPTION)),
                    trial.updates);

            play(media, "same-session", VIDEO_DEVICE, YOUTUBE);
            describe(audio, "Next sample clip", "Next sample channel");

            assertEquals(List.of(new Update(first, DESCRIPTION), new Update(second, DESCRIPTION),
                    new Update(trial.plays.get(2), new TrackInfo("Next sample clip",
                            "Next sample channel", ""))), trial.updates);
            assertEquals(List.of(), trial.audioTracks);
        }
    }

    @Test public void anEarlyDescriptionCannotCrossToAnotherSender() throws Exception {
        try (Trial trial = new Trial(); Socket audio = trial.connect(); Socket media = trial.connect()) {
            session(audio, RTSP_DEVICE);
            startAudio(audio);
            describe(audio, "Synthetic track", "Synthetic artist");

            play(media, "foreign", OTHER_DEVICE, YOUTUBE);

            assertEquals(List.of(), trial.updates);
            assertEquals(List.of(new TrackInfo("Synthetic track", "Synthetic artist",
                    "Sample album")), trial.audioTracks);
        }
    }

    @Test public void replacingTheAudioStreamDiscardsItsEarlyDescription()
            throws Exception {
        try (Trial trial = new Trial(); Socket audio = trial.connect();
                Socket media = trial.connect()) {
            session(audio, RTSP_DEVICE);
            startAudio(audio);
            describe(audio, "Previous synthetic track", "Previous synthetic artist");

            startAudio(audio);
            play(media, "video", VIDEO_DEVICE, YOUTUBE);
            assertEquals(List.of(), trial.updates);
            describe(audio, "Sample clip", "Sample channel");
            assertEquals(List.of(new Update(trial.plays.get(0), DESCRIPTION)), trial.updates);
        }
    }

    @Test public void aVideoThatStopsBeforeAnyHeadingCannotClaimTheNextMusicTrack()
            throws Exception {
        try (Trial trial = new Trial(); Socket audio = trial.connect();
                Socket media = trial.connect()) {
            session(audio, RTSP_DEVICE);
            startAudio(audio);
            flush(audio, FIRST_TIME);
            play(media, "video-over-music", VIDEO_DEVICE, YOUTUBE);
            dmapAt(audio, FIRST_TIME, item("minm", ""), item("asar", ""));
            http(media, "stop", "video-over-music", VIDEO_DEVICE, EMPTY, 200);
            describeAt(audio, FIRST_TIME, "Synthetic track", "Synthetic artist");

            assertEquals(List.of(), trial.updates);
            assertEquals(List.of(new TrackInfo("Synthetic track", "Synthetic artist",
                    "Sample album")), trial.audioTracks);
        }
    }

    @Test public void theMusicTitleReturnsAfterAnEarlyVideoTitleIsClaimed() throws Exception {
        try (Trial trial = new Trial(); Socket audio = trial.connect(); Socket media = trial.connect()) {
            session(audio, RTSP_DEVICE);
            startAudio(audio);
            describe(audio, "Synthetic track", "Synthetic artist");
            TrackInfo music = new TrackInfo("Synthetic track", "Synthetic artist", "Sample album");
            describe(audio, "Sample clip", "Sample channel");

            play(media, "video", VIDEO_DEVICE, YOUTUBE);
            http(media, "stop", "video", VIDEO_DEVICE, EMPTY, 200);

            assertEquals(List.of(new Update(trial.plays.get(0), DESCRIPTION)), trial.updates);
            assertEquals(music, trial.audioTracks.get(trial.audioTracks.size() - 1));
            describe(audio, "Next synthetic track", "Next synthetic artist");
            assertEquals(new TrackInfo("Next synthetic track", "Next synthetic artist",
                    "Sample album"), trial.audioTracks.get(trial.audioTracks.size() - 1));
        }
    }

    @Test public void aSplitAndCorrectedVideoHeadingDoesNotBecomeTheMusicTrack() throws Exception {
        try (Trial trial = new Trial(); Socket audio = trial.connect(); Socket media = trial.connect()) {
            session(audio, RTSP_DEVICE);
            startAudio(audio);
            describe(audio, "Synthetic track", "Synthetic artist");
            TrackInfo music = new TrackInfo("Synthetic track", "Synthetic artist", "Sample album");
            dmap(audio, item("minm", "Sample clip"));
            dmap(audio, item("asar", "Sample channel"));
            describe(audio, "Sample clip", "Sample channel");
            describe(audio, "Sample clip", "Corrected channel");
            dmap(audio, item("asar", "Final channel"));

            play(media, "video", VIDEO_DEVICE, YOUTUBE);
            http(media, "stop", "video", VIDEO_DEVICE, EMPTY, 200);

            TrackInfo corrected = new TrackInfo("Sample clip", "Final channel", "");
            assertEquals(List.of(new Update(trial.plays.get(0), corrected)), trial.updates);
            assertEquals(music, trial.audioTracks.get(trial.audioTracks.size() - 1));
        }
    }

    private static void play(Socket media, String session, String device, String app)
            throws IOException {
        http(media, "play", session, device,
                ascii("Content-Location: https://example.test/video.mp4\r\n"
                        + "clientBundleID: " + app + "\r\n"), 200);
    }

    private static void http(Socket socket, String path, String session, String device, byte[] body,
            int status) throws IOException {
        assertEquals(status, TestReceiver.exchange(socket, "POST /" + path + " HTTP/1.1\r\n"
                + "X-Apple-Session-ID: " + session + "\r\n"
                + "X-Apple-Device-ID: " + device + "\r\n"
                + "X-Apple-Purpose: event\r\n", body));
    }

    private static void session(Socket audio, String device) throws Exception {
        plist(audio, "SETUP", Map.of("deviceID", device));
    }

    private static void startAudio(Socket audio) throws Exception {
        plist(audio, "SETUP", Map.of("streams", List.of(Map.of("type", 96L, "ct", 1L))));
    }

    private static void teardownAudio(Socket audio) throws Exception {
        plist(audio, "TEARDOWN", Map.of("streams", List.of(Map.of("type", 96L))));
    }

    private static void plist(Socket audio, String method, Map<String, Object> body)
            throws Exception {
        rtsp(audio, method, "application/x-apple-binary-plist", BplistCodec.write(body));
    }

    private static void describe(Socket audio, String title, String channel) throws IOException {
        dmap(audio, item("minm", title), item("asar", channel), item("asal", "Sample album"));
    }

    private static void dmap(Socket audio, byte[]... items) throws IOException {
        rtsp(audio, "SET_PARAMETER", "application/x-dmap-tagged", listing(items));
    }

    private static void flush(Socket audio, long timestamp) throws IOException {
        rtsp(audio, "FLUSH", "", EMPTY, "RTP-Info: rtptime=" + timestamp + "\r\n");
    }

    private static void describeAt(Socket audio, long timestamp, String title, String channel)
            throws IOException {
        dmapAt(audio, timestamp, item("minm", title), item("asar", channel),
                item("asal", "Sample album"));
    }

    private static void dmapAt(Socket audio, long timestamp, byte[]... items) throws IOException {
        rtsp(audio, "SET_PARAMETER", "application/x-dmap-tagged", listing(items),
                "RTP-Info: rtptime=" + timestamp + "\r\n");
    }

    private static void rtsp(Socket audio, String method, String type, byte[] body)
            throws IOException {
        rtsp(audio, method, type, body, "");
    }

    private static void rtsp(Socket audio, String method, String type, byte[] body, String headers)
            throws IOException {
        assertEquals(200, TestReceiver.exchange(audio, method + " rtsp://example.test/1 RTSP/1.0\r\n"
                + "CSeq: 1\r\nContent-Type: " + type + "\r\n" + headers, body));
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private record Update(PlaybackListener video, TrackInfo metadata) {}

    private static final class Trial implements AutoCloseable, PlaybackSink, MediaSink {
        final List<PlaybackListener> plays = new CopyOnWriteArrayList<>();
        final List<Update> updates = new CopyOnWriteArrayList<>();
        final List<TrackInfo> audioTracks = new CopyOnWriteArrayList<>();
        private final AirPlayReceiver receiver = new AirPlayReceiver(ReceiverConfig
                .builder("Test", ReceiverIdentity.generate()).bindAddress(TestReceiver.LOOPBACK)
                .controlPort(0).mediaPlayback(true).build(), this, this);

        Trial() throws IOException { receiver.start(); }

        Socket connect() throws IOException {
            Socket socket = new Socket(TestReceiver.LOOPBACK, receiver.port());
            socket.setSoTimeout(5_000);
            return socket;
        }

        @Override public void close() { receiver.close(); }

        @Override public void onPlay(PlaybackRequest request, PlaybackListener listener) {
            plays.add(listener);
        }

        @Override public void onVideoMetadata(PlaybackListener video, TrackInfo metadata) {
            updates.add(new Update(video, metadata));
        }

        @Override public boolean onSessionCovered(SessionInfo session, boolean sound, long cover) {
            return true;
        }

        @Override public void onTrackInfo(TrackInfo track) { audioTracks.add(track); }
        @Override public void onSessionOpened(SessionInfo session) {}
        @Override public void onSessionClosed(SessionInfo session) {}
        @Override public void onVideoFormat(VideoFormat format) {}
        @Override public void onVideoFrame(VideoFrame frame) {}
        @Override public void onVideoClosed() {}
        @Override public void onAudioFormat(AudioFormat format) {}
        @Override public void onAudioFrame(AudioFrame frame) {}
        @Override public void onAudioFlush() {}
        @Override public void onAudioClosed() {}
        @Override public void onVolume(double decibels) {}
        @Override public void onSeek(double positionSeconds) {}
        @Override public void onRate(double rate) {}
        @Override public void onMuted(boolean muted) {}
        @Override public void onStop() {}
        @Override public void onPhoto(Photo photo) {}
        @Override public void onPhotoCleared() {}
        @Override public PlaybackState playbackState() { return PlaybackState.NOT_READY; }
    }
}
