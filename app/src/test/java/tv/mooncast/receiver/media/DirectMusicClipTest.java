package tv.mooncast.receiver.media;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.view.SurfaceHolder;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.SoundFocus;

/** Direct music clips use the same unseen player, with the existing address-sound card. */
public class DirectMusicClipTest {
    static final String MUSIC = "com.google.ios.youtubemusic";

    static final class Card implements SoundCard {
        Overlay now;
        Runnable hide;
        boolean lifted;
        @Override public void forMusicClip(Runnable hide) { this.hide = hide; }
        @Override public void show(Overlay now) { this.now = now; }
        @Override public void lift() { lifted = true; }
    }

    static final class Fixture implements AutoCloseable, MediaPresenter.Host,
            SoundFocus.Platform, MediaPresenter.Screen {
        final HandRunThread main = new HandRunThread();
        final SharedFocus focus = new SharedFocus(this, main);
        final List<NotingPlayer> players = new ArrayList<>();
        final List<Card> cards = new ArrayList<>();
        final List<PlaybackStatus> statuses = new ArrayList<>();
        final List<FailureCause> failures = new ArrayList<>();
        final List<Boolean> musicCards = new ArrayList<>();
        final List<SessionFacts> initial = new ArrayList<>();
        final List<String> lines = new ArrayList<>();
        final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
                SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
                (proxy, method, args) -> null);
        final MediaPresenter media = new MediaPresenter(main, reports -> {
            NotingPlayer player = new NotingPlayer(reports);
            player.loaded = () -> {
                if (this.synchronousSound) reports.onLoaded(90_000, 0, 0);
            };
            players.add(player);
            return player;
        }, this, new ReceiverLog() {
            @Override public void info(String line) { lines.add(line); }
            @Override public void warn(String line, Throwable cause) { lines.add(line); }
        }, 1920, 1080);
        SessionFacts latest;
        int sessionCloses;
        int screens;
        int ended;
        int viewerLeft;
        int yielded;
        int requests;
        int abandoned;
        int asleep;
        boolean mirror;
        boolean music;
        boolean awake = true;
        boolean synchronousSound;
        Runnable seen = () -> {};
        Runnable viewerStop = () -> {};
        Runnable sleepStop = () -> {};
        java.util.function.Consumer<Boolean> showing = shown -> {};
        java.util.function.Consumer<Boolean> clip = unseen -> {};

        Fixture() {
            media.trial().holdStarts(0);
            media.picturesUnder(() -> mirror);
            media.musicUnder(() -> music);
            SharedFocus.Part part = focus.part();
            part.tell(media.presentOn(new Presence.Session() {
                @Override public void open(SessionFacts facts) { initial.add(facts); latest = facts; }
                @Override public void say(SessionFacts facts) { latest = facts; }
                @Override public void close() { sessionCloses++; }
            }, part));
        }
        @Override public void onShowing(boolean shown) { showing.accept(shown); }
        @Override public void openMediaScreen() { screens++; }
        @Override public void onViewerLeft() { viewerLeft++; viewerStop.run(); }
        @Override public void onPlaybackTaken() { yielded++; }
        @Override public boolean hasSenderSession() { return true; }
        @Override public boolean mayLaySoundCards() { return true; }
        @Override public SoundCard laySoundCard() {
            Card card = new Card();
            cards.add(card);
            return card;
        }
        @Override public void onClipUnseen(boolean unseen) {
            musicCards.add(unseen);
            clip.accept(unseen);
            if (!unseen) seen.run();
        }
        @Override public void sayFailure(FailureCause cause) { failures.add(cause); }
        @Override public boolean deviceAwake() { return awake; }
        @Override public void onClipEndedAsleep() { asleep++; sleepStop.run(); }
        @Override public boolean request() { requests++; return true; }
        @Override public void abandon() { abandoned++; }
        @Override public void close() { media.shutdown(); }
        @Override public void onVideo() {}
        @Override public void onVideoSize(int width, int height) {}
        @Override public void onSoundOnly(boolean sound) {}
        @Override public void onOverlay(Overlay shown) {}
        @Override public void onPhoto(Bitmap photo) {}
        @Override public void onMediaEnded() { ended++; media.clearDisplay(surface); }

        NotingPlayer play(String client, String sender) {
            media.onPlay(new PlaybackRequest("https://example.test/clip-" + players.size(),
                    0, 0, 1, Map.of("clientBundleID", client)).withSenderSession("play-" + players.size())
                    .withSenderDevice(sender.equals("sender-a") ? "0x02005e10abc1"
                            : "0x02005e10abc2"),
                    statuses::add);
            main.pass(0);
            return players.get(players.size() - 1);
        }
        NotingPlayer play() { return play(MUSIC, "sender-a"); }
        void attach() {
            assertTrue(media.attach(this));
            media.setDisplay(surface);
            focus.screenInFront(true);
        }
        void prepare(NotingPlayer player) { player.reports.onLoaded(90_000, 1920, 1080); }
        void leave(boolean closing) {
            assertFalse(media.onScreenStopped(this, ScreenStop.VIEWER_LEFT, closing, () -> music));
            focus.screenInFront(false);
        }
        Card card() { return cards.get(cards.size() - 1); }
        void pause() { media.onRate(0); main.pass(0); }
        void assertBubble(NotingPlayer player) {
            assertFalse(player.released);
            assertFalse(player.picturesNeeded);
            assertFalse(player.onScreen);
            assertNotNull(card().hide);
            assertFalse(card().lifted);
            assertFalse(media.attach(this));
            assertEquals(0, viewerLeft);
            assertEquals(0, yielded);
        }
        void error(NotingPlayer player, int code) {
            player.reports.onError(Failures.ofMedia3(code, false, 0, null,
                    ClockDoubt.WRITTEN_MS), "media3 error " + code);
        }
    }

    @Test public void homeOrAScreenThatClosesKeepsTheSamePlayerItsClockAndItsSoundInACard() {
        for (boolean closing : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                NotingPlayer player = f.play();
                assertEquals(PlaybackStatus.LOADING, f.initial.get(0).status);
                assertEquals(1, f.screens);
                f.attach();
                f.prepare(player);
                player.positionMs = 32_000;
                f.main.pass(250);
                int pauses = player.pauses;
                f.leave(closing);
                f.assertBubble(player);
                assertTrue(player.running);
                assertEquals(pauses, player.pauses);
                assertEquals(32, f.media.playbackState().positionSeconds, 0.001);
                assertEquals("0:32", SoundFace.of(f.card().now).played);
                assertEquals("", SoundFace.of(f.card().now).title);
                player.reports.onTitle("Track title");
                assertEquals("Track title", SoundFace.of(f.card().now).title);
                assertTrue(f.musicCards.isEmpty());
                f.main.pass(20_000);
                assertFalse(player.released);
                assertEquals(1, f.players.size());
            }
        }
    }

    @Test public void ordinaryVideosStillEndOnHomeOrAsTheirScreenCloses() {
        for (String client : List.of("com.google.ios.youtube", "com.apple.WebKit.GPU")) {
            for (boolean closing : new boolean[] {false, true}) {
                try (Fixture f = new Fixture()) {
                    NotingPlayer player = f.play(client, "sender-a");
                    f.attach();
                    f.prepare(player);
                    f.leave(closing);
                    assertTrue(player.released);
                    assertEquals(1, f.viewerLeft);
                    assertTrue(f.cards.isEmpty());
                }
            }
        }
    }

    @Test public void rateZeroUsesTheExistingPausedFaceAndKeepsFocusWithoutAwakeFlag() {
        try (Fixture f = new Fixture()) {
            NotingPlayer player = f.play();
            f.attach();
            f.prepare(player);
            f.leave(false);
            f.pause();
            SoundFace face = SoundFace.of(f.card().now);
            assertEquals(SoundFace.Line.PAUSED, face.line);
            assertFalse(face.keepsAwake);
            assertFalse(player.running);
            assertEquals(0, f.abandoned);
            f.focus.onLostForAMoment();
            f.focus.onRegained();
            assertFalse(player.running);
            f.media.onRate(1);
            f.main.pass(0);
            assertTrue(player.running);
            assertFalse(player.picturesNeeded);
        }
    }

    @Test public void reopeningWaitsForTheSurfaceToRestorePicturesWithoutPausingSound() {
        try (Fixture f = new Fixture()) {
            NotingPlayer player = f.play();
            f.attach();
            f.prepare(player);
            f.leave(false);
            player.positionMs = 43_000;
            int pauses = player.pauses;
            Card card = f.card();
            f.media.onAppHome(true, false);
            assertTrue(card.lifted);
            assertEquals(2, f.screens);
            assertFalse(player.picturesNeeded);
            assertTrue(player.running);
            f.attach();
            assertTrue(player.picturesNeeded);
            assertTrue(player.running);
            assertEquals(43_000, player.positionMs);
            assertEquals(pauses, player.pauses);
            assertEquals(1, f.players.size());
        }
    }

    @Test public void nextTrackAfterStopOrNaturalEndStaysInTheBubbleFromItsFirstLoad() {
        for (boolean stop : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                NotingPlayer first = f.play();
                f.attach();
                f.prepare(first);
                f.leave(false);
                Card old = f.card();
                if (stop) { f.media.onTakenBack(); f.main.pass(0); }
                else first.reports.onEnd();
                assertFalse(old.lifted);
                assertFalse(f.media.keepsScreen());
                f.main.pass(500);
                NotingPlayer next = f.play();
                assertFalse("no video decoder even while loading", next.picturesAtLoad);
                f.prepare(next);
                f.assertBubble(next);
                assertTrue(next.running);
                assertEquals(1, f.screens);
                assertEquals(1, f.initial.size());
                assertSame(old, f.card());
                assertEquals(0, f.sessionCloses);
                assertEquals(0, f.abandoned);
                assertEquals(1, f.requests);
            }
        }
    }

    @Test public void reopeningBetweenTracksChoosesTheScreenForTheNextClip() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = f.play();
            f.attach();
            f.prepare(first);
            f.leave(false);
            f.media.onTakenBack();
            f.main.pass(0);
            f.media.onAppHome(true, false);
            NotingPlayer next = f.play();
            assertTrue(next.picturesAtLoad);
            assertEquals(2, f.screens);
            f.attach();
            f.prepare(next);
            assertTrue(next.running);
            assertTrue(next.picturesNeeded);
        }
    }

    @Test public void anotherSenderOrACompletedReturnDoesNotInheritTheBubble() {
        for (boolean returns : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                NotingPlayer first = f.play();
                f.attach();
                f.prepare(first);
                f.leave(false);
                if (returns) { f.media.onAppHome(true, false); f.attach(); }
                f.media.onTakenBack();
                f.main.pass(0);
                NotingPlayer next = f.play(MUSIC, returns ? "sender-a" : "sender-b");
                assertTrue(next.picturesAtLoad);
                if (!returns) assertEquals(2, f.screens);
                else assertTrue("the next clip uses the kept surface", next.onScreen);
            }
        }
    }

    @Test public void permanentFocusLossOrReclaimedDecoderYieldsSilentlyFromTheBubble() {
        for (boolean decoder : new boolean[] {false, true}) {
            for (boolean paused : new boolean[] {false, true}) {
                try (Fixture f = new Fixture()) {
                    NotingPlayer player = f.play();
                    f.attach();
                    f.prepare(player);
                    f.leave(false);
                    if (paused) f.pause();
                    if (decoder) f.error(player, 4006); else f.focus.onLost();
                    assertEquals(1, f.yielded);
                    assertTrue(player.released);
                    assertTrue(f.card().lifted);
                    assertFalse(f.media.showing());
                    assertTrue(f.failures.isEmpty());
                }
            }
        }
    }

    @Test public void anEarlyDepartureKeepsThePlayDeadlineAndDoesNotWaitForAScreen() {
        try (Fixture f = new Fixture()) {
            NotingPlayer player = f.play();
            f.attach();
            f.main.pass(560);
            f.focus.onLost();
            f.leave(false);
            assertEquals(0, f.yielded);
            f.main.pass(2_439);
            assertEquals(0, f.yielded);
            f.main.pass(1);
            assertEquals(1, f.yielded);
            assertTrue(player.released);
            assertTrue(f.card().lifted);
            assertTrue(f.failures.isEmpty());
        }
    }

    @Test public void theMeasuredEarlyLossIsRecoveredWhenTheBubbleStartsBeforeTheDeadline() {
        try (Fixture f = new Fixture()) {
            NotingPlayer player = f.play();
            f.attach();
            f.main.pass(560);
            f.focus.onLost();
            f.leave(false);
            f.main.pass(1_840);
            f.prepare(player);
            assertTrue(player.running);
            assertEquals(2, f.requests);
            f.main.pass(20_000);
            f.assertBubble(player);
        }
    }

    @Test public void immediateSoundOnlyPreparationOfTheNextTrackStillGivesAnInteractiveCard() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = f.play();
            f.attach();
            f.prepare(first);
            f.leave(false);
            f.media.onTakenBack();
            f.main.pass(0);
            f.synchronousSound = true;
            NotingPlayer next = f.play();
            assertFalse(next.picturesAtLoad);
            f.assertBubble(next);
            assertTrue(next.running);
            assertEquals(1, f.cards.size());
        }
    }

    @Test public void theFollowingBubbleYieldsEvenBeforeItsSoundCanStart() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = f.play();
            f.attach();
            f.prepare(first);
            f.leave(false);
            f.media.onTakenBack();
            f.main.pass(500);
            NotingPlayer next = f.play();
            f.main.pass(560);
            f.focus.onLost();
            assertEquals(1, f.yielded);
            assertTrue(next.released);
            assertTrue(f.card().lifted);
            assertEquals(1, f.requests);
            assertTrue(f.failures.isEmpty());
        }
    }

    @Test public void aLateDepartureCannotLayACardAfterItsArrivalYields() {
        try (Fixture f = new Fixture()) {
            NotingPlayer player = f.play();
            f.attach();
            f.main.pass(500);
            f.focus.onLost();
            f.main.elapseWithoutRunning(3_000);
            f.leave(false);
            assertEquals(1, f.yielded);
            assertTrue(player.released);
            assertFalse(f.media.showing());
            assertTrue(f.cards.isEmpty());
            assertTrue(f.musicCards.isEmpty());
            assertTrue(f.failures.isEmpty());
        }
    }

    @Test public void hidingTheCardDoesNotStopTheClipAndOpeningTheAppBringsItsImageBack() {
        try (Fixture f = new Fixture()) {
            NotingPlayer player = f.play();
            f.attach();
            f.prepare(player);
            f.leave(false);
            Card card = f.card();
            card.hide.run();
            assertTrue(card.lifted);
            assertTrue(player.running);
            f.media.onAppHome(true, false);
            f.attach();
            assertTrue(player.picturesNeeded);
            assertTrue(player.running);
        }
    }

    @Test public void endingTheSenderOrStoppingTheClipForgetsItsBubbleChoice() {
        for (boolean session : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                NotingPlayer first = f.play();
                f.attach();
                f.prepare(first);
                f.leave(false);
                if (session) f.media.onSessionEnded();
                else f.media.onViewer(ViewerCommand.STOP);
                assertTrue(first.released);
                NotingPlayer next = f.play();
                assertTrue(next.picturesAtLoad);
                assertEquals(2, f.screens);
            }
        }
    }

    @Test public void aTrueFormatFailureStillShowsItsExistingCard() {
        try (Fixture f = new Fixture()) {
            NotingPlayer player = f.play();
            f.attach();
            f.prepare(player);
            f.leave(false);
            f.error(player, 4003);
            assertEquals(List.of(FailureCause.UNSUPPORTED), f.failures);
            assertEquals(0, f.yielded);
            assertTrue(f.card().lifted);
        }
    }

    @Test public void mirroringAndAnExistingMusicSessionKeepTheirOwnDepartureRules() {
        for (boolean mirror : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                f.mirror = mirror;
                f.music = !mirror;
                NotingPlayer player = f.play();
                if (mirror) assertEquals(0, f.screens);
                f.prepare(player);
                f.attach();
                f.leave(false);
                assertTrue(f.cards.isEmpty());
                if (mirror) assertTrue(player.released);
                else {
                    assertTrue(player.running);
                    assertFalse(player.picturesNeeded);
                    assertEquals(List.of(true), f.musicCards);
                }
            }
        }
    }

    @Test public void aClipAfterTheMusicStreamUsesItsMusicCardInsteadOfTheDirectCard() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = f.play();
            f.attach();
            f.prepare(first);
            f.leave(false);
            Card direct = f.card();
            f.music = true;
            NotingPlayer next = f.play();
            f.prepare(next);
            f.attach();
            f.leave(false);
            assertTrue(direct.lifted);
            assertEquals(1, f.cards.size());
            assertEquals(List.of(true), f.musicCards);
            assertTrue(next.running);
            assertFalse(next.picturesNeeded);
        }
    }

    @Test public void sleepEndsTheBubbleEvenPausedAndSaverKeepsAnOnScreenPause() {
        for (boolean paused : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                NotingPlayer player = f.play();
                f.attach();
                f.prepare(player);
                f.leave(false);
                if (paused) f.pause();
                f.media.onDeviceAsleep();
                assertTrue(player.released);
                assertTrue(f.card().lifted);
                assertEquals(1, f.asleep);
            }
        }
        try (Fixture f = new Fixture()) {
            NotingPlayer player = f.play();
            f.attach();
            f.prepare(player);
            f.pause();
            f.media.clearDisplay(f.surface);
            assertTrue(f.media.onScreenStopped(f, ScreenStop.DEVICE_TOOK_IT, false, () -> false));
            assertFalse(player.released);
            assertTrue(f.cards.isEmpty());
            f.attach();
            assertFalse(player.running);
        }
    }
}
