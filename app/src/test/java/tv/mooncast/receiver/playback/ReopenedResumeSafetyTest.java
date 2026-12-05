package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

/** An accepted order needs new sound; contrary new facts withdraw retained sound. */
public class ReopenedResumeSafetyTest {
    private static final long MS = PausedMusicRig.MS;
    private static final int RATE = PausedMusicRig.RATE;

    private static PausedMusicRig paused() throws Exception {
        PausedMusicRig rig = new PausedMusicRig();
        rig.playFor(4000, true);
        rig.ordered(MusicCommand.PAUSE);
        rig.appPauses();
        rig.in(335, () -> rig.caps(false));
        rig.in(359, () -> rig.caps(true));
        rig.in(2385, rig::closeStream);
        rig.run(5000);
        return rig;
    }

    @Test public void anOrderAloneCreatesNoPlayerAndSetupAlonePlaysNoHeldMusic()
            throws Exception {
        PausedMusicRig rig = paused();
        int outputs = rig.outputs.size();
        long play = rig.time.now;
        rig.ordered(MusicCommand.PLAY);
        rig.run(500);
        assertEquals(outputs, rig.outputs.size());
        assertNull(rig.player());
        assertTrue(rig.heard(play, Long.MAX_VALUE).isEmpty());
        rig.openStream(3_000_000_000L, false);
        rig.run(500);
        assertTrue("SETUP and silent packets are not new music",
                rig.heard(play, Long.MAX_VALUE).isEmpty());
        rig.appPlays();
        rig.run(3000);
        assertFalse(rig.heard(play, Long.MAX_VALUE).isEmpty());
    }

    @Test public void aPauseDuringSetupWaitCancelsTheEarlierPlay() throws Exception {
        PausedMusicRig rig = paused();
        long play = rig.time.now;
        rig.ordered(MusicCommand.PLAY);
        rig.in(100, () -> rig.ordered(MusicCommand.PAUSE));
        rig.firstPacketDelayMs = 56;
        rig.in(1500, () -> rig.openStream(3_000_000_000L, true));
        rig.run(2200);
        assertTrue("a newer pause cancels the held resume: " + rig.log,
                rig.heard(play, Long.MAX_VALUE).isEmpty());
    }

    @Test public void closingTheSessionDuringAnAcceptedResumeStartsNothing() throws Exception {
        PausedMusicRig rig = paused();
        int outputs = rig.outputs.size();
        rig.ordered(MusicCommand.PLAY);
        rig.sink.onSessionClosed(rig.session);
        rig.run(2000);
        assertEquals(outputs, rig.outputs.size());
    }

    @Test public void pausingTheHeldMusicUsesOnlyTheNewStreamsPositions() throws Exception {
        checkSecondPause(false);
        checkSecondPause(true);
    }

    private static void checkSecondPause(boolean stateFirst) throws Exception {
        PausedMusicRig rig = paused();
        long play = rig.time.now;
        rig.ordered(MusicCommand.PLAY);
        rig.firstPacketDelayMs = 56;
        rig.in(38, () -> {
            rig.openStream(3_000_000_000L, true);
            // The place precedes its title; also exercise the state arriving before the place.
            rig.in(stateFirst ? 1070 : 1146, () -> rig.caps(true));
            long newContent = rig.place;
            long firstNew = 3_000_000_000L + (PausedMusicRig.LEAD
                    + 56L * RATE / 1000) / PausedMusicRig.FRAME * PausedMusicRig.FRAME;
            rig.in(1120, () -> {
                // The app has paused again; describe this stream's still-due music.
                long at = rig.due() - RATE / 5;
                rig.tell((newContent + at - firstNew) * 1000 / RATE, at);
            });
            rig.in(1142, () -> rig.title("A"));
        });
        rig.in(800, () -> {
            rig.ordered(MusicCommand.PAUSE);
            rig.appPauses();
        });
        rig.in(1135, () -> rig.caps(false));
        rig.run(2000);
        rig.ordered(MusicCommand.PLAY);
        rig.appPlays();
        rig.in(15, () -> rig.caps(true));
        rig.in(25, rig::tellPlace);
        rig.run(4000);
        assertFalse("new RTP positions must not look like a move: " + rig.log,
                rig.log.stream().anyMatch(line -> line.contains("during the pause")));
        assertTrue("both held resumes play: " + rig.log,
                rig.log.stream().filter(line -> line.contains("Music resumed:")).count() >= 2);
        assertFalse(rig.heard(play + 2000 * MS, Long.MAX_VALUE).isEmpty());
    }

    @Test public void aContraryPlaceBeforeAcceptedPlayLetsOnlyTheNewMusicOut() throws Exception {
        PausedMusicRig rig = paused();
        long newStart = rig.place + 120L * RATE;
        rig.place = newStart;
        long setup = rig.time.now;
        rig.firstPacketDelayMs = 56;
        rig.openStream(3_000_000_000L, true);
        rig.in(1040, rig::tellPlace);
        rig.in(1048, () -> rig.title("A"));
        rig.in(1100, () -> rig.ordered(MusicCommand.PLAY));
        rig.in(2100, () -> rig.caps(true));
        rig.run(5000);
        List<SimulatedOutput.Heard> heard = rig.heard(setup, Long.MAX_VALUE);
        int bend = JoinRamp.framesAt(RATE) + 10;
        assertTrue("new music plays", heard.size() > RATE);
        assertTrue("no old music before the new deadline",
                heard.get(0).atNs >= setup + 1750 * MS);
        assertEquals("the new stream is complete", newStart + bend, heard.get(bend).place());
        for (int i = bend + 1; i < heard.size(); i++) {
            assertEquals(heard.get(i - 1).place() + 1, heard.get(i).place());
        }
        assertFalse("old music must be refused before release: " + rig.log,
                rig.log.stream().anyMatch(line -> line.contains("Music resumed:")));
    }

    @Test public void aSilentPhoneMoveOrTitleChangeWithdrawsTheOldMusicWithoutLosingNewSound()
            throws Exception {
        for (int setup : new int[] {38, 500, 1500}) {
            for (boolean title : new boolean[] {false, true}) checkContrary(setup, title);
        }
    }

    private static void checkContrary(int setup, boolean title) throws Exception {
        PausedMusicRig rig = paused();
        long last = rig.heard().get(rig.heard().size() - 1).place();
        long newStart = rig.place + 120L * RATE;
        rig.place = newStart;
        long play = rig.time.now;
        rig.ordered(MusicCommand.PLAY);
        rig.firstPacketDelayMs = 56;
        rig.in(setup, () -> {
            rig.openStream(3_000_000_000L, true);
            rig.in(1120, () -> {
                // A title change alone is tested with a compatible place under the old title.
                if (title) rig.placeOffMs = -120_000;
                rig.tellPlace();
            });
            rig.in(1142, () -> rig.title(title ? "B" : "A"));
            rig.in(2100, () -> rig.caps(true));
        });
        rig.run(6500);
        List<SimulatedOutput.Heard> heard = rig.heard(play, Long.MAX_VALUE);
        assertTrue(rig.log.toString(), rig.log.stream().anyMatch(s -> s.contains("taken back")));
        int bend = JoinRamp.framesAt(RATE) + 10;
        long firstOld = -1, lastOld = -1;
        int firstNew = -1;
        for (int i = bend; i < heard.size(); i++) {
            if (heard.get(i).place() >= newStart) { firstNew = i; break; }
        }
        assertTrue("new stream still plays", firstNew >= 0 && firstNew + bend < heard.size());
        // Values in the new output's ramp cannot identify a source sample.
        for (int i = bend; i < firstNew - bend; i++) {
            SimulatedOutput.Heard sample = heard.get(i);
            if (sample.place() > last && sample.place() < newStart - RATE) {
                if (firstOld < 0) firstOld = sample.atNs;
                lastOld = sample.atNs;
            }
        }
        // Ignore only the five-ms output ramp, whose values do not encode source positions.
        long skipped = heard.get(firstNew + bend).place() - bend - newStart;
        long exposed = (lastOld - firstOld) / MS;
        System.out.println("setup=" + setup + ", title=" + title + ": old exposure="
                + exposed + " ms, new skipped=" + skipped + " samples");
        assertTrue("bounded old exposure: " + exposed, firstOld >= 0 && exposed < 800);
        assertTrue("new content is not thrown away: " + skipped,
                Math.abs(skipped) <= bend);
        for (int i = firstNew + bend + 1; i < heard.size(); i++) {
            assertEquals("new stream continuous", heard.get(i - 1).place() + 1,
                    heard.get(i).place());
        }
    }
}
