package tv.mooncast.receiver.harness;

/** How the test sender serves the timing port it announces in its SETUP. */
public enum TimingLayout {
    /** Answers the 32-byte requests of the audio protocol. */
    COMPACT,
    /** Answers plain 48-byte NTP requests. */
    NTP,
    /** Announces a port and never answers: the receiver must fall back on arrival times. */
    SILENT,
    /** Announces no timing port at all. */
    ABSENT,
}
