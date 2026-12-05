package tv.mooncast.receiver.media;

import static org.junit.Assert.*;
import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackStatus;

public final class TrackMenuTest {
    private final SenderTracks sender = new SenderTracks();
    private final TelevisionTracks tracks = sender.television();
    private final TrackMenu menu = new TrackMenu();
    private int applied;
    private final TelevisionTracks.Backend backend = () -> applied++;

    private void setup() {
        tracks.attach(backend);
        tracks.catalog(backend, TelevisionTracks.Kind.QUALITY, List.of(
                new TelevisionTracks.Choice(TelevisionTracks.Kind.QUALITY, "720", 720,
                        null, null, false, false, tracks.video()),
                new TelevisionTracks.Choice(TelevisionTracks.Kind.QUALITY, "480", 480,
                        null, null, false, false, tracks.video())), "720");
        menu.open(tracks.menu(TelevisionTracks.Kind.QUALITY), tracks);
    }

    @Test public void arrowsVisitChoicesAndOkCommitsOnlyTheHighlightedOne() {
        setup();
        assertEquals(0, menu.cursor());
        menu.key(KeyEvent.KEYCODE_DPAD_DOWN);
        menu.key(KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals(2, menu.cursor());
        assertEquals(0, applied);
        menu.key(KeyEvent.KEYCODE_DPAD_CENTER);
        assertFalse(menu.open());
        assertEquals(1, applied);
        assertEquals(480, tracks.resolved(TelevisionTracks.Kind.QUALITY).height);
    }

    @Test public void backCancelsAndAnOpenListKeepsTheHudEvenAfterItsTimerExpires() {
        setup();
        OverlayRules rules = new OverlayRules();
        rules.at(0, PlaybackStatus.PLAYING, 0, 60_000, "Movie", false);
        Overlay later = rules.at(60_000, PlaybackStatus.PLAYING, 40_000, 60_000, "Movie", false);
        assertEquals(Overlay.Hud.HIDDEN, later.hud);
        assertEquals(Overlay.Hud.FULL, menu.hold(later).hud);
        assertEquals(later.thousandths, menu.hold(later).thousandths);
        menu.key(KeyEvent.KEYCODE_DPAD_DOWN);
        menu.key(KeyEvent.KEYCODE_BACK);
        assertEquals(0, applied);
        assertSame(later, menu.hold(later));
    }

    @Test public void leftAndRightDoNotSeekAndGamepadFallsBackNormally() {
        setup();
        assertTrue(menu.key(KeyEvent.KEYCODE_DPAD_RIGHT));
        assertTrue(menu.key(KeyEvent.KEYCODE_DPAD_LEFT));
        assertFalse(menu.key(KeyEvent.KEYCODE_BUTTON_A));
        assertEquals(0, menu.cursor());
        assertEquals(0, applied);
    }

    @Test public void speedMenuHasSevenLocalizedChoicesAndCommitsOnlyOnOk() {
        Overlay clip = new OverlayRules().at(0, PlaybackStatus.PLAYING, 0, 60_000, null, false)
                .withSpeed(1);
        List<Float> chosen = new ArrayList<>();
        assertTrue(menu.openSpeed(clip, chosen::add));
        assertEquals(2, menu.cursor());

        List<String> labels = new ArrayList<>();
        for (float rate : VideoSpeeds.OPTIONS) {
            labels.add(VideoSpeeds.label(rate, Locale.FRENCH, "Normale"));
        }
        assertEquals(List.of("0,5×", "0,75×", "Normale", "1,25×", "1,5×", "1,75×", "2×"), labels);

        for (int index = 0; index < labels.size(); index++) {
            menu.openSpeed(clip, chosen::add);
            int direction = index < 2 ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_DOWN;
            for (int step = 0; step < Math.abs(index - 2); step++) menu.key(direction);
            assertEquals(index, chosen.size());
            assertTrue(menu.key(KeyEvent.KEYCODE_DPAD_CENTER));
            assertFalse(menu.open());
        }
        assertEquals(List.of(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f), chosen);
    }

    @Test public void liveClosesAnOpenSpeedMenuAndCannotReopenIt() {
        OverlayRules rules = new OverlayRules();
        Overlay clip = rules.at(0, PlaybackStatus.PLAYING, 0, 60_000, null, false).withSpeed(1.5f);
        List<Float> chosen = new ArrayList<>();
        assertTrue(menu.openSpeed(clip, chosen::add));
        assertEquals(4, menu.selected());
        menu.key(KeyEvent.KEYCODE_DPAD_DOWN);
        Overlay live = rules.at(60_000, PlaybackStatus.PLAYING, 40_000, -1, null, false);
        assertSame(live, menu.hold(live));
        assertFalse(menu.open());
        assertFalse(menu.openSpeed(live, chosen::add));
        assertTrue(chosen.isEmpty());
    }

    @Test public void threeChoicesAreReachedWithoutChangingPlaybackKeys() {
        HudFocus focus = new HudFocus();
        OverlayRules rules = new OverlayRules();
        rules.raised(0);
        focus.seen(rules.at(0, PlaybackStatus.PAUSED, 0, 60_000, "Movie", false));
        assertEquals(ViewerCommand.PLAY_PAUSE, focus.key(KeyEvent.KEYCODE_DPAD_CENTER));
        for (TelevisionTracks.Kind kind : TelevisionTracks.Kind.values()) {
            assertNull(focus.key(KeyEvent.KEYCODE_DPAD_DOWN));
            assertEquals(kind, TrackMenu.kind(focus.focused()));
            assertNull(focus.key(KeyEvent.KEYCODE_DPAD_CENTER));
        }
        for (int i = 0; i < 3; i++) focus.key(KeyEvent.KEYCODE_DPAD_UP);
        assertEquals(HudFocus.Control.PLAY, focus.focused());
        focus.key(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals(ViewerCommand.FORWARD, focus.key(KeyEvent.KEYCODE_DPAD_RIGHT));
    }
}
