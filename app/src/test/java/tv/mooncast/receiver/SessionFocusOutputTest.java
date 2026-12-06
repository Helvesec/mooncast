package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import java.lang.reflect.Constructor;
import java.util.Arrays;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.SenderClock;
import tv.mooncast.receiver.airplay.TestSessions;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.media.HandRunThread;
import tv.mooncast.receiver.media.KeptScreen;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.SoundFocus;
import tv.mooncast.receiver.playback.FocusOutputProbe;

/** Session decisions pass through the service's real host into the player's output. */
public final class SessionFocusOutputTest {
    private static final AudioFormat FORMAT = new AudioFormat(AudioFormat.Codec.ALAC,
            44_100, 2, 352);

    private static final class Rig implements AutoCloseable {
        final HandRunThread main = new HandRunThread();
        final FocusOutputProbe output = new FocusOutputProbe();
        final SharedFocus focus;
        final SessionDesk desk;
        final SessionInfo session = TestSessions.of("Sender");
        boolean granted = true;
        boolean audible = true;
        int requests;

        Rig() throws Exception {
            ReceiverService service = allocate(ReceiverService.class);
            field(service, "audio", output.renderer);
            Class<?> hostClass = Arrays.stream(ReceiverService.class.getNestMembers())
                    .filter(SessionDesk.Host.class::isAssignableFrom).findFirst().orElseThrow();
            Constructor<?> constructor = hostClass.getDeclaredConstructor(ReceiverService.class);
            constructor.setAccessible(true);
            SessionDesk.Host serviceHost = (SessionDesk.Host) constructor.newInstance(service);
            focus = new SharedFocus(new SoundFocus.Platform() {
                @Override public boolean request() { requests++; return granted; }
                @Override public boolean canPlaySound() { return granted && audible; }
                @Override public void abandon() {}
            }, main);
            VolumeBoard volumes = new VolumeBoard(new WhileInFront.Timer() {
                @Override public void after(long delay, Runnable task) {
                    main.postDelayed(task, delay);
                }
                @Override public void cancel(Runnable task) { main.removeCallbacks(task); }
            }, main::nowMs, ReceiverLog.NONE);
            desk = new SessionDesk(main, ReceiverLog.NONE, () -> "", new KeptScreen.Holder() {
                @Override public boolean holdsScreen() { return false; }
            }, () -> 0, volumes, focus.part(), image -> null, () -> new SessionDesk.Cards() {
                @Override public void openMirror() {}
                @Override public void openMusic() {}
                @Override public NowPlaying.Screen layMusicCard() { return null; }
            }, new SessionDesk.Host() {
                @Override public void onSession(boolean open) {}
                @Override public void lookAtLifetime() {}
                @Override public void picturesHidden(boolean hidden) {}
                @Override public void endSession(SessionInfo target) {}
                @Override public void soundSilenced(boolean silenced) {
                    serviceHost.soundSilenced(silenced);
                }
                @Override public void soundFocusChanged(SessionInfo target, boolean audible) {
                    serviceHost.soundFocusChanged(target, audible);
                }
            });
            field(session, "clock", new SenderClock());
            session.clock.onExchange(0, 0, 0, 0);
            output.renderer.onSessionOpened(session.clock);
            desk.onSessionOpened(session);
            main.pass(0);
        }

        void openStream() {
            output.renderer.onFormat(FORMAT);
            desk.onSoundOpened();
        }

        @Override public void close() {
            output.renderer.onClosed();
            desk.onSessionClosed();
            main.pass(0);
            desk.ending();
        }
    }

    @Test public void theFirstGrantReachesThePcmOutputThroughTheService() throws Exception {
        try (Rig rig = new Rig()) {
            rig.openStream();
            assertEquals(0f, rig.output.nextGain(), 0f);
            rig.main.pass(0);
            assertEquals(1f, rig.output.nextGain(), 0f);
            rig.focus.screenInFront(true);
            rig.focus.onLostForAMoment();
            assertEquals(0f, rig.output.nextGain(), 0f);
            rig.focus.onRegained();
            assertEquals(1f, rig.output.nextGain(), 0f);
        }
    }

    @Test public void aReopenedStreamNeedsANewDecisionEvenWithARetainedShare() throws Exception {
        try (Rig rig = new Rig()) {
            rig.openStream();
            assertEquals(0f, rig.output.nextGain(), 0f);
            rig.main.pass(0);
            assertEquals(1f, rig.output.nextGain(), 0f);
            rig.desk.onTrackInfo(new TrackInfo("Audio", "", ""));
            rig.main.pass(NowPlaying.OPEN_DELAY_MS);
            assertTrue(rig.desk.music().attach(new NowPlaying.Screen() {
                @Override public void onTrackChanged() {}
                @Override public void onMusicEnded() {}
            }));
            rig.focus.screenInFront(true);
            rig.output.renderer.onClosed();
            rig.desk.onSoundClosed();
            rig.main.pass(0);
            assertEquals(0f, rig.output.nextGain(), 0f);
            rig.openStream();
            assertEquals(0f, rig.output.nextGain(), 0f);
            rig.main.pass(0);
            assertEquals(1f, rig.output.nextGain(), 0f);
            assertEquals("the presentation retained its focus share", 1, rig.requests);
        }
    }

    @Test public void aDelayedGrantReachesTheSamePcmOutputThroughTheService() throws Exception {
        try (Rig rig = new Rig()) {
            rig.audible = false;
            rig.openStream();
            assertEquals(0f, rig.output.nextGain(), 0f);
            rig.main.pass(0);
            assertEquals(0f, rig.output.gain, 0f);
            rig.audible = true;
            rig.focus.onRegained();
            assertEquals(1f, rig.output.nextGain(), 0f);
            assertEquals("the grant does not reopen the stream or request focus again",
                    1, rig.requests);
        }
    }
}
