package tv.mooncast.receiver.media;

/**
 * How an error of media3 is worded for the log and for the reason a video is given up:
 * its number, its name, and the types of the exceptions it came from. Exception messages
 * may contain media URLs or network addresses.
 */
final class PlayerWords {
    private PlayerWords() {}

    /**
     * @param code the error code of media3
     * @param name the name media3 gives that code
     * @param cause what the error came from, or null
     */
    static String error(int code, String name, Throwable cause) {
        StringBuilder said = new StringBuilder("media3 error ").append(code).append(" (")
                .append(name).append(')');
        Throwable first = cause;
        Throwable last = cause;
        for (int depth = 0; last != null && last.getCause() != null && depth < 8; depth++) {
            last = last.getCause();
        }
        if (first != null) said.append(": ").append(first.getClass().getSimpleName());
        if (last != null && last != first) {
            said.append(", from ").append(last.getClass().getSimpleName());
        }
        return said.toString();
    }
}
