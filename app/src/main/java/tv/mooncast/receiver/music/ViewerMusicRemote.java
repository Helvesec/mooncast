package tv.mooncast.receiver.music;

import android.view.KeyEvent;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import tv.mooncast.receiver.airplay.MusicCommand;

/**
 * Main-thread routing of real viewer orders; sender facts alone move the clock and pause state.
 * An order the sender accepted is told, so that its answer is known among those facts.
 *
 * <p>Playback orders share one DACP exchange. Position requests go straight to the session's
 * transport independently of that exchange. BarAim retains and retries a position that
 * returns BUSY or SUPERSEDED; those results do not mean an order was sent.
 */
final class ViewerMusicRemote {
    private final MusicHost host;
    private final BooleanSupplier presented;
    private final Predicate<MusicCommand> fallback;
    private final BooleanSupplier locallySilenced;
    private final Consumer<MusicCommand> accepted;
    private final Runnable abandonAim;
    private boolean pending;
    private int generation;
    private int playbackRequest;

    ViewerMusicRemote(MusicHost host, BooleanSupplier presented,
            BooleanSupplier locallySilenced, Predicate<MusicCommand> fallback,
            Consumer<MusicCommand> accepted) {
        this(host, presented, locallySilenced, fallback, accepted, () -> { });
    }

    ViewerMusicRemote(MusicHost host, BooleanSupplier presented,
            BooleanSupplier locallySilenced, Predicate<MusicCommand> fallback,
            Consumer<MusicCommand> accepted, Runnable abandonAim) {
        this.abandonAim = abandonAim;
        this.host = host;
        this.accepted = accepted;
        this.presented = presented;
        this.fallback = fallback;
        this.locallySilenced = locallySilenced;
    }

    /** Routes a key; {@code toggle} is the order play/pause sends now. */
    void key(int code, MusicCommand toggle) {
        switch (code) {
            case KeyEvent.KEYCODE_MEDIA_PLAY -> send(toggle, true);
            case KeyEvent.KEYCODE_MEDIA_PAUSE -> send(MusicCommand.PAUSE, false);
            case KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD ->
                    send(MusicCommand.NEXT, false);
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND ->
                    send(MusicCommand.PREVIOUS, false);
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER -> send(toggle, true);
            default -> { }
        }
    }

    void command(MusicCommand command) { send(command, false); }

    private void send(MusicCommand command, boolean toggle) {
        if (!presented.getAsBoolean() || !SilenceKeys.fromViewer(host.musicDeviceAwake())) return;
        if (command == MusicCommand.NEXT || command == MusicCommand.PREVIOUS) abandonAim.run();
        if (command.movesPosition()) {
            int session = generation;
            host.musicCommand(command, result -> {
                if (session == generation) answered(command, false, result);
            });
            return;
        }
        if (pending) {
            host.onMusicCommandUnavailable(MusicCommand.Result.BUSY, false);
            return;
        }
        // The next press first clears the local mute still shown after an earlier fallback.
        if (toggle && locallySilenced.getAsBoolean()) {
            fallback.test(null);
            return;
        }
        pending = true;
        int session = generation;
        int request = ++playbackRequest;
        host.musicCommand(command, result -> {
            if (session != generation || request != playbackRequest || !pending) return;
            pending = false;
            answered(command, toggle, result);
        });
    }

    /** The sender answered {@code command}: told when accepted, its fallback when refused. */
    private void answered(MusicCommand command, boolean toggle, MusicCommand.Result result) {
        if (result == MusicCommand.Result.CLOSED) return;
        if (result == MusicCommand.Result.ACCEPTED) accepted.accept(command);
        // A transport acknowledgment cannot confirm a move. Its transport also owns failure
        // diagnostics; it must not be reported as a failed local play/pause action here.
        if (command.movesPosition()) return;
        if (!presented.getAsBoolean() || !SilenceKeys.fromViewer(host.musicDeviceAwake())) return;
        if (result == MusicCommand.Result.ACCEPTED) {
            if (command == MusicCommand.PLAY && locallySilenced.getAsBoolean()) {
                fallback.test(MusicCommand.PLAY);
            }
            return;
        }
        boolean pause = command == MusicCommand.PLAY || command == MusicCommand.PAUSE
                || command == MusicCommand.PLAY_PAUSE;
        boolean refused = result == MusicCommand.Result.UNAVAILABLE
                || result == MusicCommand.Result.REJECTED;
        boolean changed = pause && refused && fallback.test(toggle ? null : command);
        host.onMusicCommandUnavailable(result, changed);
    }

    void forget() {
        generation++;
        pending = false;
    }
}
