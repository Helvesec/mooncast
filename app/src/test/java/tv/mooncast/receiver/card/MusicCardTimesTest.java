package tv.mooncast.receiver.card;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.view.View;
import java.lang.reflect.Method;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.music.MusicHost;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.playback.AudioPosition;

/** The overlay reads the shared association through its real refresh entry point. */
public class MusicCardTimesTest {
    static final class Host implements MusicHost {
        AudioPosition.Snapshot output;
        Long fixedTimeNs;
        @Override public long nanoTime() {
            return fixedTimeNs == null ? System.nanoTime() : fixedTimeNs;
        }
        public AudioPosition.Snapshot audioPosition() { return output; }
        public void musicCommand(MusicCommand command, Consumer<MusicCommand.Result> completed) {
            completed.accept(MusicCommand.Result.ACKNOWLEDGED);
        }
        public void openMusicScreen() {}
        public void later(Runnable task, long delayMs) {}
        public void onViewerSilenced(boolean silenced) {}
    }
    static final class Rig {
        final Host host = new Host();
        final NowPlaying<Bitmap> music = new NowPlaying<>(host, () -> false);
        final MusicCardRefreshTest.Rig card = new MusicCardRefreshTest.Rig(music);
        final Object generation = new Object();
        long ns;
        Rig() throws Exception { music.onSessionOpened("Sender"); music.onSoundOpened(); }
        void sheet(long ms, String title) {
            ns = (40_000 + ms) * 1_000_000;
            music.onTrackInfo(new TrackInfo(title, "Artist", ""), ns);
        }
        void report(long ms, long start, long current, long end) throws Exception {
            ns = (40_000 + ms) * 1_000_000;
            host.output = new AudioPosition.Snapshot(current + 8_820, 44_100, ns, generation);
            Method parse = TrackProgress.class.getDeclaredMethod("fromStreamPositions",
                    long.class, long.class, long.class, int.class, long.class, long.class);
            parse.setAccessible(true);
            music.onProgress((TrackProgress) parse.invoke(null, start, current, end,
                    44_100, ns, current), ns);
        }
        String text(Object view) throws Exception {
            return (String) card.runtime.loadClass("android.widget.TextView").getField("text").get(view);
        }
        void waiting() throws Exception {
            card.refresh(); assertFalse(music.timesShown());
            assertEquals("the reserved block cannot resize the card", View.INVISIBLE,
                    card.progressBlock.visibility);
        }
        void shown(String duration) throws Exception {
            card.refresh(); assertTrue(music.timesShown());
            assertEquals(View.VISIBLE, card.progressBlock.visibility);
            assertEquals(duration, text(card.duration));
        }
    }

    @Test public void aStepRedrawsTheCardAtItsAimBeforeTheNextTickOrReport() throws Exception {
        Rig r = new Rig();
        r.host.fixedTimeNs = 40_000_000_000L;
        r.sheet(0, "A");
        r.report(0, 1_000_000, 2_323_000, 8_938_000);
        r.card.follow();
        r.music.onViewerWentElsewhere(false);
        r.music.onAppOpened();
        assertTrue(r.music.attach(new NowPlaying.Screen() {
            public void onMusicEnded() {}
            public void onTrackChanged() {
                try { r.card.refresh(); }
                catch (Exception failure) { throw new AssertionError(failure); }
            }
        }));
        long sender = r.music.positionMs();

        r.music.barAim().side(true, 0, 1_000);

        assertEquals("the sender's clock stays separate", sender, r.music.positionMs());
        assertEquals(tv.mooncast.receiver.music.TrackTime.format(sender + 10_000),
                r.text(r.card.position));
        assertEquals((sender + 10_000) / (float) r.music.durationMs(),
                r.card.runtime.loadClass("tv.mooncast.receiver.card.CardProgress")
                        .getField("share").getFloat(r.card.progress), .001f);
    }

    @Test public void naturalChangeReservesItsTimesUntilTheCorrectReport() throws Exception {
        Rig r = new Rig(); r.sheet(-3_000, "A");
        r.report(-2_900, 2620976661L, 2620977673L, 2631391361L);
        r.card.follow(); r.shown("3:56");
        r.sheet(0, "B"); r.waiting();
        r.report(11, 2631467755L, 2631468329L, 2641882455L); r.waiting();
        r.sheet(504, "B"); r.waiting();
        r.report(513, 2631470193L, 2631490857L, 2645750699L); r.shown("5:23");
    }

    @Test public void slowSkipDoesNotBorrowOldTimesForItsWaitingBlock() throws Exception {
        Rig r = new Rig();
        r.report(-7, 733164522L, 743928567L, 746704148L); r.sheet(-1, "A");
        r.card.follow(); r.shown("5:07");
        r.sheet(0, "B"); r.waiting();
        r.report(4, 734520365L, 745232023L, 748059991L); r.waiting();
        r.sheet(2619, "B"); r.waiting();
        r.report(2622, 745347222L, 745347831L, 756342807L); r.shown("4:09");
        assertEquals("0:00", r.text(r.card.position));
    }

    @Test public void aWaitingAnchorCannotMixTheNextDurationWithTheOldPosition() throws Exception {
        Rig r = new Rig(); r.sheet(-1_000, "A");
        r.report(-900, 1_000_000, 1_882_000, 14_538_700);
        r.card.follow(); r.sheet(0, "B");
        long heard = r.host.output.samplePosition;
        r.music.onProgress(new TrackProgress(0, 249_000, r.ns, heard + 78_057, 44_100), r.ns);
        r.waiting();
        assertEquals(307_000, r.music.durationMs());
        r.host.output = new AudioPosition.Snapshot(heard + 78_057, 44_100,
                r.ns + 1_770_000_000L, r.generation);
        r.music.tick(r.ns + 1_770_000_000L, true);
        r.shown("4:09"); assertEquals("0:00", r.text(r.card.position));
    }

    @Test public void keptVideoWithoutNewMetadataLeavesTheOldTitlesTimesReserved() throws Exception {
        Rig r = new Rig(); r.sheet(0, "A"); r.music.onVideoStarted(false);
        r.music.onProgress(new TrackProgress(2_000, 243_440, r.ns), r.ns);
        r.card.follow(); r.shown("4:03");
        r.music.onVideoStarted(true);
        r.music.onProgress(new TrackProgress(50_000, 226_299, r.ns), r.ns);
        r.waiting();
        r.sheet(2_000, "B");
        r.music.onProgress(new TrackProgress(51_000, 226_299, r.ns), r.ns);
        r.shown("3:46");
    }

    @Test public void theFirstTrackReservesItsTimesUntilTheSenderSaysItHasNoLength()
            throws Exception {
        Rig r = new Rig(); r.sheet(0, "A"); r.card.follow(); r.waiting();
        r.music.onProgress(new TrackProgress(0, 0, r.ns), r.ns); r.card.refresh();
        assertEquals(View.GONE, r.card.progressBlock.visibility);
        r.music.onProgress(new TrackProgress(0, 60_000, r.ns, 20_000, 44_100), r.ns);
        r.waiting();
    }

    @Test public void aLengthlessReportBeforeTheFirstSheetDoesNotReserveAnEmptyBand()
            throws Exception {
        Rig r = new Rig();
        r.music.onProgress(new TrackProgress(0, 0, 40_000_000_000L), 40_000_000_000L);
        r.sheet(110, "A"); r.card.follow(); r.card.refresh();
        assertFalse(r.music.timesExpected());
        assertEquals(View.GONE, r.card.progressBlock.visibility);
    }

    @Test public void aReportedUnknownLengthReleasesOnlyTheUnusedTimesSpace() throws Exception {
        Rig r = new Rig(); r.sheet(0, "A");
        r.music.onProgress(new TrackProgress(2_000, 60_000, r.ns), r.ns);
        r.card.follow(); r.shown("1:00");
        r.music.onProgress(new TrackProgress(0, 0, r.ns), r.ns); r.card.refresh();
        assertEquals(View.GONE, r.card.progressBlock.visibility);
        r.music.onProgress(new TrackProgress(3_000, 60_000, r.ns), r.ns);
        r.shown("1:00");
    }

    @Test public void aLengthReturningAfterZeroKeepsSpaceWhileItsAssociationWaits()
            throws Exception {
        Rig r = new Rig(); r.sheet(0, "A");
        r.report(10, 1_000_000, 1_441_000, 3_646_000);
        r.card.follow(); r.shown("1:00");
        r.music.onProgress(new TrackProgress(0, 0, r.ns), r.ns); r.card.refresh();
        assertEquals(View.GONE, r.card.progressBlock.visibility);
        r.report(100, 30_000_000, 30_044_100, 35_292_000);
        r.waiting();
    }

}
