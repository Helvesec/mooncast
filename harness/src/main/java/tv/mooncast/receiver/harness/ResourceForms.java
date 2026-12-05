package tv.mooncast.receiver.harness;

import java.util.LinkedHashMap;
import java.util.Map;
import tv.mooncast.receiver.harness.PlaybackSender.Resource;

/**
 * The forms of the exchange of a resource, as the one real sender of that kind that was
 * measured served it: how a request for a resource it answers reads, and how its answer is
 * written. Pure functions, without state, called on the threads of the channels of a
 * {@link PlaybackSender} and by the tests; that class keeps its names for them.
 */
final class ResourceForms {
    /** The types of the event that asks for a resource and of the action that gives it. */
    private static final String RESOURCE_REQUEST = "unhandledURLRequest";
    private static final String RESOURCE_ANSWER = "unhandledURLResponse";
    /** What stands there for a request in a form no real sender was seen to answer. */
    static final String UNANSWERED = "? a request in a form no real sender answered";

    private ResourceForms() {}

    /**
     * True when {@code event}, one the receiver sent, has the type of a request for a
     * resource, whatever else it is made of.
     */
    static boolean asksResource(Map<String, Object> event) {
        return RESOURCE_REQUEST.equals(event.get("type"));
    }

    /**
     * What {@code event} asks for, the dictionary that holds the number of the request and
     * its address, when it asks in a form a real sender answered; null otherwise.
     *
     * <p>In a YouTube handoff, the request is answered when the video number stands beside the type
     * under {@code sessionID} and what is asked stands in the dictionary {@code request},
     * with or without the number of the video in it once more. The request whose number
     * and address stand beside the type was acknowledged and never answered, and so was
     * the one that had them in a dictionary {@code params} with the number of the video in
     * it once more. The one that had them in {@code params} without that number was
     * acknowledged ten seconds after it left, its video over already: whether a real
     * sender answers it was not measured. Nor was a request without the number of the
     * video beside the type tried.
     *
     * <p>This sender answers the two forms that were answered and no other, at once and
     * with 200: a receiver that asks in a form no real sender was seen to answer gets
     * nothing here either. The late acknowledgement is not done again here.
     */
    static Map<?, ?> resourceAsked(Map<String, Object> event) {
        if (!asksResource(event) || !(event.get("sessionID") instanceof Number)
                || !(event.get("request") instanceof Map<?, ?>)) {
            return null;
        }
        Map<?, ?> asked = (Map<?, ?>) event.get("request");
        return asked.get("FCUP_Response_RequestID") instanceof Number
                && asked.get("FCUP_Response_URL") instanceof String ? asked : null;
    }

    /**
     * The action that answers the request {@code number} with {@code found}, in the forms
     * measured from the iPhone: beside the type a dictionary {@code params}. For a
     * resource that is given it holds the resource, the address that was asked, the
     * status and the number of the request, in that order, and no headers. For one that
     * is elsewhere it holds the address that was asked, the number of the request, the
     * status and a dictionary of headers with the one header {@code Location}, in that
     * order, and no resource at all; in the trial of an answer that names no address,
     * no headers either.
     */
    static Map<String, Object> resourceAnswer(Object number, Object address, Resource found) {
        Map<String, Object> given = new LinkedHashMap<>();
        if (found.saysElsewhere()) {
            given.put("FCUP_Response_URL", address);
            given.put("FCUP_Response_RequestID", number);
            given.put("FCUP_Response_StatusCode", found.status);
            if (!found.location.isEmpty()) {
                Map<String, Object> headers = new LinkedHashMap<>();
                headers.put("Location", found.location);
                given.put("FCUP_Response_Headers", headers);
            }
        } else {
            given.put("FCUP_Response_Data", found.data);
            given.put("FCUP_Response_URL", address);
            given.put("FCUP_Response_StatusCode", found.status);
            given.put("FCUP_Response_RequestID", number);
        }
        Map<String, Object> action = new LinkedHashMap<>();
        action.put("type", RESOURCE_ANSWER);
        action.put("params", given);
        return action;
    }
}
