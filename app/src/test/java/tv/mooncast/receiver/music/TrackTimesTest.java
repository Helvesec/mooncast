package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import java.lang.reflect.Method;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.playback.AudioPosition;

/** Independently arriving sheets and RTP progress pass through the production music model. */
public class TrackTimesTest {
    static final int RATE = 44_100;
    static final class Rig implements MusicHost {
        final Object generation = new Object();
        final NowPlaying<String> music = new NowPlaying<>(this, () -> false);
        AudioPosition.Snapshot output;
        long ns;
        Rig() { music.onSessionOpened("Sender"); music.onSoundOpened(); }
        void at(long ms) { ns = (40_000 + ms) * 1_000_000L; }
        void sheet(long ms, String title) { at(ms); music.onTrackInfo(new TrackInfo(title, "", ""), ns); }
        void hear(long sample) { output = new AudioPosition.Snapshot(sample, RATE, ns, generation); }
        void report(long ms, long start, long current, long end) throws Exception {
            at(ms); hear(current + 8_820);
            music.onProgress(parse(start, current, end, ns), ns);
        }
        void simple(long ms, long start, long position, long length) throws Exception {
            report(ms, start, start + position * RATE / 1000, start + length * RATE / 1000);
        }
        void tick(long ms) { at(ms); music.tick(ns, true); }
        void state(TrackPlaybackState state) { music.onPlaybackState(state, ns); }
        void first() throws Exception { sheet(-4_000, "A"); simple(-3_900, 1_000_000, 20_000, 307_000); }
        void shown(long duration) { assertTrue(music.timesShown()); assertEquals(duration, music.durationMs()); }
        @Override public AudioPosition.Snapshot audioPosition() { return output; }
        @Override public void openMusicScreen() {}
        @Override public void later(Runnable task, long delayMs) {}
        @Override public void onViewerSilenced(boolean silenced) {}
    }

    static TrackProgress parse(long start, long current, long end, long now) throws Exception {
        Method parser = TrackProgress.class.getDeclaredMethod("fromStreamPositions", long.class,
                long.class, long.class, int.class, long.class, long.class);
        parser.setAccessible(true);
        return (TrackProgress) parser.invoke(null, start, current, end, RATE, now, current);
    }

    @Test public void naturalChangeWaitsForItsOwnSpan() throws Exception {
        Rig r = new Rig();
        r.sheet(-3_000, "A");
        r.report(-2_900, 2620976661L, 2620977673L, 2631391361L);
        r.sheet(0, "B");
        r.report(11, 2631467755L, 2631468329L, 2641882455L);
        assertFalse(r.music.timesShown());
        r.sheet(504, "B");
        assertFalse(r.music.timesShown());
        r.report(513, 2631470193L, 2631490857L, 2645750699L);
        r.shown((2645750699L - 2631470193L) * 1000 / RATE);
    }

    @Test public void slowSkipNeverBorrowsThePreviousLengthOrPosition() throws Exception {
        Rig r = new Rig();
        r.report(-7, 733164522L, 743928567L, 746704148L);
        r.sheet(-1, "A");
        r.sheet(0, "B");
        r.report(4, 734520365L, 745232023L, 748059991L);
        for (long ms : new long[] {12, 525, 1505, 2619}) {
            r.sheet(ms, "B"); r.tick(ms);
            assertFalse("the stale report survives no same-sheet refresh", r.music.timesShown());
        }
        r.report(2622, 745347222L, 745347831L, 756342807L);
        r.shown((756342807L - 745347222L) * 1000 / RATE);
        assertTrue(r.music.positionMs() < 1_000);
    }

    @Test public void reportBeforeSheetSurvivesCapsAndTicksInEitherOrder() throws Exception {
        for (boolean caps : new boolean[] {false, true}) {
            for (long window : new long[] {10, 57, 110, 831}) {
                Rig r = new Rig(); r.first();
                r.simple(0, 30_000_000, 5_000, 226_000);
                r.tick(window / 2);
                if (caps) r.state(TrackPlaybackState.PLAYING);
                r.shown(307_000);
                r.sheet(window, "B");
                r.shown(226_000);
                r.tick(60_000);
                r.shown(226_000);
            }
        }
    }

    @Test public void sameTitleAfterQuestionRetainsItsOwnReport() throws Exception {
        Rig r = new Rig(); r.first();
        r.sheet(0, ""); assertFalse(r.music.timesShown());
        r.sheet(3_000, "A"); r.shown(307_000);
        r.sheet(4_000, "");
        r.simple(4_100, 30_000_000, 0, 70_400);
        r.sheet(4_600, "A"); r.shown(307_000);
        r.tick(7_000); r.shown(307_000);
    }

    @Test public void beforeStartUnknownReportStillOwnsItsLength() throws Exception {
        Rig r = new Rig(); r.first(); r.sheet(0, "B");
        r.report(10, 30_000_000, 29_999_559, 30_000_000 + 249L * RATE);
        assertEquals(TrackProgress.Range.UNKNOWN, r.music.progressReport().range);
        r.shown(249_000);
    }

    @Test public void inheritedReportAfterTheTrueOneCanNeverReplaceItAtTheTimeout() throws Exception {
        Rig r = new Rig(); r.first(); r.sheet(0, "B");
        r.simple(20, 30_000_000, 0, 249_000); r.shown(249_000);
        r.simple(80, 31_000_000, 0, 307_000);
        r.tick(1_600); r.shown(249_000);
        r.sheet(1_700, "B"); r.tick(60_000); r.shown(249_000);
    }

    @Test public void equalLengthWithANewBeginningIsHeldThenAcceptedIfNeverCorrected()
            throws Exception {
        Rig r = new Rig(); r.first(); r.sheet(0, "B");
        r.simple(1, 30_000_000, 0, 307_000);
        r.tick(2_999); assertFalse(r.music.timesShown());
        r.tick(3_001); r.shown(307_000);
        assertTrue(r.music.positionMs() < 1_000);
    }

    @Test public void fullyOldPositionIsNotAnEqualLengthSuccessor() throws Exception {
        Rig r = new Rig(); r.first(); r.sheet(0, "B");
        r.simple(1, 30_000_000, 97_000, 307_000);
        r.tick(60_000); assertFalse(r.music.timesShown());
        r.simple(60_001, 40_000_000, 0, 307_000); r.shown(307_000);
    }

    @Test public void equalLengthCorrectionCancelsTheDelayedCandidate() throws Exception {
        Rig r = new Rig(); r.first(); r.sheet(0, "B");
        r.simple(1, 30_000_000, 0, 307_000);
        r.simple(2_622, 30_010_000, 0, 249_000);
        r.tick(5_000); r.shown(249_000);
    }

    @Test public void shortRetouchIsAcceptedWithoutWaitingForAnotherSheet() throws Exception {
        Rig r = new Rig(); r.sheet(-2_000, "A");
        r.simple(-1_900, 1_000_000, 1_000, 15_141);
        r.sheet(0, "B"); r.simple(2, 30_000_000, 0, 15_141);
        assertFalse(r.music.timesShown());
        r.report(15, 832536211, 832536427, 833859211); r.shown(30_000);
        r.report(95, 832539750, 832539947, 833863676); r.shown((833863676L - 832539750L) * 1000 / RATE);
    }

    @Test public void questionDoesNotGiveTheUntitledItemsReportToTheOldTitle() throws Exception {
        Rig r = new Rig(); r.sheet(-20_000, "A");
        r.simple(-19_000, 1_000_000, 0, 170_000);
        r.report(-16_160, 2150737810L, 2150813081L, 2153842450L);
        r.sheet(-16_149, "");
        r.report(-13, 2151501929L, 2151524473L, 2154606569L);
        r.sheet(0, "B");
        assertFalse(r.music.timesShown());
        r.tick(2_000); assertFalse(r.music.timesShown());
        r.tick(60_000); assertFalse(r.music.timesShown());
    }

    @Test public void futureAnchorKeepsTheAppliedDurationWithTheAppliedPosition() throws Exception {
        Rig r = new Rig(); r.first(); r.sheet(0, "B");
        r.at(10);
        long heard = r.output.samplePosition;
        r.music.onProgress(new TrackProgress(0, 249_000, r.ns, heard + 78_057, RATE), r.ns);
        assertFalse(r.music.timesShown());
        assertEquals(307_000, r.music.durationMs());
        assertTrue(r.music.positionMs() >= 20_000);
        r.at(1_800); r.hear(heard + 78_057); r.tick(1_800);
        r.shown(249_000); assertEquals(0, r.music.positionMs());
    }

    @Test public void pausedNextTrackWaitsForItsPlayedAnchor() throws Exception {
        Rig r = new Rig(); r.first(); r.at(0); r.state(TrackPlaybackState.PAUSED);
        r.simple(20, 30_000_000, 0, 249_000);
        r.at(30); r.state(TrackPlaybackState.PAUSED); r.sheet(30, "B");
        assertFalse(r.music.timesShown());
        r.tick(5_000); assertFalse(r.music.timesShown());
        r.state(TrackPlaybackState.PLAYING);
        r.simple(5_100, 30_000_000, 1_000, 249_000);
        r.shown(249_000);
    }

    @Test public void firstTitleCannotTakeAnArbitrarilyOldReport() throws Exception {
        Rig r = new Rig(); r.simple(0, 1_000_000, 180_000, 600_000);
        r.sheet(60_000, "B"); assertFalse(r.music.timesShown());
        r.simple(62_600, 30_000_000, 0, 249_000); r.shown(249_000);
    }

    @Test public void videoFollowingWithoutANewSheetDoesNotRenameTheOldTitlesTimes()
            throws Exception {
        Rig r = new Rig(); r.sheet(-1_000, "A");
        r.simple(-900, 1_000_000, 0, 243_440);
        r.music.onVideoStarted(false);
        r.music.onProgress(new TrackProgress(2_000, 243_440, r.ns), r.ns);
        r.shown(243_440);
        r.music.onVideoStarted(true);
        r.music.onProgress(new TrackProgress(50_000, 226_299, r.ns), r.ns);
        assertFalse(r.music.timesShown());
        r.sheet(2_000, "A"); assertFalse(r.music.timesShown());
        r.sheet(3_000, "B");
        r.music.onProgress(new TrackProgress(51_000, 226_299, r.ns), r.ns);
        r.shown(226_299);
    }

    @Test public void resumedStreamRestoresItsOwnTimesAfterAnUnidentifiedSuccessor()
            throws Exception {
        Rig r = new Rig(); r.first();
        r.music.onVideoStarted(false); r.music.onVideoStarted(true);
        r.music.onProgress(new TrackProgress(50_000, 226_299, r.ns), r.ns);
        assertFalse(r.music.timesShown());
        r.sheet(2_000, "A");
        r.simple(2_001, 1_000_000, 25_000, 307_000); r.shown(307_000);
        // A late callback of that unidentified video cannot displace the resumed stream.
        r.music.onProgress(new TrackProgress(51_000, 226_299, r.ns), r.ns);
        r.shown(307_000);
    }

    @Test public void aDifferentSpanRecoversAfterItsBoundedWaitWithoutPoisoningTheNextTitle()
            throws Exception {
        Rig r = new Rig(); r.first();
        r.simple(0, 30_000_000, 0, 249_000);
        r.tick(1_499); r.shown(307_000);
        r.tick(1_500); r.shown(249_000);
        r.sheet(2_000, "A"); r.shown(249_000);
        r.sheet(2_400, "B"); r.shown(249_000);
    }

    @Test public void anUnstartedOutputRetainsTheOldPairUntilTheNewTrackPlays()
            throws Exception {
        Rig r = new Rig(); r.sheet(-2_000, "A");
        r.simple(-1_900, 1_000_000, 27_000, 280_279);
        r.music.onSoundClosed(); r.music.onSoundOpened(); r.output = null;
        r.at(-13);
        r.music.onProgress(parse(2806135464L, 2818649514L, 2965955672L, r.ns), r.ns);
        r.sheet(0, "B");
        assertFalse(r.music.timesShown()); assertEquals(280_278, r.music.durationMs());
        r.at(784); r.hear(2818649514L); r.tick(784);
        r.shown((2965955672L - 2806135464L) * 1000 / RATE);
    }

    @Test public void aReturningTrackCanTakeItsReportFromBeforeTheReturningSheet()
            throws Exception {
        Rig r = new Rig();
        r.sheet(-10_000, "A"); r.simple(-9_900, 1_000_000, 240_000, 3_624_040);
        r.sheet(-5_000, "B"); r.simple(-4_900, 30_000_000, 27_000, 280_279);
        r.music.onSoundClosed(); r.music.onSoundOpened(); r.output = null;
        r.at(-13);
        r.music.onProgress(parse(2806135464L, 2818649514L, 2965955672L, r.ns), r.ns);
        r.sheet(0, "A");
        assertFalse(r.music.timesShown());
        r.at(784); r.hear(2818649514L); r.tick(784);
        r.shown((2965955672L - 2806135464L) * 1000 / RATE);
    }

    @Test public void aPreviousSpanCannotBelongToAnUnrelatedOrLateReturningSheet()
            throws Exception {
        for (boolean late : new boolean[] {false, true}) {
            Rig r = new Rig(); r.first(); r.sheet(0, "B");
            r.simple(20, 30_000_000, 0, 249_000);
            r.simple(80, 31_000_000, 0, 307_000);
            r.tick(late ? 1_600 : 99); r.shown(249_000);
            r.sheet(late ? 1_700 : 100, late ? "A" : "C");
            r.tick(60_000); assertFalse(r.music.timesShown());
        }
    }

    @Test public void theReturningStreamKeepsItsOwnLengthDespiteThePlayersRoundedLength()
            throws Exception {
        Rig r = new Rig(); r.sheet(-10_000, "A");
        r.simple(-9_900, 1_000_000, 0, 347_320);
        r.music.onVideoStarted(false);
        r.music.onProgress(new TrackProgress(20_000, 347_240, r.ns), r.ns);
        r.sheet(-5_000, "B"); r.simple(-4_900, 30_000_000, 0, 226_000);
        r.simple(-13, 40_000_000, 25_000, 347_320);
        r.sheet(0, "A"); r.shown(347_320);
    }

    @Test public void anUntitledSpanCannotPretendToBeTheReturningIdentifiedTrack()
            throws Exception {
        Rig r = new Rig(); r.sheet(-20_000, "A");
        r.simple(-19_900, 1_000_000, 0, 170_000);
        r.simple(-16_160, 30_000_000, 1_000, 70_400);
        r.sheet(-16_149, "");
        r.simple(-13, 31_000_000, 0, 70_400);
        r.sheet(0, "B");
        r.simple(20, 40_000_000, 0, 55_000); r.shown(55_000);
        r.simple(80, 31_000_000, 0, 70_400);
        r.sheet(100, "A"); r.tick(10_000);
        assertFalse(r.music.timesShown());
        r.simple(10_001, 50_000_000, 25_000, 170_000); r.shown(170_000);
    }

    @Test public void theCurrentTracksRefreshDoesNotDiscardTheNextTracksWaitingReport()
            throws Exception {
        Rig r = new Rig(); r.first();
        r.simple(100, 30_000_000, 0, 249_000);
        r.simple(150, 1_000_000, 22_000, 307_000); r.shown(307_000);
        r.at(300); r.hear(30_008_820);
        r.sheet(300, "B"); r.shown(249_000);
    }

    @Test public void aPreviousSpanDoesNotReplaceTheNextTracksHeldReport() throws Exception {
        Rig r = new Rig(); r.first(); r.sheet(0, "B");
        r.simple(20, 30_000_000, 0, 249_000);
        r.simple(50, 40_000_000, 0, 226_000);
        r.simple(80, 31_000_000, 0, 307_000);
        r.at(100); r.hear(40_008_820);
        r.sheet(100, "C"); r.shown(226_000);
    }

    @Test public void progressEightHundredMillisecondsBeforeTheSheetWaitsForThatSheet()
            throws Exception {
        Rig r = new Rig(); r.sheet(-2_000, "A");
        r.report(-1_900, 1188950668L, 1217571435L, 1348770876L);
        long before = r.music.durationMs();
        r.report(-831, 1217593293L, 1217593963L, 1232910149L);
        r.tick(-400); r.shown(before);
        r.sheet(0, "B"); r.shown((1232910149L - 1217593293L) * 1000 / RATE);
        r.sheet(1016, "C");
        r.report(1025, 1217674709L, 1217675627L, 1232991565L);
        assertFalse(r.music.timesShown());
        r.tick(4025); r.shown((1232991565L - 1217674709L) * 1000 / RATE);
    }

    @Test public void repeatedFutureAnchorsRetainTheFirstApplicableBoundReport() throws Exception {
        Rig r = new Rig(); r.first(); r.sheet(0, "B"); r.at(10);
        long anchor = r.output.samplePosition + 78_057;
        r.music.onProgress(new TrackProgress(0, 249_000, r.ns, anchor, RATE), r.ns);
        for (int i = 1; i < 5; i++) {
            r.music.onProgress(new TrackProgress(i * 100, 249_000, r.ns,
                    anchor + i * 4_410, RATE), r.ns);
        }
        r.at(2_000); r.hear(anchor); r.tick(2_000);
        r.shown(249_000); assertEquals(0, r.music.positionMs());
    }

    @Test public void aFutureDurationCorrectionKeepsTheFirstAnchorAndTheLatestLength()
            throws Exception {
        Rig r = new Rig(); r.first(); r.sheet(0, "B"); r.at(10);
        long anchor = r.output.samplePosition + 78_057;
        r.music.onProgress(new TrackProgress(0, 249_000, r.ns, anchor, RATE), r.ns);
        r.music.onProgress(new TrackProgress(100, 249_021, r.ns,
                anchor + 4_410, RATE), r.ns);
        assertFalse(r.music.timesShown());
        r.at(2_000); r.hear(anchor); r.tick(2_000);
        r.shown(249_021);
        assertEquals("duration correction must not postpone the first anchor", 0,
                r.music.positionMs());
        r.tick(60_000); r.shown(249_021);
    }

    @Test public void sessionEndForgetsEveryPendingAssociation() throws Exception {
        Rig r = new Rig(); r.first(); r.simple(0, 30_000_000, 0, 249_000);
        r.music.onSessionClosed(); r.music.onSessionOpened("Sender");
        r.sheet(100, "B"); r.tick(60_000); assertFalse(r.music.timesShown());
    }
}
