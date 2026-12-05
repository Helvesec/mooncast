package tv.mooncast.receiver.net;

import java.net.ProtocolException;

/**
 * A request announces a body larger than any its reader takes. Nothing of the body was
 * read: the request is known by its head alone, which is enough to answer it in its own
 * protocol before the connection is closed.
 */
public final class BodyTooLargeException extends ProtocolException {
    private static final long serialVersionUID = 1L;
    /** How much of an announced length is kept: a head may hold sixteen thousand digits. */
    private static final int SHOWN_DIGITS = 20;

    private final transient HttpRequest head;
    private final String announced;

    BodyTooLargeException(HttpRequest head, String announced) {
        super("Request body too large");
        this.head = head;
        this.announced = announced.length() <= SHOWN_DIGITS ? announced
                : announced.substring(0, SHOWN_DIGITS) + "...";
    }

    /** The request as its head tells it, with no body. */
    public HttpRequest head() { return head; }

    /** The length the request announced, as it was written and no more than its start. */
    public String announced() { return announced; }
}
