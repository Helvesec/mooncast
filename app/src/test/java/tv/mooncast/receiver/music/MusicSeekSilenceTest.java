package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.playback.SeekOutputGain;

public final class MusicSeekSilenceTest {
    @Test public void aNewStreamConfirmationCanArmAChosenPredecessorAfterTheRetryIsDropped()
            throws Exception {
        Host host = new Host();
        SeekOutputGain gain = new SeekOutputGain();
        MusicSeekSilence silence = new MusicSeekSilence(host, () -> gain);
        BarAimOrder start = new BarAimOrder(70_000, 0, 4000, BarAim.Phase.START, null, false, 0);
        BarAimOrder end = new BarAimOrder(80_000, 700, 4000, BarAim.Phase.END, start, false, 0);
        silence.started(); silence.order(start); silence.repeated(true); silence.finished(true);
        silence.order(end); silence.streamOpened();
        start.confirmed = true;
        silence.confirmed(start, new TrackProgress(70_000, 240_000, 0, 1000, 48000));
        silence.restored(start); silence.finished(false);
        assertEquals(1000, requestedAnchor(gain));
    }

    private static long requestedAnchor(SeekOutputGain gain) throws Exception {
        var field = SeekOutputGain.class.getDeclaredField("request"); field.setAccessible(true);
        Object request = ((java.util.concurrent.atomic.AtomicReference<?>) field.get(gain)).get();
        var anchor = request.getClass().getDeclaredMethod("anchor"); anchor.setAccessible(true);
        return (long) anchor.invoke(request);
    }

    @Test public void aSupersededOrdersConfirmationCannotArmTheLatestOrder() throws Exception {
        Host host = new Host();
        SeekOutputGain gain = new SeekOutputGain();
        MusicSeekSilence silence = new MusicSeekSilence(host, () -> gain);
        BarAimOrder previous = new BarAimOrder(70_000, 0, 4000, BarAim.Phase.START, null, false, 0);
        BarAimOrder current = new BarAimOrder(80_000, 700, 4000, BarAim.Phase.END, previous, false, 0);
        silence.started(); silence.order(previous); silence.repeated(true);
        silence.finished(true); silence.order(current);
        silence.confirmed(previous, new TrackProgress(70_000, 240_000, 0, 1000, 48000));
        var field = SeekOutputGain.class.getDeclaredField("request"); field.setAccessible(true);
        Object request = ((java.util.concurrent.atomic.AtomicReference<?>) field.get(gain)).get();
        var anchor = request.getClass().getDeclaredMethod("anchor"); anchor.setAccessible(true);
        assertEquals(-1, (long) anchor.invoke(request));
        silence.confirmed(current, new TrackProgress(80_000, 240_000, 0, 2000, 48000));
        request = ((java.util.concurrent.atomic.AtomicReference<?>) field.get(gain)).get();
        assertEquals(2000, (long) anchor.invoke(request));
    }

    @Test public void aRestoredOrderWaitsUntilItsRetryIsSettled() throws Exception {
        Host host = new Host();
        SeekOutputGain gain = new SeekOutputGain();
        MusicSeekSilence silence = new MusicSeekSilence(host, () -> gain);
        BarAimOrder start = new BarAimOrder(70_000, 0, 4000, BarAim.Phase.START, null, false, 0);
        BarAimOrder end = new BarAimOrder(80_000, 700, 4000, BarAim.Phase.END, start, false, 0);
        silence.started(); silence.order(start); silence.repeated(true); silence.finished(true);
        silence.order(end); silence.restored(start);
        silence.confirmed(start, new TrackProgress(70_000, 240_000, 0, 1000, 48000));
        var field = SeekOutputGain.class.getDeclaredField("request"); field.setAccessible(true);
        Object request = ((java.util.concurrent.atomic.AtomicReference<?>) field.get(gain)).get();
        var anchor = request.getClass().getDeclaredMethod("anchor"); anchor.setAccessible(true);
        assertEquals(-1, (long) anchor.invoke(request));
        silence.finished(false);
        request = ((java.util.concurrent.atomic.AtomicReference<?>) field.get(gain)).get();
        assertEquals(1000, (long) anchor.invoke(request));
    }

    private static final class Host implements BarAim.Host {
        final List<String> log = new ArrayList<>();
        public long nowMs() { return 0; }
        public long positionMs() { return 60_000; }
        public long durationMs() { return 240_000; }
        public boolean timesShown() { return true; }
        public boolean paused() { return false; }
        public void later(Runnable task, long delay) {}
        public void changed() {}
        public void send(MusicCommand command, Consumer<MusicCommand.Result> complete) {}
        public void accepted(MusicCommand command) {}
        public void log(String line) { log.add(line); }
    }
}
