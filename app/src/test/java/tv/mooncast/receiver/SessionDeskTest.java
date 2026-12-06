package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.SenderClock;
import tv.mooncast.receiver.airplay.TestSessions;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.media.KeptScreen;
import tv.mooncast.receiver.media.MainThread;
import tv.mooncast.receiver.media.MediaPresenter;
import tv.mooncast.receiver.media.PlayerProgress;
import tv.mooncast.receiver.music.AwaitedSound;
import tv.mooncast.receiver.music.MusicFace;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.SoundFocus;
import tv.mooncast.receiver.playback.PlaybackSink;
import tv.mooncast.receiver.playback.AudioPosition;
import tv.mooncast.receiver.playback.AudioRenderer;
import tv.mooncast.receiver.playback.PlaybackDelay;
import tv.mooncast.receiver.playback.PlaybackStats;
import tv.mooncast.receiver.playback.VideoPlaybackException;
import tv.mooncast.receiver.volume.VolumeNotice;
import tv.mooncast.receiver.volume.VolumeShown;

/**
 * The session in progress as the app follows it, which the service held until it went past
 * 600 lines: the order in which a session that opens or ends is told to the service, the
 * line of the measures, what no longer runs once the service ends, the silences of the
 * sound and the volume a sender sets.
 */
public class SessionDeskTest {
    /** A main thread the test runs by hand: what is posted waits until time passes. */
    private static final class HandThread implements MainThread {
        private static final class Waiting {
            final long atMs;
            final Runnable task;

            Waiting(long atMs, Runnable task) {
                this.atMs = atMs;
                this.task = task;
            }
        }

        private final List<Waiting> waiting = new ArrayList<>();
        private long nowMs;

        @Override public void post(Runnable task) { postDelayed(task, 0); }

        @Override public void postDelayed(Runnable task, long delayMs) {
            waiting.add(new Waiting(nowMs + delayMs, task));
        }

        @Override public void removeCallbacks(Runnable task) {
            waiting.removeIf(entry -> entry.task == task);
        }

        @Override public long nowMs() { return nowMs; }

        /** Lets {@code millis} pass, running all that comes due, also what is posted meanwhile. */
        void pass(long millis) {
            long until = nowMs + millis;
            while (true) {
                Waiting next = null;
                for (Waiting entry : waiting) {
                    if (entry.atMs <= until && (next == null || entry.atMs < next.atMs)) {
                        next = entry;
                    }
                }
                if (next == null) break;
                waiting.remove(next);
                nowMs = Math.max(nowMs, next.atMs);
                next.task.run();
            }
            nowMs = until;
        }
    }

    /** A mirror screen that does nothing. */
    private static final class Mirror implements ReceiverService.Screen {
        @Override public void onPictureSize(int width, int height) {}

        @Override public void onSessionEnded() {}
    }

    private final HandThread thread = new HandThread();
    /** What the service and the cards are asked, in order. */
    private final List<String> asked = new ArrayList<>();
    private final List<SessionInfo> endTargets = new ArrayList<>();
    private final List<String> lines = new ArrayList<>();
    /** What the service was told of the silence of the sound, in order. */
    private final List<Boolean> silenced = new ArrayList<>();
    /** What a face of the volume was told, in order. */
    private final List<VolumeShown> faced = new ArrayList<>();
    /** What the cards lay for the music, null for a card they could not lay. */
    private NowPlaying.Screen musicCard;
    private int measured;
    private boolean musicDeviceAwake = true;
    private int videoPlaying;
    private Bitmap decodedCover;
    /** What shows the video or the photo of a sender holds the screen. */
    private boolean mediaHoldsScreen;
    private boolean mediaKeepsScreen;
    private boolean returnKeptScreen;
    private boolean returnsClosedMusic = true;
    /**
     * Each time the screen kept for the next video of a sender was to be given back: why, then
     * whether the clip of the music still covered the session, and whether the music heard
     * its sound, at that moment.
     */
    private final List<String> keptBack = new ArrayList<>();
    /** Where the presenter reads whether the mirror screen waits under the media. */
    private BooleanSupplier mirrorUnder;
    private BooleanSupplier sessionUnder;
    private BooleanSupplier sessionConnected;
    private SessionDesk desk;

    private final ReceiverLog log = new ReceiverLog() {
        @Override public void info(String message) { lines.add(message); }

        @Override public void warn(String message, Throwable cause) { lines.add(message); }
    };

    private final VolumeBoard volumes = new VolumeBoard(new WhileInFront.Timer() {
        @Override public void after(long delayMs, Runnable task) {
            thread.postDelayed(task, delayMs);
        }

        @Override public void cancel(Runnable task) { thread.removeCallbacks(task); }
    }, thread::nowMs, log);

    private final SessionDesk.Host host = new SessionDesk.Host() {
        @Override public boolean deviceAwake() { return musicDeviceAwake; }
        @Override public void onSession(boolean open) {
            asked.add("session " + open + " in session " + desk.inSession() + " from "
                    + desk.sender() + " after " + lines.size() + " lines");
        }

        @Override public void lookAtLifetime() { asked.add("lifetime"); }

        @Override public void picturesHidden(boolean hidden) { asked.add("hidden " + hidden); }

        @Override public void soundSilenced(boolean silent) { silenced.add(silent); }

        @Override public void endSession(SessionInfo target) {
            endTargets.add(target);
            asked.add("end on " + Thread.currentThread().getName());
        }
    };

    private final SessionDesk.Cards cards = new SessionDesk.Cards() {
        @Override public void openMirror() { asked.add("mirror"); }

        @Override public void openMusic() { asked.add("music"); }

        @Override public NowPlaying.Screen layMusicCard() {
            asked.add("music card");
            return musicCard;
        }
    };

    /** The audio focus of the device, which notes what it is asked in {@link #asked}. */
    private final SoundFocus.Platform platform = new SoundFocus.Platform() {
        @Override public boolean request() {
            asked.add("request");
            return true;
        }

        @Override public void abandon() { asked.add("abandon"); }
    };

    private final SharedFocus shared = new SharedFocus(platform, thread);

    public SessionDeskTest() {
        desk = new SessionDesk(thread, log, () -> "measures " + ++measured,
                new KeptScreen.Holder() {
                    @Override public boolean holdsScreen() { return mediaHoldsScreen; }

                    @Override public boolean keepsScreen() { return mediaKeepsScreen; }

                    @Override public boolean returnsClosedMusic() { return returnsClosedMusic; }

                    @Override public void giveKeptScreenBack(String why) {
                        keptBack.add(why + " | " + desk.musicLeftOverItsClip() + " | "
                                + desk.music().soundOpen());
                        if (returnKeptScreen) desk.onMediaShowing(false);
                    }

                    @Override public void picturesUnder(BooleanSupplier waits) {
                        mirrorUnder = waits;
                    }

                    @Override public void sessionConnected(BooleanSupplier alive) {
                        sessionConnected = alive;
                    }

                    @Override public void sessionUnder(BooleanSupplier alive) {
                        sessionUnder = alive;
                    }
                },
                () -> videoPlaying, volumes, shared.part(),
                image -> {
                    asked.add("cover read, main thread still waits");
                    return decodedCover;
                },
                () -> cards, host);
        volumes.read(faced::add);
    }

    @Test public void aPendingMusicCommandHasAnIdentifierFreeCauseLine() {
        desk.onMusicCommandUnavailable(MusicCommand.Result.BUSY, false);
        assertEquals(List.of("Music remote: a command is already in progress; no local action"),
                lines);
        assertTrue(silenced.isEmpty());
    }

    @Test public void aSenderCommandReplyIsDeliveredOnMainEvenWhenUnavailableImmediately() {
        open();
        List<MusicCommand.Result> replies = new ArrayList<>();
        desk.musicCommand(MusicCommand.PAUSE, replies::add);
        assertTrue("a core reply cannot call the music model on its network thread", replies.isEmpty());
        thread.pass(0);
        assertEquals(List.of(MusicCommand.Result.UNAVAILABLE), replies);
    }

    @Test public void theSoundIsToldEachOrderTheSenderTookBeforeTheMainThreadIs()
            throws Exception {
        LinkedBlockingQueue<MusicCommand> taken = new LinkedBlockingQueue<>();
        desk.onMusicOrders(taken::add);
        List<MusicCommand.Result> replies = new ArrayList<>();
        try (ServerSocket sender = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            desk.onSessionOpened(TestSessions.commandedAt(sender.getLocalPort()));
            thread.pass(0);
            for (String status : new String[] {"HTTP/1.1 204 OK", "HTTP/1.1 400 Refused"}) {
                Thread peer = new Thread(() -> {
                    try (Socket socket = sender.accept()) {
                        socket.getInputStream().read();
                        socket.getOutputStream().write((status + "\r\n\r\n")
                                .getBytes(StandardCharsets.US_ASCII));
                    } catch (IOException gone) {
                        // The test then finds no answer.
                    }
                }, "test-dacp");
                peer.start();
                replies.clear();
                desk.musicCommand(MusicCommand.PLAY, replies::add);
                if (status.contains("204")) {
                    assertEquals(MusicCommand.PLAY, taken.poll(5, TimeUnit.SECONDS));
                    assertTrue("the main thread has not looked yet", replies.isEmpty());
                }
                peer.join(5_000);
                for (int i = 0; i < 500 && replies.isEmpty(); i++) {
                    Thread.sleep(10);
                    thread.pass(0);
                }
                assertEquals(1, replies.size());
            }
            assertTrue("an order the sender refused is none", taken.isEmpty());
        }
    }

    @Test public void theMusicRemoteUsesTheDevicesActualSleepState() throws Exception {
        assertTrue(desk.musicDeviceAwake());
        musicDeviceAwake = false;
        assertFalse(desk.musicDeviceAwake());
        String service = new String(Files.readAllBytes(new File("src/main/java/tv/mooncast/receiver/"
                + "ReceiverService.java").toPath()), StandardCharsets.UTF_8);
        assertTrue(service.contains("return ReceiverService.this.deviceAwake();"));
    }

    @Test public void aPositionAcknowledgmentDoesNotTellTheSoundThatTheTrackMoved()
            throws Exception {
        LinkedBlockingQueue<MusicCommand> taken = new LinkedBlockingQueue<>();
        desk.onMusicOrders(taken::add);
        List<MusicCommand.Result> replies = new ArrayList<>();
        try (ServerSocket sender = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            sender.setSoTimeout(5_000);
            SessionInfo session = TestSessions.commandedAt(sender.getLocalPort());
            try {
                desk.onSessionOpened(session);
                thread.pass(0);
                desk.musicCommand(MusicCommand.position(30_000), replies::add);
                try (Socket socket = sender.accept()) {
                    socket.setSoTimeout(5_000);
                    assertTrue(socket.getInputStream().read() >= 0);
                    socket.getOutputStream().write("HTTP/1.1 200 OK\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
                }
                for (int i = 0; i < 500 && replies.isEmpty(); i++) {
                    Thread.sleep(10);
                    thread.pass(0);
                }
                assertEquals(List.of(MusicCommand.Result.ACKNOWLEDGED), replies);
                assertTrue("ResumeGate must receive only a confirmed move", taken.isEmpty());
            } finally {
                TestSessions.end(session);
            }
        }
    }

    private void open() {
        desk.onSessionOpened(TestSessions.of("iPhone"));
        thread.pass(0);
    }

    private long countOf(String prefix) {
        return lines.stream().filter(line -> line.startsWith(prefix)).count();
    }

    /** 1. The service hears of a session that opens once the session is there to read. */
    @Test public void aSessionThatOpensIsReadByTheServiceItTells() {
        desk.onSessionOpened(TestSessions.of("iPhone"));
        assertTrue("posted to the main thread", asked.isEmpty());
        thread.pass(0);
        assertTrue(desk.inSession());
        assertEquals("iPhone", desk.sender());
        assertEquals(List.of("session true in session true from iPhone after 0 lines",
                "lifetime"), asked);
    }

    /**
     * The screen of a video kept for what its sender hands over next is given back when its
     * session ends or another opens, once the screen is lent no longer: nothing is given back
     * to a session that is over. A song reopening hears its stream before the kept screen
     * returns, so an inactive previous song is not mistaken for the sound that is back.
     */
    @Test public void theScreenKeptForAVideoReturnsAfterTheSongHearsItsReopenedStream() {
        clipOfTheMusic();
        desk.onSoundOpened();
        thread.pass(0);
        assertEquals(List.of("the sound of its session is back | true | true"), keptBack);
        assertTrue(desk.music().soundOpen());

        clipOfTheMusic();
        desk.onSessionOpened(TestSessions.of("iPad"));
        thread.pass(0);
        assertEquals(List.of("another session opened | false | false"), keptBack);

        clipOfTheMusic();
        desk.onSessionClosed();
        thread.pass(0);
        assertEquals(List.of("its session ended | false | false"), keptBack);
    }

    @Test public void aLiveSessionKeepsItsVideoScreenOnlyWhileItsSongIsNotOpen() {
        assertNotNull(sessionUnder);
        assertFalse(sessionUnder.getAsBoolean());
        assertFalse(sessionConnected.getAsBoolean());
        open();
        assertTrue(sessionConnected.getAsBoolean());
        assertTrue(sessionUnder.getAsBoolean());
        desk.onSoundOpened();
        thread.pass(0);
        assertFalse("the song is already available", sessionUnder.getAsBoolean());
        assertTrue("an open song is still the same sender session",
                sessionConnected.getAsBoolean());
        desk.onSoundClosed();
        thread.pass(0);
        assertTrue("a closed sound is not a closed session", sessionUnder.getAsBoolean());
        desk.onSessionClosed();
        thread.pass(0);
        assertFalse(sessionUnder.getAsBoolean());
        assertFalse(sessionConnected.getAsBoolean());
    }

    @Test public void theFirstSongTakesTheKeptVideoScreenWithoutTheOpenDelay() {
        open();
        mediaKeepsScreen = true;
        desk.onSoundOpened();
        thread.pass(0);
        assertTrue(desk.music().soundOpen());
        assertEquals(1, asked.stream().filter("music"::equals).count());
        thread.pass(1_500);
        assertEquals("the delayed open does not ask a second time", 1,
                asked.stream().filter("music"::equals).count());
    }

    /** A session that only plays sound, covered by a video of its sender: the clip of its music. */
    private void clipOfTheMusic() {
        open();
        desk.onSessionCovered(true, 1);
        thread.pass(0);
        desk.onMediaShowing(true);
        assertTrue(desk.musicLeftOverItsClip());
        keptBack.clear();
    }

    /** The screen of a video is not kept over the mirror screen of its session. */
    @Test public void thePresenterReadsWhetherTheMirrorScreenWaitsUnderTheMedia() {
        open();
        assertFalse("nothing lent", mirrorUnder.getAsBoolean());
        desk.onPictureSize(1280, 720);
        thread.pass(0);
        assertFalse("nothing lent", mirrorUnder.getAsBoolean());
        desk.onSessionCovered(false, 1);
        thread.pass(0);
        assertTrue(mirrorUnder.getAsBoolean());
    }

    /** 2. A session that ends writes its measures, then tells the service, then the lifetime. */
    @Test public void aSessionThatEndsSaysItsMeasuresThenTellsTheService() {
        open();
        asked.clear();
        desk.onSessionClosed();
        thread.pass(0);
        assertEquals(1, countOf("Session ended: measures "));
        assertFalse(desk.inSession());
        assertNull(desk.sender());
        assertEquals(List.of("session false in session false from null after 1 lines",
                "lifetime"), asked);
    }

    /** 3. The line of the measures comes every five seconds of a session, and not after. */
    @Test public void theMeasuresComeEveryFiveSecondsOfASession() {
        open();
        thread.pass(4_999);
        assertEquals(0, countOf("measures "));
        thread.pass(1);
        assertEquals(1, countOf("measures "));
        thread.pass(5_000);
        assertEquals(2, countOf("measures "));
        desk.onSessionClosed();
        thread.pass(0);
        assertEquals(1, countOf("Session ended: "));
        thread.pass(20_000);
        assertEquals(2, countOf("measures "));
        assertEquals(3, lines.size());
    }

    /**
     * 4. Once the service ends, nothing that was posted runs any more. The session is
     * covered, so that the end of the cover would show the pictures again; the audio focus
     * is given up as the service does, so that a sound that opens would ask for it again;
     * and a video plays, which a volume set after the end would wait for.
     */
    @Test public void aSenderPauseReachesTheMusicClockOnTheMainThread() {
        open();
        Object generation = new Object();
        AudioPosition.Snapshot[] heard = {new AudioPosition.Snapshot(1000, 1000, 1, generation)};
        desk.onAudioPosition(() -> heard[0]);
        desk.onSoundOpened();
        desk.onTrackProgress(new tv.mooncast.receiver.airplay.TrackProgress(
                5_000, 60_000, System.nanoTime(), 1000, 1000));
        thread.pass(0);
        desk.onTrackPlaybackState(TrackPlaybackState.PAUSED);
        // The receiver thread only queued the state. The output can still move the clock
        // before the main thread handles the pause, even after the callback returned.
        heard[0] = new AudioPosition.Snapshot(6000, 1000, 2, generation);
        desk.music().tick(System.nanoTime(), true);
        assertEquals("pause waits for the main thread", 10_000, desk.music().positionMs());
        thread.pass(0);
        heard[0] = new AudioPosition.Snapshot(11000, 1000, 3, generation);
        desk.music().tick(System.nanoTime(), true);
        assertEquals(10_000, desk.music().positionMs());
    }

    @Test public void aSeekProgressCapturesTheAudioEdgeBeforeWaitingOnTheMainThread() throws Exception {
        assertTrue("capture the seek edge on the receiver thread",
                between(source("SessionDesk.java"), "void onTrackProgress(TrackProgress progress)",
                        "main.post(", ".capture("));
    }

    /** Closing audio alone is not evidence that the connected sender has offered a video. */
    @Test public void closingSoundInAnOpenSessionDoesNotLendItsScreenOrAwaitAVideo() {
        for (boolean windowArrived : new boolean[] {false, true}) {
            SessionDeskTest one = new SessionDeskTest();
            one.open();
            one.desk.onSoundOpened();
            one.thread.pass(windowArrived ? NowPlaying.OPEN_DELAY_MS : 0);
            if (windowArrived) assertTrue(one.desk.music().attach(one.musicScreen));
            assertTrue(one.desk.music().soundOpen());
            one.asked.clear();
            one.keptBack.clear();
            one.silenced.clear();

            one.desk.onSoundClosed();
            one.thread.pass(0);

            assertTrue("the sender is still connected", one.desk.inSession());
            assertFalse(one.desk.sessionOver());
            assertFalse(one.desk.music().soundOpen());
            assertFalse("no video has covered the session", one.desk.musicLeftOverItsClip());
            assertFalse("no loading is inferred from the audio closing", one.desk.soundAwaited());
            assertEquals("an existing presentation keeps its focus during the closing grace",
                    windowArrived ? List.of() : List.of("abandon"), one.asked);
            assertTrue("no screen is lent or returned", one.keptBack.isEmpty());
            assertTrue("no cover silences the session", one.silenced.isEmpty());

            one.thread.pass(60_000);

            assertTrue(one.desk.inSession());
            assertFalse(one.desk.musicLeftOverItsClip());
            assertFalse(one.desk.soundAwaited());
            assertEquals("only the existing music window may close",
                    windowArrived ? List.of("music screen ended", "abandon")
                            : List.of("abandon"), one.asked);
            assertTrue(one.keptBack.isEmpty());
            assertTrue(one.silenced.isEmpty());
        }
    }

    @Test public void nothingPostedRunsOnceTheServiceEnds() {
        open();
        asked.clear();
        desk.onSoundOpened();
        desk.onSessionCovered(false, 1);
        thread.pass(VolumeNotice.OPENING_MS + 1);
        lines.clear();
        silenced.clear();
        desk.ending();
        desk.soundOver();
        assertEquals(List.of("request", "hidden true", "abandon"), asked);
        asked.clear();
        boolean[] ran = {false};
        desk.later(() -> ran[0] = true, 10);
        desk.onSessionOpened(TestSessions.of("Mac"));
        desk.onSessionClosed();
        desk.onSoundClosed();
        desk.onSoundOpened();
        videoPlaying = 7;
        desk.onVolume(-15);
        desk.onTrackInfo(new TrackInfo("Titre", "Artiste", "Album"));
        desk.onTrackArtwork(null);
        desk.onTrackPlaybackState(TrackPlaybackState.PAUSED);
        desk.onTrackProgress(null);
        desk.onSessionCovered(true, 1);
        desk.onSessionUncovered(1);
        desk.onPictureSize(1920, 1080);
        thread.pass(60_000);
        assertFalse(ran[0]);
        assertTrue(asked.toString(), asked.isEmpty());
        assertTrue(lines.toString(), lines.isEmpty());
        assertTrue(silenced.toString(), silenced.isEmpty());
        assertEquals("iPhone", desk.sender());
        assertTrue(desk.inSession());
        int faces = faced.size();
        volumes.onVideoVolume(7);
        assertEquals("no volume waited for the video", faces, faced.size());
    }

    /** 5. A cover said outside a session is ignored; the end of one always passes. */
    @Test public void aCoverOutsideASessionIsIgnoredAndItsEndAlwaysPasses() {
        desk.onSessionCovered(false, 1);
        thread.pass(0);
        assertFalse(asked.contains("hidden true"));
        open();
        desk.onSessionCovered(false, 2);
        thread.pass(0);
        assertTrue(asked.contains("hidden true"));
        // The receiver core closes: the end of the cover comes after the session.
        desk.onCoreStopping();
        desk.onSessionUncovered(2);
        thread.pass(0);
        assertEquals("hidden false", asked.get(asked.size() - 1));
    }

    /** 6. The first size of the pictures opens the mirror screen through the cards, once. */
    @Test public void theFirstPicturesOpenTheMirrorThroughTheCardsOnce() {
        open();
        desk.onPictureSize(1920, 1080);
        desk.onPictureSize(1280, 720);
        thread.pass(0);
        assertEquals(1, asked.stream().filter("mirror"::equals).count());
    }

    /**
     * The screen a video of its sender covered comes back at the end of the video, but not
     * to a session the receiver core began to end: a sender that closes its event channel,
     * which ends its video, and ends its session a few milliseconds later, while the main
     * thread still takes that video down. The core gave the screen back, then began to end
     * the session; the main thread hears of the end after the return.
     */
    @Test public void theMirrorIsNotAskedForAgainOnceTheCoreBeganToEndItsSession() {
        SessionInfo session = TestSessions.of("iPhone");
        desk.onSessionOpened(session);
        desk.onPictureSize(1920, 1080);
        thread.pass(0);
        Mirror mirror = new Mirror();
        assertTrue(desk.attachScreen(mirror));
        coverWithAVideo(mirror, 1);
        desk.onSessionUncovered(1);
        desk.onMediaShowing(false);
        thread.pass(0);
        assertEquals("a video over a session that goes on", List.of("hidden false", "mirror"),
                asked);

        coverWithAVideo(mirror, 2);
        desk.onSessionUncovered(2);
        TestSessions.end(session);
        desk.onMediaShowing(false);
        thread.pass(0);
        desk.onSessionClosed();
        thread.pass(0);

        assertFalse(asked.contains("mirror"));
        assertFalse(desk.inSession());
    }

    /** A video of the sender of the session covers it, the mirror screen waiting under it. */
    private void coverWithAVideo(Mirror mirror, long cover) {
        desk.onSessionCovered(true, cover);
        thread.pass(0);
        desk.onMediaShowing(true);
        assertTrue("the mirror waits under the video", desk.keepsScreenUnder(mirror));
        asked.clear();
    }

    /** The renderer's failure follows the queued opening of its own session. */
    @Test public void aVideoFailureWaitsForItsSessionOnTheMainThread() {
        SessionInfo target = TestSessions.of("Sender", new SenderClock());
        desk.onSessionOpened(target);
        desk.onVideoFailure(VideoPlaybackException.forSession(
                new VideoPlaybackException("the decoder stopped", null), target.clock));
        assertTrue(endTargets.isEmpty());
        thread.pass(0);
        assertEquals(List.of("The session ends: the decoder stopped"), lines);
        assertEquals(List.of(target), endTargets);
    }

    @Test public void anOldDecoderFailureDoesNotCloseTheSessionThatReplacedIt() {
        SessionInfo old = TestSessions.of("Sender", new SenderClock());
        SessionInfo next = TestSessions.of("Sender", new SenderClock());
        desk.onSessionOpened(old);
        thread.pass(0);
        VideoPlaybackException failure = VideoPlaybackException.forSession(
                new IllegalStateException("old decoder"), old.clock);
        desk.onSessionClosed();
        desk.onSessionOpened(next);
        desk.onVideoFailure(failure);
        thread.pass(0);
        assertTrue(endTargets.isEmpty());
        assertTrue(desk.inSession());
        desk.onVideoFailure(VideoPlaybackException.forSession(
                new IllegalStateException("new decoder"), next.clock));
        thread.pass(0);
        assertEquals(List.of(next), endTargets);
    }

    @Test public void aFailureWithNoSessionOrAfterTheServiceEndsClosesNothing() {
        SessionInfo target = TestSessions.of("Sender", new SenderClock());
        VideoPlaybackException failure = VideoPlaybackException.forSession(
                new IllegalStateException("decoder"), target.clock);
        desk.onVideoFailure(failure);
        thread.pass(0);
        assertTrue(endTargets.isEmpty());
        desk.onSessionOpened(target);
        thread.pass(0);
        desk.onVideoFailure(failure);
        desk.ending();
        thread.pass(0);
        assertTrue(endTargets.isEmpty());
    }

    @Test public void yieldingCapturesTheSessionBeforeClosingItsScreens() {
        SessionInfo old = TestSessions.of("Sender", new SenderClock());
        SessionInfo next = TestSessions.of("Sender", new SenderClock());
        desk.onSessionOpened(old);
        thread.pass(0);
        assertTrue(desk.attachScreen(new ReceiverService.Screen() {
            @Override public void onPictureSize(int width, int height) {}
            @Override public void onSessionEnded() {
                desk.onSessionOpened(next);
                thread.pass(0);
            }
        }));
        assertSame(old, desk.onPlaybackTaken());
        assertSame(next, desk.onStoppedHere());
    }

    @Test public void delayedClosuresOfTheMirrorAndItsLoanKeepTheTarget() {
        SessionInfo target = TestSessions.of("Sender", new SenderClock());
        desk.onSessionOpened(target);
        thread.pass(0);
        Mirror mirror = new Mirror();
        assertTrue(desk.attachScreen(mirror));
        desk.detachScreen(mirror, true);
        desk.endCoveredSession();
        desk.end();
        assertEquals(List.of(target, target, target), endTargets);
        SessionInfo next = TestSessions.of("Sender", new SenderClock());
        desk.onSessionClosed();
        desk.onSessionOpened(next);
        thread.pass(0);
        desk.detachScreen(mirror, true);
        assertEquals("a retired screen cannot end its replacement", 3, endTargets.size());
        assertSame(next, desk.onStoppedHere());
    }

    /** 8. The service hears whether a reason is left to keep the sound silent, not the last. */
    @Test public void theServiceHearsTheSumOfTheReasonsOfSilence() {
        desk.onViewerSilenced(true);
        desk.silenceSound(true);
        desk.silenceSound(false);
        desk.silence(true);
        desk.silence(false);
        desk.onViewerSilenced(false);
        assertEquals(List.of(true, true, true, true, true, false), silenced);
        // The viewer goes first while the cover stays, and the focus outlasts the cover: the
        // reason given alone, or one reason taken for another, would let the sound be heard.
        silenced.clear();
        desk.silenceSound(true);
        desk.onViewerSilenced(true);
        desk.onViewerSilenced(false);
        desk.silence(true);
        desk.silenceSound(false);
        desk.silence(false);
        assertEquals(List.of(true, true, true, true, true, false), silenced);
    }

    /** 9. A cover is read on the thread that brings it; one that cannot be read is said. */
    @Test public void aCoverIsReadOnTheThreadThatBringsIt() {
        open();
        asked.clear();
        desk.onTrackArtwork(new byte[] {1, 2, 3});
        assertEquals(List.of("cover read, main thread still waits"), asked);
        assertEquals(List.of("The cover of the track could not be read"), lines);
        thread.pass(0);
    }

    @Test public void theSameJpegAfterAPauseKeepsItsBitmapWithoutDecodingAgain()
            throws Exception {
        open();
        decodedCover = allocate(Bitmap.class);
        desk.onTrackArtwork(new byte[] {1, 2, 3});
        thread.pass(0);
        Bitmap before = desk.music().artwork();
        desk.onTrackPlaybackState(TrackPlaybackState.PAUSED);
        desk.onSoundClosed();
        thread.pass(7_000);
        desk.onSoundOpened();
        desk.onTrackPlaybackState(TrackPlaybackState.PLAYING);
        decodedCover = allocate(Bitmap.class);
        desk.onTrackArtwork(new byte[] {1, 2, 3});
        thread.pass(0);

        assertEquals(1, asked.stream().filter("cover read, main thread still waits"::equals)
                .count());
        assertSame("the screen and blur cache see the unchanged image", before,
                desk.music().artwork());
    }

    /** The music owns decoded pixels while the comparison JPEG is expendable at every shortage. */
    @Test public void aModerateTrimDropsComparisonBytesWithoutDiscardingTheMusicCover()
            throws Exception {
        open();
        desk.onSoundOpened();
        desk.onTrackInfo(new TrackInfo("Track", "Artist", ""));
        thread.pass(1_000);
        desk.onSessionCovered(true, 1);
        thread.pass(0);
        desk.onMediaShowing(true);
        desk.onSoundClosed();
        thread.pass(0);
        // Relative to 08:48:25.057. Only a decoder boundary substitutes for Android pixels.
        long receivedAt = thread.nowMs();
        byte[] jpeg = new byte[86_741];
        decodedCover = allocate(Bitmap.class);
        Bitmap retained = decodedCover;
        desk.onTrackArtwork(jpeg);
        thread.pass(0);
        MemoryRelief relief = new MemoryRelief(() -> {}, log)
                .with("unused cover data", desk::forgetUnseenCover);
        thread.pass(511); // 08:48:25.568, while the video still owns the screen.
        relief.onTrim(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE);
        assertSame(retained, desk.music().artwork());
        assertEquals("running pressure releases the comparison JPEG", 0,
                encodedCoverBytes());
        relief.onTrim(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW);
        assertEquals(0, encodedCoverBytes());
        thread.pass(12_325 - (thread.nowMs() - receivedAt)); // 08:48:37.382.
        desk.onSessionUncovered(1);
        desk.onMediaShowing(false);
        desk.onSoundOpened();
        thread.pass(0);
        assertSame("the returning song already owns its cover", retained, desk.music().artwork());
        thread.pass(2_000); // 08:48:39.382: the sender only now repeats its JPEG.
        decodedCover = allocate(Bitmap.class);
        desk.onTrackArtwork(jpeg);
        thread.pass(0);
        assertSame(retained, desk.music().artwork());
        assertEquals(1, asked.stream().filter("cover read, main thread still waits"::equals)
                .count());
        desk.onSessionClosed();
        thread.pass(0);
        assertNull(desk.music().artwork());
        assertEquals("a closed session owns no encoded cover", 0, encodedCoverBytes());
    }

    private int encodedCoverBytes() throws Exception {
        Field cache = SessionDesk.class.getDeclaredField("covers");
        cache.setAccessible(true);
        Field current = TrackArtwork.class.getDeclaredField("current");
        current.setAccessible(true);
        Object entry = ((java.util.concurrent.atomic.AtomicReference<?>) current.get(cache.get(desk)))
                .get();
        Field encoded = entry.getClass().getDeclaredField("encoded");
        encoded.setAccessible(true);
        byte[] image = (byte[]) encoded.get(entry);
        return image == null ? 0 : image.length;
    }

    @Test public void changedBytesAndANewSessionDecodeTheirOwnCover() throws Exception {
        open();
        byte[] image = {1, 2, 3};
        decodedCover = allocate(Bitmap.class);
        desk.onTrackArtwork(image);
        thread.pass(0);
        Bitmap first = desk.music().artwork();
        image[2] = 4;
        decodedCover = allocate(Bitmap.class);
        desk.onTrackArtwork(image);
        thread.pass(0);
        assertSame(decodedCover, desk.music().artwork());
        assertFalse(first == decodedCover);
        desk.onSessionClosed();
        desk.onSessionOpened(TestSessions.of("Sender"));
        decodedCover = allocate(Bitmap.class);
        desk.onTrackArtwork(image.clone());
        thread.pass(0);

        assertEquals(3, asked.stream().filter("cover read, main thread still waits"::equals)
                .count());
        assertSame(decodedCover, desk.music().artwork());
    }

    @Test public void noCoverThenTheSameCoverCancelsTheDelayedRemoval() throws Exception {
        open();
        decodedCover = allocate(Bitmap.class);
        desk.onTrackArtwork(new byte[] {1, 2, 3});
        thread.pass(0);
        Bitmap before = desk.music().artwork();
        desk.onTrackArtwork(null);
        thread.pass(100);
        decodedCover = allocate(Bitmap.class);
        desk.onTrackArtwork(new byte[] {1, 2, 3});
        thread.pass(1_000);

        assertSame(before, desk.music().artwork());
        assertEquals(1, asked.stream().filter("cover read, main thread still waits"::equals)
                .count());
        desk.onTrackArtwork(null);
        thread.pass(1_000);
        assertNull(desk.music().artwork());
    }

    /** 10. The viewer who leaves the mirror screen ends the session. */
    @Test public void theViewerWhoLeavesTheMirrorEndsTheSession() {
        open();
        Mirror mirror = new Mirror();
        assertTrue(desk.attachScreen(mirror));
        asked.clear();
        desk.detachScreen(mirror, true);
        assertTrue(lines.contains("The mirror screen was left: the session ends"));
        assertEquals(List.of("end on " + Thread.currentThread().getName()), asked);
    }

    /** 11. The service hands the session to this class, and ends it before the core. */
    @Test public void theServiceIsWiredToTheDesk() throws Exception {
        String service = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/ReceiverService.java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        assertTrue(service.contains("sink = new PlaybackSink(video, audio, delay, stats, desk);"));
        int ending = service.indexOf("desk.ending();");
        assertTrue(ending >= 0);
        assertTrue(ending < service.indexOf("core.ending();"));
        int stopping = service.indexOf("public void onStopping() {");
        int told = service.indexOf("desk.onCoreStopping();");
        assertTrue(stopping >= 0 && told > stopping && told < service.indexOf("}", stopping));
        assertFalse(PlaybackSink.Host.class.isAssignableFrom(ReceiverService.class));
    }

    /** 12. The volume of a session whose sound is heard shows, unless the viewer silenced it. */
    @Test public void theVolumeOfASoundHeardShowsUnlessTheViewerSilencedIt() {
        open();
        desk.onSoundOpened();
        thread.pass(VolumeNotice.OPENING_MS + 1);
        desk.onVolume(-15);
        thread.pass(0);
        assertEquals(VolumeShown.of(-15), faced.get(faced.size() - 1));
        desk.onViewerSilenced(true);
        thread.pass(VolumeNotice.SHOWN_MS + 1);
        assertNull(faced.get(faced.size() - 1));
        int before = faced.size();
        desk.onVolume(-12);
        thread.pass(0);
        assertEquals(before, faced.size());
    }

    /** 13. The volume of a session not heard waits for the video that plays to follow it. */
    @Test public void theVolumeOfASessionNotHeardWaitsForTheVideoThatPlays() {
        videoPlaying = 7;
        open();
        thread.pass(VolumeNotice.OPENING_MS + 1);
        int before = faced.size();
        desk.onVolume(-15);
        thread.pass(0);
        assertEquals(before, faced.size());
        volumes.onVideoVolume(7);
        assertEquals(VolumeShown.of(-15), faced.get(faced.size() - 1));
    }

    /**
     * 15. Home on the clip of a track over the music of its sender: the session stays, and
     * the media screen hears that the clip is to play on for its music. Over no session,
     * nothing stays and nothing ends.
     */
    @Test public void leftForElsewhereTheClipOverTheMusicPlaysOnForIt() {
        open();
        assertFalse("nothing lent", desk.onMediaScreenLeftForElsewhere(true));
        desk.onSessionCovered(true, 1);
        thread.pass(0);
        desk.onMediaShowing(true);
        asked.clear();

        assertTrue(desk.onMediaScreenLeftForElsewhere(true));

        assertFalse("the session does not end", asked.stream()
                .anyMatch(one -> one.startsWith("end on")));
        assertEquals(1, countOf("The media screen over the session was left: the session"
                + " stays, its music goes on under its card"));
    }

    /** The same left by the device, which took the screen: the session ends as before. */
    @Test public void takenByTheDeviceTheClipOverTheMusicEndsItsSession() {
        open();
        desk.onSessionCovered(true, 1);
        thread.pass(0);
        desk.onMediaShowing(true);
        asked.clear();

        assertFalse(desk.onMediaScreenLeftForElsewhere(false));

        assertTrue(asked.stream().anyMatch(one -> one.startsWith("end on")));
    }

    /** The music screen, which notes when it is told the music ended. */
    private final NowPlaying.Screen musicScreen = new NowPlaying.Screen() {
        @Override public void onTrackChanged() {}

        @Override public void onMusicEnded() { asked.add("music screen ended"); }
    };

    /**
     * What the service tells the cards of the music: sound arrives, or is on its way. No
     * frame of sound arrives in these tests.
     */
    private boolean playingAsTheServiceSays() {
        return desk.soundAwaited();
    }

    private MusicFace face() {
        NowPlaying<?> music = desk.music();
        return MusicFace.of(music.track(), music.senderName(), playingAsTheServiceSays(),
                music.silenced(), music.restored(), music.positionMs(), music.durationMs());
    }

    /**
     * The music on its screen, then the clip of its track: the sender covers the session
     * with its video, and closes its sound under it, as the iPhone of the trial did 0.12 to
     * 0.73 s after its /play.
     */
    private void musicThenItsClip() {
        open();
        desk.onTrackInfo(new TrackInfo("Titre", "Artiste", "Album"));
        desk.onSoundOpened();
        thread.pass(NowPlaying.OPEN_DELAY_MS);
        assertTrue(desk.music().attach(musicScreen));
        thread.pass(AwaitedSound.FIRST_FRAME_MS);
        desk.onSessionCovered(true, 1);
        thread.pass(0);
        desk.onMediaShowing(true);
        desk.onSoundClosed();
        thread.pass(0);
    }

    /** The sender takes its clip back: the media screen has nothing left, the cover ends. */
    private void clipTakenBack() {
        desk.onMediaShowing(false);
        desk.onSessionUncovered(1);
        thread.pass(0);
    }

    @Test public void anotherClientDoesNotReviveClosedMusicButTheSessionCanPlayAgain() {
        for (boolean paused : new boolean[] {false, true}) {
            for (boolean inCard : new boolean[] {false, true}) {
                returnsClosedMusic = true;
                musicThenItsClip();
                if (paused) {
                    desk.onTrackPlaybackState(TrackPlaybackState.PAUSED);
                    thread.pass(0);
                }
                desk.music().onScreenHidden(musicScreen, false, false);
                if (inCard) desk.music().onViewerWentElsewhere(true);
                returnsClosedMusic = false;
                asked.clear();

                clipTakenBack();
                thread.pass(10_000);

                assertFalse(asked.toString(), asked.contains("music"));
                assertFalse(asked.toString(), asked.contains("music card"));
                assertTrue(desk.inSession());
                assertFalse(desk.music().keepsPresentation());
                if (!inCard) assertTrue(asked.contains("music screen ended"));
                desk.onSoundOpened();
                thread.pass(NowPlaying.OPEN_DELAY_MS);
                assertTrue("new sound still has a presentation",
                        asked.contains(inCard ? "music card" : "music"));
                desk.onSessionClosed();
                thread.pass(0);
            }
        }
    }

    @Test public void aSongReopeningDuringAnotherClientsKeptScreenIsNeverEnded() {
        musicThenItsClip();
        desk.music().onScreenHidden(musicScreen, false, false);
        returnsClosedMusic = false;
        desk.onSessionUncovered(1);
        thread.pass(0);
        mediaKeepsScreen = true;
        returnKeptScreen = true;
        asked.clear();
        desk.onSoundOpened();
        thread.pass(0);
        assertTrue(asked.toString(), asked.contains("music"));
        assertFalse(asked.toString(), asked.contains("music screen ended"));
        assertTrue(desk.music().soundOpen());
        thread.pass(NowPlaying.OPEN_DELAY_MS);
        assertEquals("no second screen is asked", 1,
                asked.stream().filter("music"::equals).count());
    }

    @Test public void anotherClientStillReturnsMusicWithAnActiveStreamOrAMirror() {
        musicThenItsClip();
        desk.music().onScreenHidden(musicScreen, false, false);
        returnsClosedMusic = false;
        desk.onSoundOpened();
        thread.pass(0);
        asked.clear();
        clipTakenBack();
        assertTrue(asked.contains("music"));
        assertFalse(asked.contains("music screen ended"));

        desk.onPictureSize(1920, 1080);
        thread.pass(0);
        Mirror mirror = new Mirror();
        assertTrue(desk.attachScreen(mirror));
        coverWithAVideo(mirror, 2);
        desk.onSessionUncovered(2);
        thread.pass(0);
        desk.onMediaShowing(false);
        assertTrue(asked.toString(), asked.contains("mirror"));
        assertFalse(asked.contains("music"));
    }

    /**
     * 16. Back from the clip to the cover of the track, the sound not open again yet: the
     * music screen that comes back says no pause, it shows the two bars. It said "En pause",
     * with the triangle, at each of the sixteen returns of the trial of 18 November 2026.
     * While the clip loads over it, its screen not asked for yet, it says no pause either.
     */
    @Test public void backFromTheClipTheMusicIsNotSaidPausedWhileItsSoundIsOnItsWay() {
        musicThenItsClip();
        assertEquals("under the clip", MusicFace.State.NONE, face().state);
        // Android stops the screen of the music 0.45 to 0.6 s after the screen of the clip.
        desk.music().onScreenHidden(musicScreen, false, false);
        clipTakenBack();
        assertEquals("the music screen asked for again", 2,
                asked.stream().filter("music"::equals).count());

        MusicFace face = face();

        assertEquals(MusicFace.State.NONE, face.state);
        assertEquals(MusicFace.Sign.PAUSE, face.sign);
        thread.pass(400);
        desk.onSoundOpened();
        thread.pass(0);
        assertEquals("before its first frame", MusicFace.State.NONE, face().state);
        thread.pass(AwaitedSound.FIRST_FRAME_MS);
        assertEquals("nothing came in two seconds", MusicFace.State.PAUSED, face().state);
    }

    /** 17. Back from the clip, no sound for the delay of the music: a pause, and it closes. */
    @Test public void backFromTheClipNoSoundForTheDelayOfTheMusicIsAPauseAndItCloses() {
        musicThenItsClip();
        clipTakenBack();
        thread.pass(NowPlaying.CLOSE_DELAY_MS - 1);
        assertEquals(MusicFace.State.NONE, face().state);
        assertFalse(asked.contains("music screen ended"));

        thread.pass(1);

        assertFalse(desk.soundAwaited());
        assertTrue("the screen closes as before", asked.contains("music screen ended"));
    }

    /**
     * 18. The viewer stopped the clip here, and its sender read "stopped": it opens no sound
     * again after that, as at the trial, and the pause is said.
     */
    @Test public void aClipTheViewerStoppedLeavesTheMusicSaidPaused() {
        musicThenItsClip();
        desk.onStoppedHere();
        clipTakenBack();

        assertEquals(MusicFace.State.PAUSED, face().state);
        assertEquals(MusicFace.Sign.PLAY, face().sign);
    }

    /**
     * 19. The clip heard alone under the card of the music: its player says whether it plays,
     * and a clip its viewer paused there is said paused, not awaited.
     */
    @Test public void aClipHeardAloneIsSaidAsItsPlayerSays() {
        musicThenItsClip();
        desk.onClipUnseen(true);

        assertFalse(desk.soundAwaited());
        assertEquals(MusicFace.State.PAUSED, face().state);
    }

    /**
     * 23. A session that ends under the clip of its track leaves nothing awaited for the next
     * one: the sound of the next sender that sends nothing is a pause. Left awaited, the
     * cards of the next session never said "En pause", and kept the device awake.
     */
    @Test public void aSessionThatEndsUnderItsClipLeavesNothingAwaitedForTheNext() {
        musicThenItsClip();
        desk.onSessionClosed();
        thread.pass(0);
        // Forgotten as the session ends, not only once the next opens.
        assertFalse("forgotten with its session", desk.soundAwaited());
        desk.onSessionOpened(TestSessions.of("Other phone"));
        thread.pass(0);
        desk.onSoundOpened();
        thread.pass(AwaitedSound.FIRST_FRAME_MS);

        assertFalse(desk.soundAwaited());
        assertEquals(MusicFace.State.PAUSED, face().state);
    }

    /**
     * 24. The same for a session another sender takes over under the clip, without its end
     * said before: the session that opens forgets what was awaited.
     */
    @Test public void aSessionTakenOverUnderItsClipLeavesNothingAwaitedForTheNext() {
        musicThenItsClip();
        desk.onSessionOpened(TestSessions.of("Other phone"));
        thread.pass(0);
        desk.onSoundOpened();
        thread.pass(AwaitedSound.FIRST_FRAME_MS);

        assertFalse(desk.soundAwaited());
        assertEquals(MusicFace.State.PAUSED, face().state);
    }

    /**
     * 25. The screen given back while the sound of the music is open already awaits nothing:
     * a sound open that sends nothing is a pause, said at once.
     */
    @Test public void theScreenGivenBackWithItsSoundOpenAwaitsNothing() {
        open();
        desk.onTrackInfo(new TrackInfo("Titre", "Artiste", "Album"));
        desk.onSoundOpened();
        thread.pass(NowPlaying.OPEN_DELAY_MS);
        assertTrue(desk.music().attach(musicScreen));
        desk.onSessionCovered(true, 1);
        thread.pass(0);
        desk.onMediaShowing(true);
        thread.pass(AwaitedSound.FIRST_FRAME_MS);

        clipTakenBack();

        assertFalse(desk.soundAwaited());
        assertEquals(MusicFace.State.PAUSED, face().state);
    }

    /**
     * 26. The viewer who leaves the screen of the music leaves it over the clip of its track
     * when that clip covers the session: the clip then plays on for its sound. Not over no
     * cover, nor over a mirror.
     */
    @Test public void theMusicLeftOverItsClipIsKnownByTheCoverOfTheSession() {
        open();
        assertFalse("nothing covers it", desk.musicLeftOverItsClip());
        musicThenItsClip();
        assertTrue(desk.musicLeftOverItsClip());

        open();
        desk.onPictureSize(1920, 1080);
        thread.pass(0);
        desk.onSessionCovered(true, 2);
        thread.pass(0);
        assertFalse("a mirror", desk.musicLeftOverItsClip());
    }

    /** 27. The screen of the music left by its viewer is told the service, which asks the desk. */
    @Test public void theMusicLeftIsWiredFromItsScreenToThePresenter() throws Exception {
        String service = source("ReceiverService.java");
        assertTrue(service.contains("public void onMusicScreenLeft() {"
                + " if (desk.musicLeftOverItsClip()) media.onMusicLeftOverItsClip(); }"));
        String screen = source("MusicActivity.java");
        int stop = screen.indexOf("@Override protected void onStop() {");
        int left = screen.indexOf("boolean viewerLeft = attached && !rebuilding && (isFinishing()"
                + " || viewer.wentElsewhere());", stop);
        int told = screen.indexOf("if (viewerLeft) service.onMusicScreenLeft();", left);
        assertTrue(stop >= 0 && left > stop && told > left
                && told < screen.indexOf("super.onStop();", stop));
    }

    /**
     * 32. The departure from the screen of the music is told as Android says it, not only at
     * its onStop, 0.45 to 4 s later: Back as it is pressed, Home as the viewer leaves, which
     * ends once the screen stops without rebuilding or is in front again. Only over the clip
     * of its music.
     */
    @Test public void theDepartureFromTheMusicIsToldAsTheKeyIsPressed() throws Exception {
        String service = source("ReceiverService.java");
        assertTrue(service.contains("public void onMusicScreenLeaving(boolean leaving) {"
                + " media.onMusicLeaving(leaving && desk.musicLeftOverItsClip()); }"));
        String screen = source("MusicActivity.java");
        assertTrue(between(screen, "@Override public void onBackPressed() {", "/**",
                "attached = false; SessionExit.withBack(this, service);"));
        assertTrue(between(screen, "@Override protected void onUserLeaveHint() {", "}",
                "if (attached) { music.barAim().cancelSilence(\"home\");"
                        + " service.onMusicScreenLeaving(true); }"));
        assertTrue(between(screen, "@Override protected void onResume() {", "}",
                "if (attached) service.onMusicScreenLeaving(false);"));
        assertTrue(between(screen, "if (viewerLeft) service.onMusicScreenLeft();",
                "super.onStop();",
                "if (service != null && !rebuilding) service.onMusicScreenLeaving(false);"));
    }

    /**
     * 33. Back on a screen of a session closes the home screen of the app, with its task,
     * before it ends the session, which closes the screen over it, and asks for no launcher:
     * on a Philips television, with no app of the home screen chosen, Android answered
     * MAIN/HOME with its screen to choose one (20 November 2026). The gesture is the same on
     * the three screens.
     */
    @Test public void backOverTheHomeScreenOfTheAppClosesItAndAsksForNoLauncher() throws Exception {
        for (String screen : List.of("MusicActivity", "MediaActivity", "MirrorActivity")) {
            String source = source(screen + ".java");
            assertFalse("the launcher is asked for", source.contains("CATEGORY_HOME"));
            String detached = screen.equals("MediaActivity")
                    ? "if (!attached) { if (!leaveReturnedMusic()) super.onBackPressed(); return; }"
                    : "if (!attached) { super.onBackPressed(); return; }";
            String exit = screen.equals("MediaActivity")
                    ? "attached = false; backOnMusicReturn = null; backLeaving = false; "
                            + "SessionExit.withBack(this, service); }"
                    : "attached = false; SessionExit.withBack(this, service); }";
            assertTrue(screen, between(source, "@Override public void onBackPressed() {",
                    "/**", detached));
            assertTrue(screen, between(source, "@Override public void onBackPressed() {",
                    "/**", exit));
        }
        String exit = source("SessionExit.java");
        int closed = exit.indexOf("AppHomeTask.close(screen)");
        assertTrue(closed >= 0 && closed < exit.indexOf("service.onLeftWithBack();"));
        String task = source("AppHomeTask.java");
        assertTrue(task.contains("if (base != null && MainActivity.class.getName()"
                + ".equals(base.getClassName())) { task.finishAndRemoveTask(); return true; }"));
        assertFalse(task.contains("CATEGORY_HOME") || exit.contains("CATEGORY_HOME"));
    }

    /** Whether {@code text} has {@code wanted} after {@code from} and before the next {@code to}. */
    private static boolean between(String text, String from, String to, String wanted) {
        int start = text.indexOf(from);
        if (start < 0) return false;
        int end = text.indexOf(to, start + from.length());
        int at = text.indexOf(wanted, start);
        return end > 0 && at > start && at < end;
    }

    private static String source(String name) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/java/tv/mooncast/receiver/"
                + name).toPath()), StandardCharsets.UTF_8).replaceAll("\\s+", " ");
    }

    /** 20. The service asks the desk whether the sound is on its way, and tells it of a stop. */
    @Test public void theServiceSaysTheSoundOnItsWayAsPlaying() throws Exception {
        String service = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/ReceiverService.java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        int playing = service.indexOf("public boolean soundPlaying() {");
        int awaited = service.indexOf("desk.soundAwaited()", playing);
        assertTrue(playing >= 0 && awaited > playing
                && awaited < service.indexOf("}", playing));
        assertTrue(service.contains("@Override public void onViewerLeft() {"
                + " core.stopPlayback(desk.onStoppedHere()); }"));
        assertTrue(service.contains("@Override public void onClipUnseen(boolean unseen) {"
                + " desk.onClipUnseen(unseen); }"));
    }

    /**
     * 21. Back on the clip over the music ends its session: the music screen that waited under
     * the clip goes, which Android would bring in front as the media screen goes, no card is
     * laid, and what the core says next of the clip brings nothing back.
     */
    @Test public void backOnTheClipOverTheMusicEndsItsSession() {
        cardsNoted();
        musicThenItsClip();
        desk.music().onScreenHidden(musicScreen, false, false);
        asked.clear();

        backOnTheClip();
        clipTakenBack();

        assertTrue(asked.contains("music screen ended"));
        assertFalse("no card", asked.contains("music card"));
        assertFalse("nor does the music screen come back", asked.contains("music"));
        assertFalse("ended by the caller", asked.stream().anyMatch(one ->
                one.startsWith("end on")));
        assertFalse(desk.musicLeftOverItsClip());
    }

    /**
     * 28. The same within a moment of the clip, Android not having stopped the music screen
     * under it yet: that screen goes all the same. Kept, it came back in front for the rest
     * of the session.
     */
    @Test public void backOnTheClipBeforeTheMusicUnderItStoppedEndsItAsWell() {
        cardsNoted();
        musicThenItsClip();
        asked.clear();

        backOnTheClip();
        clipTakenBack();

        assertTrue(asked.contains("music screen ended"));
        assertFalse(asked.contains("music card") || asked.contains("music"));
    }

    /**
     * 29. Wherever the media screen was asked for, over the home screen of the app or not,
     * Back on it closes that home screen: nothing is asked of where it lies.
     */
    @Test public void backOnTheClipClosesTheHomeScreenWhereverItWasAskedFor() throws Exception {
        assertTrue(source("ReceiverService.java").contains("@Override public void"
                + " openMediaScreen() { opener.open(MediaActivity.class, \"media\","
                + " desk.sender()); }"));
        assertFalse(source("SessionExit.java").contains("if (AppHomeTask"));
    }

    /** 30. The same when the screen of the music under the clip opened over that home screen. */
    @Test public void backOnTheClipEndsTheMusicThatOpenedOverTheHomeScreen() {
        cardsNoted();
        open();
        desk.onSoundOpened();
        thread.pass(NowPlaying.OPEN_DELAY_MS);
        assertTrue(desk.music().onAppOpened());
        assertTrue(desk.music().attach(musicScreen));
        asked.clear();

        backOnTheClip();
        desk.music().onHomeLeft();

        assertTrue(asked.contains("music screen ended"));
        assertFalse("the home screen that goes brings no card", asked.contains("music card"));
    }

    /** 31. The service tells the desk and the core of Back by the end of a taken playback. */
    @Test public void theServiceEndsTheSessionForBackAsForAnotherApp() throws Exception {
        String service = source("ReceiverService.java");
        assertTrue(service.contains("public void onLeftWithBack() { media.onLeftWithBack(); }"));
        assertTrue(service.contains("core.yieldPlayback(desk.onPlaybackTaken());"));
    }

    /** 22. Back on anything else ends its session as well: a video over a mirror here. */
    @Test public void backOnAVideoOverAMirrorEndsTheMirror() {
        open();
        Mirror mirror = new Mirror();
        desk.onPictureSize(1920, 1080);
        thread.pass(0);
        assertTrue(desk.attachScreen(mirror));
        desk.onSessionCovered(true, 1);
        thread.pass(0);
        desk.onMediaShowing(true);
        asked.clear();

        backOnTheClip();
        desk.onMediaShowing(false);
        desk.onSessionUncovered(1);
        thread.pass(0);

        assertFalse("not brought back in front", asked.contains("mirror"));
        assertFalse("its screen was let go", desk.keepsScreenUnder(mirror));
    }

    /**
     * The clip left for elsewhere, its music going on, ends as the device goes to sleep: the
     * session under it ends, and the journal says it in one line.
     */
    @Test public void theClipOverTheMusicEndedAsleepEndsItsSession() {
        open();
        desk.onSessionCovered(true, 1);
        thread.pass(0);
        desk.onMediaShowing(true);
        assertTrue(desk.onMediaScreenLeftForElsewhere(true));
        asked.clear();

        desk.onClipEndedAsleep();

        assertEquals(1, asked.stream().filter(one -> one.startsWith("end on")).count());
        assertEquals(1, countOf("The clip heard alone ended as the device goes to sleep: the"
                + " session under it ends as well, and nothing wakes the device"));
    }

    /**
     * 14. The service that ends takes the card of the music away: nothing else would, and the
     * card, a window over the other apps, would stay after the service. Not seen on the bench,
     * where no service could be stopped under a card.
     */
    @Test public void theServiceThatEndsTakesTheCardOfTheMusicAway() {
        musicCard = new NowPlaying.Screen() {
            @Override public void onTrackChanged() {}

            @Override public void onMusicEnded() { asked.add("music card ended"); }
        };
        open();
        desk.onMediaScreenLeftForElsewhere(true);
        desk.onSoundOpened();
        thread.pass(NowPlaying.OPEN_DELAY_MS);
        assertEquals("music card", asked.get(asked.size() - 1));
        asked.clear();
        desk.ending();
        assertEquals(List.of("music card ended"), asked);
    }

    // ---- Where background-video and screen lifecycles meet ----

    /** The cards of the music are laid, and note when they are taken away. */
    private void cardsNoted() {
        musicCard = new NowPlaying.Screen() {
            @Override public void onTrackChanged() {}

            @Override public void onMusicEnded() { asked.add("music card ended"); }
        };
    }

    /** The music on its screen, then its clip, which holds the screen: see musicThenItsClip. */
    private void musicThenItsClipHeld() {
        cardsNoted();
        musicThenItsClip();
        mediaHoldsScreen = true;
    }

    /**
     * Home on the clip over the music, Android having stopped the screen of the music under
     * it: the clip is heard alone.
     */
    private void homeOnTheClip() {
        desk.music().onScreenHidden(musicScreen, false, false);
        assertTrue(desk.onMediaScreenLeftForElsewhere(true));
        desk.onClipUnseen(true);
    }

    /** Back on a screen of the session, as the service has the desk told: all of it ends. */
    private void backOnTheClip() {
        assertNotNull(desk.onPlaybackTaken());
        assertFalse(desk.inSession());
    }

    /** Home on the screen kept after the clip: the music screen under it goes first. */
    private void homeOnTheKeptClip() {
        desk.music().onViewerWentElsewhere(true);
        assertTrue(desk.onMediaScreenLeftForElsewhere(true));
        desk.onClipUnseen(true);
    }

    /**
     * MoonCast opened again on the clip heard alone, as MainActivity tells it: the clip is
     * seen again first, then the music hears of the app, then the screen of the clip is
     * asked for over its home screen, which stops under that screen once it came.
     */
    private void appOpenedOnTheClip() {
        desk.onClipUnseen(false);
        assertFalse("the screen of the clip comes, not the music's",
                desk.music().onAppOpened());
        desk.music().onHomeLeft();
    }

    /** The sender goes back to its cover: the clip is over, and gives the screen back. */
    private void clipTakenBackHeldNoMore() {
        mediaHoldsScreen = false;
        clipTakenBack();
    }

    /** Never two cards of the music laid at once, and one laid at the end. */
    private void oneCardLaid(String which) {
        int laid = 0;
        for (String one : asked) {
            if (one.equals("music card")) laid++;
            if (one.equals("music card ended")) laid--;
            assertTrue(which + " " + asked, laid <= 1);
        }
        assertEquals(which + " " + asked, 1, laid);
    }

    /**
     * (a) Whichever way the clip over the music comes to be heard alone, the desk lays one
     * card of the music, and the session stays: Home, on the clip or on the screen kept after
     * it, before or after Android stopped the screen of the music, the screen of the music left while the clip waits for its
     * pictures, and the app left again before the screen of the clip seen again came.
     */
    @Test public void eachWayToTheClipHeardAloneLaysOneCardAndKeepsTheSession() {
        for (int way = 0; way < 5; way++) {
            SessionDeskTest one = new SessionDeskTest();
            one.musicThenItsClipHeld();
            String which;
            if (way == 0) {
                which = "home";
                one.homeOnTheClip();
            } else if (way == 1) {
                which = "home on the kept clip";
                one.desk.music().onScreenHidden(one.musicScreen, false, false);
                one.homeOnTheKeptClip();
            } else if (way == 2) {
                which = "home on the kept clip before the music screen stopped";
                one.homeOnTheKeptClip();
            } else if (way == 3) {
                which = "music screen left while the clip is held";
                assertTrue(one.desk.music().onScreenHidden(one.musicScreen, false, true));
                assertTrue(one.desk.musicLeftOverItsClip());
                one.desk.onClipUnseen(true);
            } else {
                which = "app left before the screen of the clip came";
                one.homeOnTheClip();
                one.desk.onClipUnseen(false);
                assertFalse(one.desk.music().onAppOpened());
                one.desk.music().onHomeLeft();
                one.desk.onClipUnseen(true);
            }

            one.oneCardLaid(which);
            assertFalse(which, one.asked.stream().anyMatch(it -> it.startsWith("end on")));
            assertEquals(which, 1, one.asked.stream().filter("music"::equals).count());
            // What the kept clip adds to Home: the music screen that waits under the clip goes, before
            // the card is laid, and does not come back in front under it. The other ways end it once at most.
            long ended = one.asked.stream().filter("music screen ended"::equals).count();
            if (way == 1 || way == 2) {
                assertEquals(which + " " + one.asked, 1, ended);
                assertTrue(which + " " + one.asked, one.asked.indexOf("music screen ended")
                        < one.asked.indexOf("music card"));
            } else {
                assertTrue(which + " " + one.asked, ended <= 1);
            }
        }
    }

    /**
     * (b) The sender goes back to the cover of its track after the clip heard alone, the
     * viewer still elsewhere: the same card stays, and the sound is awaited, no pause said,
     * until the delay of the music without sound.
     */
    @Test public void backToItsCoverTheViewerElsewhereKeepsTheCardAndHearsNoPauseYet() {
        musicThenItsClipHeld();
        homeOnTheClip();
        asked.clear();

        clipTakenBackHeldNoMore();

        assertFalse("no music screen", asked.contains("music"));
        assertFalse("the card stays", asked.contains("music card ended"));
        assertFalse("nor is another laid", asked.contains("music card"));
        assertEquals(MusicFace.State.NONE, face().state);
        thread.pass(NowPlaying.CLOSE_DELAY_MS - 1);
        assertEquals(MusicFace.State.NONE, face().state);
        thread.pass(1);
        assertEquals(MusicFace.State.PAUSED, face().state);
    }

    /**
     * (b) The same for a viewer who came back into the app during the clip: the screen of the
     * music comes, and says no pause either until that delay.
     */
    @Test public void backToItsCoverTheViewerBackInTheAppHasTheMusicScreenAndNoPauseYet() {
        musicThenItsClipHeld();
        homeOnTheClip();
        appOpenedOnTheClip();
        asked.clear();

        clipTakenBackHeldNoMore();

        assertTrue("the music screen comes", asked.contains("music"));
        assertFalse("no card over where the viewer is", asked.contains("music card"));
        assertEquals(MusicFace.State.NONE, face().state);
        thread.pass(NowPlaying.CLOSE_DELAY_MS - 1);
        assertEquals(MusicFace.State.NONE, face().state);
        thread.pass(1);
        assertEquals(MusicFace.State.PAUSED, face().state);
    }

    /**
     * (c) The clip heard alone ends as the device goes to sleep, its sender told it stopped:
     * the session under it ends, once, nothing comes back in front, and nothing awaited or
     * said of that session stays for the next one.
     */
    @Test public void theClipHeardAloneEndedAsleepLeavesNothingOfItsSessionForTheNext() {
        musicThenItsClipHeld();
        homeOnTheClip();
        asked.clear();

        desk.onStoppedHere();
        desk.onClipEndedAsleep();
        mediaHoldsScreen = false;
        desk.onMediaShowing(false);
        desk.onSessionUncovered(1);
        desk.onSessionClosed();
        thread.pass(0);

        assertEquals(1, asked.stream().filter(it -> it.startsWith("end on")).count());
        assertFalse("nothing comes back in front", asked.contains("music"));
        assertFalse(desk.soundAwaited());
        assertEquals("", desk.music().senderName());
        desk.onSessionOpened(TestSessions.of("Other phone"));
        thread.pass(0);
        desk.onSoundOpened();
        thread.pass(AwaitedSound.FIRST_FRAME_MS);
        assertEquals(MusicFace.State.PAUSED, face().state);

        // A session that ends under the clip seen again, its screen not given back: what was
        // awaited is forgotten with it, before any session opens. Heard alone, the clip awaited nothing already.
        SessionDeskTest seen = new SessionDeskTest();
        seen.musicThenItsClipHeld();
        seen.homeOnTheClip();
        seen.desk.onClipUnseen(false);
        assertTrue("seen again, its sound is awaited", seen.desk.soundAwaited());
        seen.desk.onSessionClosed();
        seen.thread.pass(0);
        assertFalse("forgotten with its session", seen.desk.soundAwaited());
    }

    /**
     * (d) Back on the clip seen again in MoonCast, its home screen under the screen of the
     * clip, ends the session, the card it had going with nothing laid in its place.
     */
    @Test public void backOnTheClipSeenAgainEndsTheSession() {
        musicThenItsClipHeld();
        for (int time = 1; time <= 2; time++) {
            homeOnTheClip();
            appOpenedOnTheClip();
        }
        asked.clear();

        backOnTheClip();
        clipTakenBackHeldNoMore();
        thread.pass(60_000);

        assertFalse(asked.contains("music card") || asked.contains("music"));
    }

    /**
     * (e) Home on the screen kept after the clip, then MoonCast opened again during the next:
     * the viewer is back in the app, and the return to the cover brings the screen of the music.
     */
    @Test public void afterTheKeptClipTheAppOpenedAgainHasTheMusicScreenAtTheReturn() {
        musicThenItsClipHeld();
        homeOnTheKeptClip();
        appOpenedOnTheClip();
        asked.clear();

        clipTakenBackHeldNoMore();

        assertTrue(asked.contains("music"));
        assertFalse(asked.contains("music card"));
    }

    /**
     * (f) A video alone, its session opened for it, and a video over a mirror are no clip of
     * a music: the screen of the music left asks nothing, and
     * Home over the mirror ends the session under it as before. A video alone the viewer
     * leaves is ended by the core, with the session opened for it.
     */
    @Test public void aVideoAloneOrOverAMirrorIsNoClipOfAMusic() {
        open();
        desk.onMediaShowing(true);
        assertFalse(desk.musicLeftOverItsClip());
        assertFalse(desk.onMediaScreenLeftForElsewhere(true));
        assertFalse("ended by the core", asked.stream().anyMatch(it -> it.startsWith("end on")));
        desk.onMediaShowing(false);

        open();
        desk.onPictureSize(1920, 1080);
        thread.pass(0);
        assertTrue(desk.attachScreen(new Mirror()));
        desk.onSessionCovered(true, 1);
        thread.pass(0);
        desk.onMediaShowing(true);
        assertFalse(desk.musicLeftOverItsClip());
        assertFalse(desk.onMediaScreenLeftForElsewhere(true));
        assertTrue(asked.stream().anyMatch(it -> it.startsWith("end on")));
    }

    @Test public void musicKeepsTheSenderRequestUntilItsWindowIsInFront() {
        open();
        desk.onSoundOpened();
        thread.pass(0);
        shared.onLost();
        assertFalse(asked.stream().anyMatch(s -> s.startsWith("end on ")));
        assertEquals(List.of(true), silenced);
        thread.pass(1_000);
        assertTrue(asked.contains("music"));
        assertEquals(1, asked.stream().filter("request"::equals).count());
        shared.screenInFront(true);
        assertEquals(2, asked.stream().filter("request"::equals).count());
        assertEquals(List.of(true, false), silenced);
        shared.onLost();
        assertTrue("an app taking focus after arrival ends the session",
                asked.stream().anyMatch(s -> s.startsWith("end on ")));
    }

    @Test public void screenMirroringKeepsItsSoundThroughWindowArrival() {
        open();
        desk.onSoundOpened();
        desk.onPictureSize(1280, 720);
        thread.pass(0);
        assertTrue(asked.contains("mirror"));
        shared.onLost();
        assertFalse(asked.stream().anyMatch(s -> s.startsWith("end on ")));
        shared.screenInFront(true);
        assertEquals(2, asked.stream().filter("request"::equals).count());
        shared.onLostForAMoment();
        assertTrue(silenced.get(silenced.size() - 1));
        shared.onRegained();
        assertFalse(silenced.get(silenced.size() - 1));
        shared.onLost();
        assertTrue(asked.stream().anyMatch(s -> s.startsWith("end on ")));
    }

    @Test public void reopeningSoundBeforeTheWindowStillBelongsToTheInitialArrival() {
        open();
        desk.onSoundOpened();
        thread.pass(0);
        desk.onSoundClosed();
        desk.onSoundOpened();
        thread.pass(0);
        shared.onLost();
        assertFalse(asked.stream().anyMatch(s -> s.startsWith("end on ")));
        shared.screenInFront(true);
        assertEquals(3, asked.stream().filter("request"::equals).count());
        // A later reopening in the background must not get another startup exemption.
        shared.screenInFront(false);
        desk.onSoundClosed();
        desk.onSoundOpened();
        thread.pass(0);
        shared.onLost();
        assertTrue(asked.stream().anyMatch(s -> s.startsWith("end on ")));
    }

    private void leaveMusicBeforeItsWindowGainsFocus() {
        open();
        desk.onSoundOpened();
        thread.pass(NowPlaying.OPEN_DELAY_MS);
        shared.onLost();
        NowPlaying.Screen screen = new NowPlaying.Screen() {
            @Override public void onTrackChanged() {}
            @Override public void onMusicEnded() {}
        };
        assertTrue(desk.music().attach(screen));
        desk.music().detach(screen, true);
        assertTrue(asked.contains("music card"));
    }

    @Test public void aLaidMusicCardCompletesArrivalBeforeTheWindowGainsFocus() {
        musicCard = new NowPlaying.Screen() {
            @Override public void onTrackChanged() {}
            @Override public void onMusicEnded() {}
        };
        leaveMusicBeforeItsWindowGainsFocus();
        assertEquals(2, asked.stream().filter("request"::equals).count());
        shared.onLost();
        assertTrue(asked.stream().anyMatch(s -> s.startsWith("end on ")));
    }

    @Test public void aCardThatCouldNotBeLaidWaitsForTheOriginalArrivalDeadline() {
        leaveMusicBeforeItsWindowGainsFocus();
        assertEquals(1, asked.stream().filter("request"::equals).count());
        thread.pass(1_999);
        assertFalse(asked.stream().anyMatch(s -> s.startsWith("end on ")));
        thread.pass(1);
        assertTrue(asked.stream().anyMatch(s -> s.startsWith("end on ")));
        assertEquals("a refused card never takes the focus back", 1,
                asked.stream().filter("request"::equals).count());
    }

    @Test public void theActualServiceReportsPauseDespiteAwaitedAndArrivingSound()
            throws Exception {
        for (int caps : new int[] {2, 3}) {
            SessionDeskTest one = new SessionDeskTest();
            try (ServiceSound sound = one.new ServiceSound()) {
                assertTrue(one.desk.soundAwaited());
                assertTrue(sound.service.soundPlaying());
                sound.caps(1);
                sound.caps(caps);
                sound.assertPaused();
                sound.frame();
                sound.assertPaused();

                one.thread.pass(AwaitedSound.FIRST_FRAME_MS);
                assertFalse(one.desk.soundAwaited());
                sound.frame();
                sound.assertPaused();

                sound.caps(1);
                assertFalse(sound.sink.soundPaused());
                assertTrue(sound.sink.soundArrives(Long.MAX_VALUE));
                assertTrue("caps 1 resumes without a FLUSH", sound.service.soundPlaying());
                assertEquals(MusicFace.State.STREAMING, sound.face().state);
                assertEquals(MusicFace.Sign.PAUSE, sound.face().sign);
            }
        }
    }

    @Test public void theActualServiceKeepsScreenSoundPlayingBeforeItsFirstPicture()
            throws Exception {
        try (ServiceSound sound = new ServiceSound()) {
            sound.caps(2);
            sound.frame();
            sound.assertPaused();
            sound.sink.onVideoOpened();
            for (int caps : new int[] {3, 2}) {
                sound.caps(caps);
                assertFalse(sound.sink.soundPaused());
                assertTrue(sound.sink.soundArrives(Long.MAX_VALUE));
                assertTrue(sound.service.soundPlaying());
                assertEquals(MusicFace.Sign.PAUSE, sound.face().sign);
            }
        }
    }

    @Test public void theActualServiceLetsAnUnpausedClipPlayOverPausedSessionSound()
            throws Exception {
        try (ServiceSound sound = new ServiceSound()) {
            sound.caps(2);
            sound.frame();
            sound.assertPaused();
            PlayerProgress clip = sound.hearClip();
            assertTrue("the clip owns its playback state", sound.service.soundPlaying());
            assertEquals(MusicFace.Sign.PAUSE, sound.face().sign);
            clip.rate(0);
            sound.assertPaused();
        }
    }

    @Test public void theActualServiceKeepsTheMusicFacePlayingBetweenClips() throws Exception {
        try (ServiceSound sound = new ServiceSound()) {
            sound.caps(2);
            sound.frame();
            sound.hearClip();
            field(sound.video, "player", null);
            Field field = sound.video.getClass().getDeclaredField("keptClip");
            field.setAccessible(true);
            Object kept = field.get(sound.video);
            Method begin = kept.getClass().getDeclaredMethod("begin");
            begin.setAccessible(true);
            begin.invoke(kept);
            for (int delay : new int[] {0, 500, 500, 499}) {
                thread.pass(delay);
                assertTrue(sound.service.soundPlaying());
                assertEquals(MusicFace.State.STREAMING, sound.face().state);
                assertEquals(MusicFace.Sign.PAUSE, sound.face().sign);
            }
            thread.pass(1);
            assertFalse(sound.service.soundPlaying());
        }
    }

    /** Runs the service predicate and renderers, without constructing an Android service/output. */
    @Test public void theActualServiceKeepsAKnownPauseWhenAPhotoOrVideoReturns()
            throws Exception {
        for (boolean video : new boolean[] {false, true}) {
            for (boolean closedBeforeLoan : new boolean[] {false, true}) {
                for (int caps : new int[] {2, 3}) {
                    try (SessionSoundRig sound = new SessionSoundRig()) {
                        sound.caps(1);
                        sound.thread.pass(NowPlaying.OPEN_DELAY_MS);
                        sound.caps(caps);
                        sound.thread.pass(7_000);
                        if (closedBeforeLoan) sound.closeSound();
                        sound.lendScreen(video);
                        if (!closedBeforeLoan) sound.closeSound();
                        assertTrue(sound.music().knownPaused());
                        assertFalse("closing really clears the renderer's pending pause",
                                sound.sink.soundPaused());
                        sound.returnScreen();
                        for (long delay : new long[] {0, 2_999, 1, 10_000}) {
                            sound.thread.pass(delay);
                            assertFalse("a known pause overrides the return grace",
                                    sound.desk.soundAwaited());
                            assertFalse(sound.service.soundPlaying());
                            assertEquals(MusicFace.State.PAUSED, sound.face().state);
                            assertEquals(MusicFace.Sign.PLAY, sound.face().sign);
                        }
                    }
                }
            }
        }
    }

    @Test public void theActualServiceKeepsTheReturnGraceWithoutAKnownPause() throws Exception {
        for (boolean video : new boolean[] {false, true}) {
            for (int caps : new int[] {0, 1, 2}) {
                try (SessionSoundRig sound = new SessionSoundRig()) {
                    if (caps == 2) sound.track(new TrackInfo("", "", "Album"));
                    if (caps != 0) sound.caps(caps);
                    sound.thread.pass(NowPlaying.OPEN_DELAY_MS);
                    sound.lendScreen(video);
                    sound.closeSound();
                    sound.returnScreen();
                    assertFalse(sound.music().knownPaused());
                    assertTrue(sound.service.soundPlaying());
                    sound.thread.pass(NowPlaying.CLOSE_DELAY_MS - 1);
                    assertTrue(sound.service.soundPlaying());
                    sound.thread.pass(1);
                    assertFalse(sound.service.soundPlaying());
                }
            }
        }
    }

    @Test public void aPauseReportedDuringTheReturnGraceEndsThatExpectationAtOnce()
            throws Exception {
        try (SessionSoundRig sound = new SessionSoundRig()) {
            sound.caps(1);
            sound.lendScreen(false);
            sound.closeSound();
            sound.returnScreen();
            sound.thread.pass(400);
            assertTrue(sound.service.soundPlaying());
            sound.caps(2);
            assertFalse(sound.desk.soundAwaited());
            assertFalse(sound.service.soundPlaying());
            sound.caps(1);
            sound.openSound();
            assertFalse(sound.music().knownPaused());
            assertTrue("the reopened stream gets its first-frame grace",
                    sound.service.soundPlaying());
        }
    }

    @Test public void anActiveClipStillOwnsPlaybackOverAKnownClosedPause() throws Exception {
        try (SessionSoundRig sound = new SessionSoundRig()) {
            sound.caps(2);
            sound.closeSound();
            sound.lendScreen(true);
            assertTrue("a visible clip still owns its playback", sound.service.soundPlaying());
            PlayerProgress clip = sound.hearClip();
            assertFalse("heard alone, its real player decides", sound.desk.soundAwaited());
            assertTrue(sound.service.soundPlaying());
            assertEquals(MusicFace.Sign.PAUSE, sound.face().sign);
            clip.rate(0);
            assertFalse(sound.service.soundPlaying());
            assertEquals(MusicFace.Sign.PLAY, sound.face().sign);
        }
    }

    private final class ServiceSound implements AutoCloseable {
        final ReceiverService service = allocate(ReceiverService.class);
        final Object video = allocate(Class.forName("tv.mooncast.receiver.media.VideoShow"));
        final PlaybackSink sink;
        final SessionInfo session = TestSessions.of("Phone");

        ServiceSound() throws Exception {
            PlaybackDelay delay = new PlaybackDelay();
            PlaybackStats stats = new PlaybackStats(false);
            PlaybackSink.Pictures pictures = (PlaybackSink.Pictures) Proxy.newProxyInstance(
                    PlaybackSink.Pictures.class.getClassLoader(),
                    new Class<?>[] {PlaybackSink.Pictures.class}, (proxy, method, args) -> null);
            sink = new PlaybackSink(pictures, new AudioRenderer(delay, stats, log), delay,
                    stats, desk);
            MediaPresenter media = allocate(MediaPresenter.class);
            Constructor<?> kept = Class.forName("tv.mooncast.receiver.media.KeptClip")
                    .getDeclaredConstructor(MainThread.class, Runnable.class);
            kept.setAccessible(true);
            field(video, "keptClip", kept.newInstance(thread, (Runnable) () -> {}));
            field(media, "videoShow", video);
            field(service, "media", media);
            field(service, "sink", sink);
            field(service, "desk", desk);
            sink.onSessionOpened(session);
            // Exercise AwaitedSound without opening an Android AudioTrack or decoder.
            desk.onSoundOpened();
            thread.pass(0);
        }

        void caps(int value) throws Exception {
            Method decode = TrackPlaybackState.class.getDeclaredMethod("fromCaps", int.class);
            decode.setAccessible(true);
            sink.onTrackPlaybackState((TrackPlaybackState) decode.invoke(null, value));
            thread.pass(0);
        }

        void frame() throws Exception {
            Constructor<AudioFrame> frame = AudioFrame.class.getDeclaredConstructor(byte[].class,
                    long.class, long.class, long.class);
            frame.setAccessible(true);
            sink.onAudioFrame(frame.newInstance(new byte[] {1}, 0L, 0L, System.nanoTime()));
        }

        PlayerProgress hearClip() throws Exception {
            Object player = allocate(Class.forName("tv.mooncast.receiver.media.LinkPlayer"));
            PlayerProgress progress = new PlayerProgress(1);
            field(player, "progress", progress);
            field(video, "player", player);
            field(video, "unseen", true);
            return progress;
        }

        MusicFace face() {
            NowPlaying<?> music = desk.music();
            return MusicFace.of(music.track(), music.senderName(), service.soundPlaying(),
                    music.silenced(), music.restored(), music.positionMs(), music.durationMs());
        }

        void assertPaused() {
            assertTrue(sink.soundPaused());
            assertFalse(sink.soundArrives(Long.MAX_VALUE));
            assertFalse(service.soundPlaying());
            assertEquals(MusicFace.State.PAUSED, face().state);
            assertEquals(MusicFace.Sign.PLAY, face().sign);
        }

        @Override public void close() {
            sink.onSessionClosed(session);
            thread.pass(0);
        }
    }

    private static void field(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    /** Bypass Android construction only; each called method executes its production body. */
    private static <T> T allocate(Class<T> type) throws Exception {
        Class<?> memory = Class.forName("sun.misc.Unsafe");
        Field singleton = memory.getDeclaredField("theUnsafe");
        singleton.setAccessible(true);
        return type.cast(memory.getMethod("allocateInstance", Class.class)
                .invoke(singleton.get(null), type));
    }
}
