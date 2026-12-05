package tv.mooncast.receiver;

/**
 * What became of the announcement on the network: the two records senders browse for, one
 * for a mirrored screen and one for sound alone. A sender finds the receiver only once the
 * system has answered that both are announced; until then, and after a refusal, the
 * receiver listens and nobody can know.
 *
 * <p>The system may give a record another name than the one asked for, when a device on
 * the network already bears it. The name it answers is the one senders show.
 *
 * <p>A refusal is tried again, later each time. It stays what is told while it is tried
 * again: only both records announced take it off. A record the system has not answered for
 * within {@link #ANSWER_LIMIT_MS} counts as refused; an answer that comes after that, before
 * the records were asked for again, still counts, and both records announced that way are
 * announced: asking again would only withdraw them.
 *
 * <p>Used from the main thread only.
 */
final class Announcement {
    enum State {
        /** Nothing was asked to be announced. */
        NONE,
        /** Asked for; the system has not answered for both records yet. */
        PENDING,
        /** Both records are announced: senders can find the receiver. */
        ANNOUNCED,
        /** Refused, or never answered; it is being tried again. */
        REFUSED
    }

    enum Record {
        SCREEN("_airplay._tcp"),
        SOUND("_raop._tcp");

        final String serviceType;

        Record(String serviceType) {
            this.serviceType = serviceType;
        }
    }

    /** How long the system is given to answer for both records. */
    static final long ANSWER_LIMIT_MS = 15_000;
    /** What an event answers when nothing is to be tried again for it. */
    static final long NO_RETRY = -1;
    /**
     * What an answer says when both records are announced after all, though this attempt
     * was held refused: asking again, which was planned, must be called off.
     */
    static final long CALL_OFF = -2;
    /** In place of an error code: the system never answered. */
    static final int NO_ANSWER = -1;
    /** In place of an error code: the system did not take the request at all. */
    static final int NOT_TAKEN = -2;

    private final String[] names = new String[Record.values().length];
    private boolean asked;
    private int attempt;
    private int port;
    /** This attempt was refused already, and is tried again once. */
    private boolean attemptRefused;
    /** How many attempts in a row were refused. */
    private int refusals;
    /** The record of the last refusal, until both are announced; null without one. */
    private Record refusedRecord;
    private int refusalCode;

    /**
     * The two records are asked for, to point at {@code port}.
     *
     * @return the number of this attempt, which its answers are told under
     */
    int begin(int port) {
        asked = true;
        attempt++;
        this.port = port;
        attemptRefused = false;
        forgetNames();
        return attempt;
    }

    /** The records are withdrawn; whatever is still answered for them no longer counts. */
    void withdraw() {
        asked = false;
        attempt++;
        attemptRefused = false;
        refusals = 0;
        refusedRecord = null;
        forgetNames();
    }

    /**
     * The system announced {@code record} of attempt {@code number} under {@code name}.
     *
     * @return {@link #CALL_OFF} when this makes both records announced in an attempt that
     *         was held refused, for want of an answer in time, and is to be asked again;
     *         {@link #NO_RETRY} otherwise
     */
    long onRegistered(int number, Record record, String name) {
        if (number != attempt || !asked) return NO_RETRY;
        names[record.ordinal()] = name;
        // A record the system refused is never named: both named is both announced.
        if (!bothNamed()) return NO_RETRY;
        boolean heldRefused = attemptRefused;
        attemptRefused = false;
        refusals = 0;
        refusedRecord = null;
        return heldRefused ? CALL_OFF : NO_RETRY;
    }

    /**
     * The system refused {@code record} of attempt {@code number}.
     *
     * @return in how many milliseconds both records must be asked for again, or
     *         {@link #NO_RETRY} when that is already under way or the answer is out of date
     */
    long onRefused(int number, Record record, int errorCode) {
        if (number != attempt || !asked) return NO_RETRY;
        return refused(record, errorCode);
    }

    /**
     * {@link #ANSWER_LIMIT_MS} have passed since attempt {@code number} was asked for.
     *
     * @return as {@link #onRefused}
     */
    long onAnswerLimit(int number) {
        if (number != attempt || !asked || attemptRefused) return NO_RETRY;
        for (Record record : Record.values()) {
            if (names[record.ordinal()] == null) return refused(record, NO_ANSWER);
        }
        return NO_RETRY;
    }

    State state() {
        if (!asked) return State.NONE;
        if (refusedRecord != null) return State.REFUSED;
        return bothNamed() ? State.ANNOUNCED : State.PENDING;
    }

    /** The port the records point at. */
    int port() { return port; }

    /** The name senders show for a mirrored screen, or null while it is not announced. */
    String screenName() {
        return names[Record.SCREEN.ordinal()];
    }

    /**
     * The name senders show for sound alone, or null while it is not announced. That record
     * is named "identifier@name"; senders show what follows the sign.
     */
    String soundName() {
        String name = names[Record.SOUND.ordinal()];
        if (name == null) return null;
        return name.substring(name.indexOf('@') + 1);
    }

    /** The record last refused, or null when {@link #state} is not {@link State#REFUSED}. */
    Record refusedRecord() { return refusedRecord; }

    /** The error code of the system, {@link #NO_ANSWER} or {@link #NOT_TAKEN}. */
    int refusalCode() { return refusalCode; }

    private long refused(Record record, int errorCode) {
        refusedRecord = record;
        refusalCode = errorCode;
        // Both records are asked for again together: the second refusal of one attempt
        // must not ask for them a second time.
        if (attemptRefused) return NO_RETRY;
        attemptRefused = true;
        refusals++;
        return RetryDelay.afterFailures(refusals);
    }

    private boolean bothNamed() {
        for (String name : names) {
            if (name == null) return false;
        }
        return true;
    }

    private void forgetNames() {
        for (int i = 0; i < names.length; i++) names[i] = null;
    }
}
