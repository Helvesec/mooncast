package tv.mooncast.receiver.music;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/**
 * Whether the sound of a session is on its way, so that the card of the music does not say
 * "En pause" meanwhile: the trial of 18 November 2026, sixteen returns from the clip to the
 * cover of the track, the sound of the iPhone closed under the clip and opened again 0.35 to
 * 0.44 s after it.
 */
public final class AwaitedSoundTest {
    /** A task asked for later, and when it comes due. */
    private static final class Due {
        final Runnable task;
        final long atMs;

        Due(Runnable task, long atMs) {
            this.task = task;
            this.atMs = atMs;
        }
    }

    private final List<Due> due = new ArrayList<>();
    private long nowMs;
    private final AwaitedSound sound = new AwaitedSound(
            (task, delayMs) -> due.add(new Due(task, nowMs + delayMs)));

    /** Lets {@code millis} pass, running what comes due meanwhile, in order. */
    private void pass(long millis) {
        long until = nowMs + millis;
        while (true) {
            Due next = null;
            for (Due one : due) {
                if (one.atMs <= until && (next == null || one.atMs < next.atMs)) next = one;
            }
            if (next == null) break;
            due.remove(next);
            nowMs = next.atMs;
            next.task.run();
        }
        nowMs = until;
    }

    /** The music plays, the sender hands over its clip and closes its sound under it. */
    private void underTheClip() {
        sound.onSoundOpened();
        pass(AwaitedSound.FIRST_FRAME_MS);
        sound.onScreenLent();
        sound.onSoundClosed();
    }

    @Test public void underTheClipOfItsSenderTheSoundIsAwaited() {
        underTheClip();
        assertTrue(sound.awaited(false));
        pass(60_000);
        assertTrue("for as long as the clip has the screen", sound.awaited(false));
    }

    /** Heard alone under the card of the music, the player of the clip says whether it plays. */
    @Test public void aClipHeardAloneLeavesItToItsPlayer() {
        underTheClip();
        sound.onClipHeardAlone(true);
        assertFalse(sound.awaited(false));
        sound.onClipHeardAlone(false);
        assertTrue("seen again, over the music", sound.awaited(false));
    }

    @Test public void backFromTheClipTheSoundIsAwaitedUntilItOpens() {
        underTheClip();
        sound.onScreenReturned(false);
        assertTrue(sound.awaited(false));
        pass(400);
        assertTrue(sound.awaited(false));
        sound.onSoundOpened();
        assertTrue("before its first frame", sound.awaited(false));
        pass(AwaitedSound.FIRST_FRAME_MS);
        assertFalse("open, its frames say whether it plays", sound.awaited(false));
    }

    @Test public void backFromTheClipNoSoundForTheDelayOfTheMusicIsAPause() {
        underTheClip();
        sound.onScreenReturned(false);
        pass(NowPlaying.CLOSE_DELAY_MS - 1);
        assertTrue(sound.awaited(false));
        pass(1);
        assertFalse(sound.awaited(false));
    }

    /** The viewer stopped the clip here: its sender read "stopped", and opens no sound again. */
    @Test public void aClipStoppedHereIsAPauseOnceItsScreenIsBack() {
        underTheClip();
        sound.onStoppedHere();
        assertTrue("still lent", sound.awaited(false));
        sound.onScreenReturned(false);
        assertFalse(sound.awaited(false));
    }

    /** A stop here of something else, outside a loan, is not kept for the next return. */
    @Test public void aStopHereOutsideALoanIsForgotten() {
        sound.onStoppedHere();
        underTheClip();
        sound.onScreenReturned(false);
        assertTrue(sound.awaited(false));
    }

    @Test public void aKnownPauseSuppressesTheWaitAfterTheScreenReturnsOrSoundOpens() {
        underTheClip();
        assertTrue("the visible clip still owns playback", sound.awaited(true));
        sound.onScreenReturned(false);
        assertFalse("the returned track is already paused", sound.awaited(true));
        assertTrue("without that pause the normal return grace remains", sound.awaited(false));
        pass(NowPlaying.CLOSE_DELAY_MS);
        assertFalse(sound.awaited(false));

        sound.onSoundOpened();
        assertFalse("an opening does not end a known pause", sound.awaited(true));
        assertTrue("a playing stream keeps its first-frame grace", sound.awaited(false));
    }

    @Test public void aSoundThatOpensIsAwaitedTwoSecondsThenItsSilenceIsAPause() {
        sound.onSoundOpened();
        pass(300);
        assertTrue(sound.awaited(false));
        pass(AwaitedSound.FIRST_FRAME_MS - 300);
        assertFalse(sound.awaited(false));
    }

    @Test public void aSoundThatClosesIsAPauseAtOnce() {
        sound.onSoundOpened();
        sound.onSoundClosed();
        assertFalse(sound.awaited(false));
        pass(AwaitedSound.FIRST_FRAME_MS);
        assertFalse(sound.awaited(false));
    }

    /** A delay that ends late, after a sound opened again, does not cut the new wait short. */
    @Test public void aDelayThatEndsLateDoesNothing() {
        sound.onSoundOpened();
        pass(1_500);
        sound.onSoundClosed();
        sound.onSoundOpened();
        pass(600);
        assertTrue(sound.awaited(false));
        underTheClip();
        sound.onScreenReturned(false);
        pass(2_000);
        sound.onScreenLent();
        sound.onScreenReturned(false);
        pass(NowPlaying.CLOSE_DELAY_MS - 1_000);
        assertTrue(sound.awaited(false));
    }

    @Test public void aSoundOpenAsTheScreenIsBackIsNotAwaited() {
        sound.onScreenLent();
        sound.onScreenReturned(true);
        assertFalse(sound.awaited(false));
    }

    @Test public void theEndOfTheSessionAwaitsNothing() {
        underTheClip();
        sound.forget();
        assertFalse(sound.awaited(false));
        underTheClip();
        sound.onScreenReturned(false);
        sound.forget();
        assertFalse(sound.awaited(false));
        sound.onSoundOpened();
        sound.forget();
        assertFalse(sound.awaited(false));
    }
}
