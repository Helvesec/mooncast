package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.StoppedDacpService;

public final class ViewerMusicRemoteConnectionTest {
    @Test public void aDisappearedServiceLetsTwoPressesMuteThenRestoreTheTelevision()
            throws Exception {
        for (int key : new int[] {KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE}) {
            try (StoppedDacpService service = new StoppedDacpService()) {
                Host host = new Host(service);
                ViewerSilence silence = new ViewerSilence(host, () -> { });
                ViewerMusicRemote remote = new ViewerMusicRemote(host, () -> true,
                        silence::silenced, silence::apply, command -> { });
                remote.key(key, MusicCommand.PAUSE);
                assertTrue("failure before connection permits local mute", silence.silenced());
                remote.key(key, MusicCommand.PAUSE);
                assertFalse("the second press restores the local sound", silence.silenced());
                assertEquals(List.of(true, false), host.silences);
                assertEquals(List.of(MusicCommand.PAUSE), host.commands);
                assertEquals(List.of(MusicCommand.Result.UNAVAILABLE), host.results);
            }
        }
    }

    private static final class Host implements MusicHost {
        final StoppedDacpService service;
        final List<Boolean> silences = new ArrayList<>();
        final List<MusicCommand> commands = new ArrayList<>();
        final List<MusicCommand.Result> results = new ArrayList<>();

        Host(StoppedDacpService service) { this.service = service; }
        @Override public void musicCommand(MusicCommand command,
                Consumer<MusicCommand.Result> completion) {
            commands.add(command);
            MusicCommand.Result result = service.command(command);
            results.add(result);
            completion.accept(result);
        }
        @Override public void openMusicScreen() { }
        @Override public void later(Runnable task, long delayMs) { }
        @Override public boolean musicDeviceAwake() { return true; }
        @Override public void onViewerSilenced(boolean silenced) { silences.add(silenced); }
    }
}
