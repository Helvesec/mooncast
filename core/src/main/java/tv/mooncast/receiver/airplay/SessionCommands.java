package tv.mooncast.receiver.airplay;

import java.util.function.Consumer;

/** Routes session commands; an ended session cannot command a later sender. */
final class SessionCommands {
    private boolean closed;
    private DacpRemote dacp;
    private EventCommands events;

    void events(EventCommands commands) {
        boolean ended;
        synchronized (this) { ended = closed; if (!ended) events = commands; }
        if (ended) commands.close();
    }

    void dacp(DacpRemote remote) {
        boolean ended;
        synchronized (this) { ended = closed; if (!ended) dacp = remote; }
        if (ended && remote != null) remote.close();
    }

    void headers(tv.mooncast.receiver.net.HttpRequest request) {
        DacpRemote remote;
        synchronized (this) { remote = dacp; }
        if (remote != null) remote.accept(request);
    }

    void submit(MusicCommand command, Consumer<MusicCommand.Result> completion) {
        DacpRemote remote;
        EventCommands eventCommands;
        boolean ended;
        synchronized (this) { ended = closed; remote = dacp; eventCommands = events; }
        Consumer<MusicCommand.Result> answer = result -> {
            synchronized (this) { if (closed) result = MusicCommand.Result.CLOSED; }
            if (command.movesPosition() && result == MusicCommand.Result.ACCEPTED) {
                result = MusicCommand.Result.ACKNOWLEDGED;
            }
            completion.accept(result);
        };
        if (!ended && command.movesPosition() && eventCommands != null
                && eventCommands.position(command.positionMs(), answer)) {
            return;
        }
        if (ended || remote == null) {
            completion.accept(ended ? MusicCommand.Result.CLOSED : MusicCommand.Result.UNAVAILABLE);
            return;
        }
        remote.submit(command, answer);
    }

    void close() {
        DacpRemote remote;
        EventCommands eventCommands;
        synchronized (this) {
            closed = true;
            remote = dacp;
            dacp = null;
            eventCommands = events;
            events = null;
        }
        if (remote != null) remote.close();
        if (eventCommands != null) eventCommands.close();
    }
}
