package tv.mooncast.receiver.media;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.media.DirectMusicClipTest.Fixture;

public class ClipHandoverLoggingTest {
    @Test public void aLateSuccessorAfterLeavingTheDirectKeptScreenNamesTheElapsedTime() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = f.play();
            f.attach();
            f.prepare(first);
            first.reports.onEnd();
            f.media.leaveKeptScreen(f, ScreenStop.VIEWER_LEFT, false, () -> false);
            f.main.pass(1_600);
            f.play();
            assertEquals(List.of("A play came too late for the music clip card, 1600"
                    + " ms after the previous clip ended"), handoverLines(f));
        }
    }

    @Test public void onlyTheSameMusicSenderCanBeLateForItsBubble() {
        for (boolean music : new boolean[] {false, true}) {
            for (boolean keptScreen : new boolean[] {false, true}) {
                for (int scenario = 0; scenario < 6; scenario++) {
                    try (Fixture f = new Fixture()) {
                        f.music = music;
                        NotingPlayer first = f.play(scenario == 3 ? "com.google.ios.youtube"
                                : DirectMusicClipTest.MUSIC, "sender-a");
                        f.attach();
                        f.prepare(first);
                        if (!keptScreen && (music || scenario != 3)) f.leave(false);
                        first.reports.onEnd();
                        if (keptScreen) f.media.leaveKeptScreen(f, ScreenStop.VIEWER_LEFT,
                                false, () -> music);
                        f.main.pass(1_600);
                        if (scenario == 4) f.mirror = true;
                        if (scenario == 5) f.music = !music;
                        f.play(scenario == 1 ? "com.google.ios.youtube"
                                : scenario == 2 ? "com.apple.mobilesafari"
                                : DirectMusicClipTest.MUSIC,
                                scenario == 0 ? "sender-b" : "sender-a");
                        assertEquals("scenario=" + scenario + " music=" + music
                                + " keptScreen=" + keptScreen, List.of(), handoverLines(f));
                    }
                }
            }
        }
    }

    @Test public void successionAndLatePlayLogElapsedTimeWithoutSenderIdentity() {
        for (boolean timerRan : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                NotingPlayer first = f.play();
                f.attach();
                f.prepare(first);
                f.leave(false);
                first.reports.onEnd();
                f.main.pass(700);
                NotingPlayer second = f.play();
                assertEquals(List.of("The music clip follows in the card, 700"
                        + " ms after the previous clip ended"), handoverLines(f));
                f.prepare(second);
                second.reports.onEnd();
                if (timerRan) f.main.pass(1_600);
                else f.main.elapseWithoutRunning(1_600);
                f.play();
                assertEquals(List.of("The music clip follows in the card, 700"
                        + " ms after the previous clip ended", "A play came too late for the"
                        + " music clip card, 1600 ms after the previous clip ended"), handoverLines(f));
                for (String line : f.lines) {
                    assertFalse(line.contains("02005e10abc1"));
                    assertFalse(line.contains("play-0"));
                }
            }
        }
    }

    private List<String> handoverLines(Fixture f) {
        return f.lines.stream().filter(line -> line.startsWith("The music clip follows")
                || line.startsWith("A play came too late for the music clip card")).toList();
    }

    @Test public void playThatDoesNotFollowWritesNoFollowingLine() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = f.play();
            f.attach();
            f.prepare(first);
            f.play(DirectMusicClipTest.MUSIC, "sender-b");
            assertEquals(List.of(), handoverLines(f));
        }
    }

    @Test public void playLongAfterAnExpiredGapIsNotCalledLate() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = f.play();
            f.attach();
            f.prepare(first);
            f.leave(false);
            first.reports.onEnd();
            f.main.pass(MusicClips.FOLLOW_MS);
            f.main.pass(60_000);
            f.play();
            assertEquals(List.of(), handoverLines(f));
        }
    }

    @Test public void clipEndedOnItsScreenIsNeverLateForACard() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = f.play();
            f.attach();
            f.prepare(first);
            first.reports.onEnd();
            assertTrue(f.media.keepsScreen());
            f.main.pass(2_000);
            f.play();
            assertEquals(List.of(), handoverLines(f));
        }
    }

    @Test public void latePlayIsSaidOnce() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = f.play();
            f.attach();
            f.prepare(first);
            f.leave(false);
            first.reports.onEnd();
            f.main.pass(1_600);
            f.play();
            assertEquals(List.of("A play came too late for the music clip card, 1600"
                    + " ms after the previous clip ended"), handoverLines(f));
            f.main.pass(1_000);
            f.play();
            assertEquals(List.of("A play came too late for the music clip card, 1600"
                    + " ms after the previous clip ended"), handoverLines(f));
        }
    }

    @Test public void forgottenExpiryWritesNoLateLine() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = f.play();
            f.attach();
            f.prepare(first);
            f.leave(false);
            first.reports.onEnd();
            f.main.pass(MusicClips.FOLLOW_MS);
            f.media.onSessionEnded();
            f.main.pass(500);
            f.play();
            assertEquals(List.of(), handoverLines(f));
        }
    }
}
