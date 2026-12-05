package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import android.view.KeyEvent;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;

/** The shared aim changes presentation, while sender facts keep their own position. */
public final class BarAimIntegrationTest {
    @Test public void aStepRedrawsAtOnceWithoutChangingTheSenderClock() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(30_000);
        long position = rig.music.positionMs();
        int changes = rig.changes;
        rig.down(true, 0);
        assertEquals(position + 10_000, rig.music.barAim().shownPositionMs());
        assertEquals(position, rig.music.positionMs());
        assertTrue("the step does not wait for the view's periodic tick", rig.changes > changes);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        assertTrue(rig.confirmed.isEmpty());
        assertEquals(position, rig.music.positionMs());
    }

    @Test public void aBarWithoutTimesSendsNothing() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.music.onSessionOpened("");
        rig.music.onSoundOpened();
        rig.down(true, 0);
        rig.down(false, 0);
        assertEquals(List.of(), rig.commands);
    }

    @Test public void aSleepingDeviceSendsNoMove() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(30_000);
        rig.awake = false;
        rig.down(true, 0);
        assertEquals(List.of(), rig.commands);
    }

    @Test public void anUnavailableTransportNeverMutesTheMusic() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(30_000);
        long position = rig.music.positionMs();
        rig.tap(true);
        rig.replyLast(MusicCommand.Result.UNAVAILABLE);
        assertEquals(position, rig.music.positionMs());
        assertTrue(rig.confirmed.isEmpty());
        assertTrue(rig.unavailable.isEmpty());
        assertFalse(rig.music.silenced());
    }

    @Test public void anOkIsNeverDiscardedWhileAPositionAwaitsItsAnswer() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(30_000);
        rig.down(true, 0);
        rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(2, rig.commands.size());
        assertEquals(MusicCommand.PAUSE, rig.commands.get(1));
        rig.reply(1, MusicCommand.Result.ACCEPTED);
        rig.advance(100); // Beyond the existing 80 ms duplicate-key guard.
        rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("the second OK resumes even before the position's reply",
                MusicCommand.PLAY, rig.commands.get(2));
        assertTrue(rig.unavailable.isEmpty());
    }

    @Test public void theCardAndTheScreenShareOneAim() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(30_000);
        BarAim screenAim = rig.music.barAim();
        BarAim cardAim = rig.music.barAim();
        assertSame(screenAim, cardAim);
        long from = rig.music.positionMs();
        screenAim.side(true, 0, rig.nowMs);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(115);
        cardAim.side(true, 0, rig.nowMs);
        assertEquals(from + 20_115, screenAim.shownPositionMs());
        rig.advance(115);
        screenAim.side(false, 0, rig.nowMs);
        assertEquals(from + 10_230, cardAim.shownPositionMs());
    }

    @Test public void repeatedTrackInformationDoesNotEraseTheAimOrItsConfirmation() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(30_000);
        rig.tap(true);
        long target = rig.targets().get(0);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(130);
        rig.music.onTrackInfo(new TrackInfo("\u25a1", "", ""), rig.nanoTime());
        assertEquals(target + 130, rig.music.barAim().shownPositionMs());
        rig.report(target + 15, BarAimMusicRig.LENGTH + 999, -230);
        assertEquals(List.of(MusicCommand.position(target)), rig.confirmed);
        assertEquals(BarAim.AppState.MOVING, rig.music.barAim().appState());
    }

    @Test public void aConfirmedMovePreservesAnAcceptedResumeStillWaitingForSound() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(30_000);
        rig.state(true);
        rig.closeStream();
        rig.music.onViewerCommand(MusicCommand.PLAY);
        rig.replyLast(MusicCommand.Result.ACCEPTED);
        rig.reopenStream();
        rig.state(false);
        rig.playing = false; // The reopened output has not played another sample yet.
        assertTrue(rig.music.knownPaused());
        rig.tap(true);
        long target = rig.targets().get(0);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        assertTrue("the unproved acknowledgment keeps the pending sound resume",
                rig.music.knownPaused());
        rig.report(target + 15, BarAimMusicRig.LENGTH, -230);
        assertTrue("movement does not complete a resume before output advances",
                rig.music.knownPaused());
        assertEquals(List.of(MusicCommand.position(target)), rig.confirmed);
        rig.advance(100);
        rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(MusicCommand.PLAY, rig.commands.get(rig.commands.size() - 1));
        rig.advance(30_000);
        assertEquals(rig.music.positionMs(), rig.music.barAim().shownPositionMs());
    }

    @Test public void nextAndPreviousAbandonTheTrailingTarget() {
        for (MusicCommand command : new MusicCommand[] {MusicCommand.NEXT,
                MusicCommand.PREVIOUS}) {
            BarAimMusicRig rig = new BarAimMusicRig();
            rig.open(30_000);
            rig.down(true, 0);
            rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
            rig.advance(115);
            rig.down(true, 0);
            rig.music.onViewerCommand(command);
            rig.replyLast(MusicCommand.Result.ACCEPTED);
            rig.up(true, 0);
            rig.advance(2_000);
            assertEquals("no position for another track", 1, rig.targets().size());
            assertEquals(rig.music.positionMs(), rig.music.barAim().shownPositionMs());
        }
    }

    @Test public void trackChangingKeysAbandonTheTrailingTarget() {
        for (int code : new int[] {KeyEvent.KEYCODE_MEDIA_NEXT,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                KeyEvent.KEYCODE_MEDIA_REWIND}) {
            BarAimMusicRig rig = new BarAimMusicRig();
            rig.open(30_000);
            rig.down(true, 0);
            rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
            rig.advance(115);
            rig.down(true, 0);
            rig.music.onViewerKey(code);
            rig.replyLast(MusicCommand.Result.ACCEPTED);
            rig.up(true, 0);
            rig.advance(2_000);
            assertEquals(1, rig.targets().size());
        }
    }

    @Test public void aSessionEndDiscardsTheTargetAndItsLateReply() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(30_000);
        rig.down(true, 0);
        rig.advance(115);
        rig.down(true, 0);
        rig.music.onSessionClosed();
        rig.reply(0, MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(5_000);
        assertEquals(1, rig.targets().size());
        assertEquals(-1, rig.music.barAim().shownPositionMs());
        assertTrue(rig.confirmed.isEmpty());
    }

    @Test public void picturesDiscardTheMusicAimAndItsWaitingFinalOrder() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(30_000);
        rig.tap(true);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(115);
        rig.tap(true);
        rig.advance(300); // The gesture ended, but its final order still waits for the gap.
        assertEquals(1, rig.targets().size());
        assertTrue(rig.music.barAim().shownPositionMs() > rig.music.positionMs() + 10_000);
        rig.music.onPictures();
        assertEquals("the music preview ends when mirroring takes over",
                rig.music.positionMs(), rig.music.barAim().shownPositionMs());
        rig.advance(1_000);
        assertEquals("no trailing music order reaches the new presentation",
                1, rig.targets().size());
        assertTrue(rig.confirmed.isEmpty());
    }

    @Test public void anAcceptedMoveNeitherAwaitsNorLetsGoAPause() {
        HeldPause held = new HeldPause();
        held.accepted(MusicCommand.PAUSE, 0);
        held.accepted(MusicCommand.position(5_000), 10_000_000L);
        assertTrue(held.takes(TrackPlaybackState.PAUSED, 300_000_000L, true));
        assertFalse(held.takes(TrackPlaybackState.PLAYING, 320_000_000L, true));
        held.accepted(MusicCommand.position(15_000), 400_000_000L);
        assertFalse(held.takes(TrackPlaybackState.PLAYING, 450_000_000L, true));
    }
}
