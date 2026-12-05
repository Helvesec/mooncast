package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

/** Position transport replies must not serialize DACP or invent a playback change. */
public final class ViewerPositionRoutingTest {
    @Test public void positionsReachTheTransportWhileDacpWaits() {
        Rig rig = new Rig();
        rig.remote.command(MusicCommand.PAUSE);
        rig.remote.command(MusicCommand.position(10_000));
        rig.remote.command(MusicCommand.position(20_000));
        assertEquals(List.of(MusicCommand.PAUSE, MusicCommand.position(10_000),
                MusicCommand.position(20_000)), rig.commands);

        rig.reply(1, MusicCommand.Result.ACKNOWLEDGED);
        rig.reply(2, MusicCommand.Result.ACKNOWLEDGED);
        rig.remote.command(MusicCommand.NEXT);
        assertEquals("positions cannot release the DACP exchange", 3, rig.commands.size());
        assertEquals(List.of(MusicCommand.Result.BUSY), rig.unavailable);

        rig.reply(0, MusicCommand.Result.ACCEPTED);
        assertEquals("position callbacks cannot invalidate the DACP reply",
                List.of(MusicCommand.PAUSE), rig.accepted);
        rig.remote.command(MusicCommand.NEXT);
        assertEquals(MusicCommand.NEXT, rig.commands.get(3));
    }

    @Test public void aPositionAwaitingItsReplyDoesNotDelayPlayback() {
        Rig rig = new Rig();
        rig.remote.command(MusicCommand.position(10_000));
        rig.remote.command(MusicCommand.PAUSE);
        assertEquals(List.of(MusicCommand.position(10_000), MusicCommand.PAUSE), rig.commands);
        rig.reply(1, MusicCommand.Result.ACCEPTED);
        rig.reply(0, MusicCommand.Result.ACKNOWLEDGED);
        assertEquals(List.of(MusicCommand.PAUSE), rig.accepted);
        assertTrue(rig.unavailable.isEmpty());
        assertTrue(rig.fallback.isEmpty());
    }

    @Test public void acknowledgmentWithoutProgressPreservesThePendingSoundResume() {
        Rig rig = new Rig();
        rig.remote.command(MusicCommand.PLAY);
        rig.reply(0, MusicCommand.Result.ACCEPTED);
        assertTrue(rig.resuming.waiting());
        rig.remote.command(MusicCommand.position(30_000));
        rig.reply(1, MusicCommand.Result.ACKNOWLEDGED);
        assertTrue("an acknowledgment is not evidence that the track moved",
                rig.resuming.waiting());
        assertEquals(List.of(MusicCommand.PLAY), rig.accepted);
        assertTrue(rig.unavailable.isEmpty());
        assertTrue(rig.fallback.isEmpty());
    }

    @Test public void positionOutcomesStayWithTheTransportAndNeverMute() {
        for (MusicCommand.Result result : new MusicCommand.Result[] {
                MusicCommand.Result.ACKNOWLEDGED, MusicCommand.Result.SUPERSEDED,
                MusicCommand.Result.REJECTED, MusicCommand.Result.TIMED_OUT,
                MusicCommand.Result.UNAVAILABLE, MusicCommand.Result.BUSY,
                MusicCommand.Result.CLOSED}) {
            Rig rig = new Rig();
            rig.remote.command(MusicCommand.position(10_000));
            rig.reply(0, result);
            assertTrue(result.name(), rig.accepted.isEmpty());
            assertTrue("no misleading local-action diagnostic: " + result,
                    rig.unavailable.isEmpty());
            assertTrue(result.name(), rig.fallback.isEmpty());
        }
    }

    @Test public void aReplyFromThePreviousSessionCannotChangeTheNewOne() {
        Rig rig = new Rig();
        rig.remote.command(MusicCommand.position(10_000));
        rig.remote.command(MusicCommand.PAUSE);
        rig.remote.forget();
        rig.remote.command(MusicCommand.PLAY);
        rig.reply(0, MusicCommand.Result.ACCEPTED);
        rig.reply(1, MusicCommand.Result.REJECTED);
        assertTrue(rig.accepted.isEmpty());
        assertTrue(rig.fallback.isEmpty());
        assertTrue(rig.unavailable.isEmpty());
        rig.reply(2, MusicCommand.Result.ACCEPTED);
        assertEquals(List.of(MusicCommand.PLAY), rig.accepted);
    }

    @Test public void aDuplicatePlaybackReplyCannotReleaseTheNextExchange() {
        Rig rig = new Rig();
        rig.remote.command(MusicCommand.PLAY);
        rig.reply(0, MusicCommand.Result.ACCEPTED);
        rig.remote.command(MusicCommand.PAUSE);
        rig.reply(0, MusicCommand.Result.REJECTED);
        rig.remote.command(MusicCommand.NEXT);
        assertEquals(List.of(MusicCommand.PLAY, MusicCommand.PAUSE), rig.commands);
        assertTrue(rig.fallback.isEmpty());
        rig.reply(1, MusicCommand.Result.ACCEPTED);
        assertEquals(List.of(MusicCommand.PLAY, MusicCommand.PAUSE), rig.accepted);
    }

    private static final class Rig implements MusicHost {
        final List<MusicCommand> commands = new ArrayList<>();
        final List<Consumer<MusicCommand.Result>> replies = new ArrayList<>();
        final List<MusicCommand> accepted = new ArrayList<>();
        final List<MusicCommand> fallback = new ArrayList<>();
        final List<MusicCommand.Result> unavailable = new ArrayList<>();
        final ResumingSound resuming = new ResumingSound(() -> null);
        final ViewerMusicRemote remote = new ViewerMusicRemote(this, () -> true,
                () -> false, command -> { fallback.add(command); return true; }, command -> {
                    accepted.add(command);
                    resuming.accepted(command, 0, true, false);
                });

        void reply(int index, MusicCommand.Result result) { replies.get(index).accept(result); }
        @Override public void musicCommand(MusicCommand command,
                Consumer<MusicCommand.Result> completion) {
            commands.add(command);
            replies.add(completion);
        }
        @Override public void onMusicCommandUnavailable(MusicCommand.Result reason,
                boolean muteFallback) { unavailable.add(reason); }
        @Override public void openMusicScreen() { }
        @Override public void later(Runnable task, long delayMs) { }
        @Override public void onViewerSilenced(boolean silenced) { fail("unexpected local mute"); }
    }
}
