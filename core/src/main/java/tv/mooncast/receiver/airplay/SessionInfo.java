package tv.mooncast.receiver.airplay;

import java.util.function.Consumer;

/** What is known about the sender of the session that currently owns the screen. */
public final class SessionInfo {
    public final String senderName;
    public final String senderModel;
    /** Maps the sender's media timestamps to this device's {@link System#nanoTime()}. */
    public final SenderClock clock;
    /** The device its sender says it is, or null: see {@link SenderDevice}. */
    private final String senderDevice;
    private volatile boolean over;
    private volatile SessionCommands commands;

    SessionInfo(String senderName, String senderModel, SenderClock clock) {
        this(senderName, senderModel, clock, null);
    }

    SessionInfo(String senderName, String senderModel, SenderClock clock, String senderDevice) {
        this.senderName = senderName;
        this.senderModel = senderModel;
        this.clock = clock;
        this.senderDevice = senderDevice;
    }

    /**
     * Whether the sender of the session is the device a video or a photo says it comes from
     * ({@link PlaybackRequest#senderDevice}, {@link Photo#senderDevice}): false when either
     * names none.
     */
    public boolean isOf(String device) { return SenderDevice.same(senderDevice, device); }

    /**
     * True from the moment the receiver core begins to end the session. Its end reaches the
     * sink only once its streams are closed, which takes a moment: what the sink was told
     * before and has still to act on, on another thread, can tell from this that the session
     * does not go on.
     */
    public boolean over() {
        return over;
    }

    /** Requests the sender asynchronously; its next reports remain the only playback truth. */
    public void musicCommand(MusicCommand command,
            Consumer<MusicCommand.Result> completion) {
        if (over || commands == null) {
            completion.accept(over ? MusicCommand.Result.CLOSED : MusicCommand.Result.UNAVAILABLE);
        } else {
            commands.submit(command, completion);
        }
    }

    void commands(SessionCommands commands) { this.commands = commands; }

    /** The receiver core begins to end the session. */
    void end() {
        over = true;
    }
}
