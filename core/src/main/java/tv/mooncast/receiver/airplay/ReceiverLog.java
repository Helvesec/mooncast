package tv.mooncast.receiver.airplay;

/** Where the receiver core reports what it does. Messages never contain key material. */
public interface ReceiverLog {
    void info(String message);

    void warn(String message, Throwable cause);

    ReceiverLog NONE = new ReceiverLog() {
        @Override public void info(String message) {}
        @Override public void warn(String message, Throwable cause) {}
    };
}
