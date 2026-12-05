package tv.mooncast.receiver;

/**
 * What the home screen says of the receiver, at one instant. "Ready" means that a sender
 * can find it: the receiver core listens, the device is on a network and the system answered
 * that both records are announced. A core that listens under an announcement the system has
 * not answered for, or refused, or on a device that lost its network, is not ready, and the
 * screen says which.
 */
final class Readiness {
    enum Phase {
        /** The receiver core is starting. */
        STARTING,
        /** The core could not start; it is being tried again. */
        START_FAILED,
        /** The core listens; the system has not answered for the announcement yet. */
        ANNOUNCING,
        /** The core listens; the announcement was refused and is being tried again. */
        NOT_ANNOUNCED,
        /** The core listens; the device has no network, whatever was announced before. */
        NO_NETWORK,
        /** The core listens and is announced. */
        READY,
        /** A sender is mirroring its screen or playing its sound. */
        SESSION
    }

    final Phase phase;
    /**
     * Whether senders can find the receiver right now: both records are announced and the
     * device has a network. It is not the phase: a session may go on under an announcement
     * that was refused or is being asked for again, opened by a sender that already knew
     * where the receiver is.
     */
    final boolean announced;
    /** The name senders show: the one the system announced, or the one asked for until then. */
    final String name;
    /** The name senders show for sound alone when it is another one; null otherwise. */
    final String soundName;
    /** The port the core listens on, which the announcement names; 0 while it does not listen. */
    final int port;
    /** The port the core wanted. */
    final int wantedPort;
    /** The sender of the session; null outside one or when it gave no name. */
    final String sender;
    /** Why the core could not start; null unless {@link Phase#START_FAILED}. */
    final String startFailure;
    /** The record refused; null unless {@link Phase#NOT_ANNOUNCED}. */
    final Announcement.Record refusedRecord;
    /** Its error code, as {@link Announcement#refusalCode}. */
    final int refusalCode;
    /**
     * True when the core listens and requires the code on screen of every device it does
     * not know: the home screen then says that a code will come. See {@link AccessRule}.
     */
    final boolean codeRequired;

    private Readiness(Phase phase, boolean announced, String name, String soundName, int port,
            int wantedPort, String sender, String startFailure,
            Announcement.Record refusedRecord, int refusalCode, boolean codeRequired) {
        this.codeRequired = codeRequired;
        this.phase = phase;
        this.announced = announced;
        this.name = name;
        this.soundName = soundName;
        this.port = port;
        this.wantedPort = wantedPort;
        this.sender = sender;
        this.startFailure = startFailure;
        this.refusedRecord = refusedRecord;
        this.refusalCode = refusalCode;
    }

    /**
     * @param askedName the name the receiver asks to be announced under
     * @param listeningPort the port the core listens on, or 0 while it does not
     * @param wantedPort the port it wanted
     * @param startFailure why the last start failed, or null when it did not
     * @param announcement what became of the announcement
     * @param connected whether the device has a network; an announcement the system
     *        answered for stays answered when the network goes
     * @param inSession whether a session is in progress
     * @param sender the name its sender gave, or null
     */
    static Readiness of(String askedName, int listeningPort, int wantedPort,
            String startFailure, Announcement announcement, boolean connected,
            boolean inSession, String sender) {
        if (listeningPort == 0) {
            return new Readiness(startFailure == null ? Phase.STARTING : Phase.START_FAILED,
                    false, askedName, null, 0, wantedPort, null, startFailure, null, 0,
                    false);
        }
        String screenName = announcement.screenName();
        String name = screenName == null ? askedName : screenName;
        String soundName = announcement.soundName();
        if (soundName != null && soundName.equals(name)) soundName = null;
        Announcement.State announced = announcement.state();
        Phase phase;
        if (inSession) {
            // A sender got in: whatever the announcement is at, this is what is going on.
            phase = Phase.SESSION;
        } else if (!connected) {
            phase = Phase.NO_NETWORK;
        } else if (announced == Announcement.State.ANNOUNCED) {
            phase = Phase.READY;
        } else if (announced == Announcement.State.REFUSED) {
            phase = Phase.NOT_ANNOUNCED;
        } else {
            phase = Phase.ANNOUNCING;
        }
        boolean refused = phase == Phase.NOT_ANNOUNCED;
        return new Readiness(phase, connected && announced == Announcement.State.ANNOUNCED,
                name, soundName, listeningPort, wantedPort, inSession ? sender : null, null,
                refused ? announcement.refusedRecord() : null,
                refused ? announcement.refusalCode() : 0, false);
    }

    /**
     * As {@link #of}, of a receiver that runs under the options {@code bench}, which are
     * {@link BenchOptions#NONE} outside a trial: the port it wanted is the one they name,
     * and its core was started to require the code they impose, or the one the rule of the
     * app requires when they impose none. See {@link CoreConfig}, which starts it so.
     */
    static Readiness under(BenchOptions bench, String askedName, int listeningPort,
            String startFailure, Announcement announcement, boolean connected,
            boolean inSession, String sender) {
        return of(askedName, listeningPort, bench.controlPort, startFailure, announcement,
                connected, inSession, sender)
                .requiringCode(AccessRule.codeRequired(bench.requireCode));
    }

    /**
     * This, of a receiver whose core was started to require the code of every device it
     * does not know, or to require none. A core that does not listen requires nothing of
     * anybody yet.
     */
    Readiness requiringCode(boolean required) {
        boolean asked = required && port != 0;
        if (asked == codeRequired) return this;
        return new Readiness(phase, announced, name, soundName, port, wantedPort, sender,
                startFailure, refusedRecord, refusalCode, asked);
    }

    /** True when the core listens on another port than the one it wanted. */
    boolean onAnotherPort() {
        return port != 0 && port != wantedPort;
    }
}
