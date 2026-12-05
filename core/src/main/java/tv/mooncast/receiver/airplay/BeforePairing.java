package tv.mooncast.receiver.airplay;

import tv.mooncast.receiver.net.HttpRequest;

/** The requests a sender may make before the required code has been verified. */
final class BeforePairing {
    private BeforePairing() {}

    /** What a sender may ask before it has paired, on a receiver that requires a code. */
    static boolean allows(HttpRequest request) {
        String path = request.path();
        switch (request.method()) {
            case "OPTIONS":
                return true;
            case "GET":
                return path.equals("/info");
            case "POST":
                return path.equals("/pair-pin-start") || path.equals("/pair-setup-pin")
                        || path.equals("/pair-verify");
            default:
                return false;
        }
    }

}
