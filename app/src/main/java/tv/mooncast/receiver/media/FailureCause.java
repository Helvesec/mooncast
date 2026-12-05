package tv.mooncast.receiver.media;

/**
 * Why a video or a sound played from its address cannot be played. A card describes
 * causes the viewer can act on, over what the screen of the video covered. A decoder
 * reclaimed by the system instead yields playback without a failure card. The sender
 * is told the same for all of them, that the video failed; the log has the whole of
 * what was said.
 */
public enum FailureCause {
    /** A format, or a coding of the pictures or of the sound, that this device does not read. */
    UNSUPPORTED,
    /** The system took the decoder back: playback yields without blaming the content. */
    DECODER_RECLAIMED,
    /** Protected content, which nothing here plays. */
    PROTECTED,
    /** Its server refused to give it: access denied, or a link that has expired. */
    REFUSED,
    /** Its server answered that nothing is at its address. */
    NOT_FOUND,
    /** Its server cannot be reached, answers too late or not at all, or the network is lost. */
    UNREACHABLE,
    /**
     * The certificate of its server was refused because of the clock of this device, as
     * far as can be told: the viewer is told to set the date and the time.
     */
    CLOCK,
    /** The certificate of its server was refused, for another reason than the clock. */
    UNTRUSTED,
    /** Anything else. */
    OTHER;

    /**
     * What it means that a server of the web answered with {@code status} instead of the
     * video. 401, 403 and 407 deny access; 410 and 451 say the video is no longer given,
     * which is what a link answers once it has expired. 408, 429 and every 5xx are a
     * server that cannot answer now. Any other 4xx says that nothing is there.
     */
    public static FailureCause answered(int status) {
        if (status == 401 || status == 403 || status == 407 || status == 410
                || status == 451) {
            return REFUSED;
        }
        if (status == 408 || status == 429 || status >= 500 && status <= 599) {
            return UNREACHABLE;
        }
        return status >= 400 && status <= 499 ? NOT_FOUND : OTHER;
    }
}
