package tv.mooncast.receiver.media;

import java.net.CookieHandler;
import java.net.CookieManager;

/**
 * The cookies of the servers a video is fetched from. A server may give a cookie with
 * the list of the qualities of a stream and want it back with every list and piece it
 * names; a player that does not give it back is refused the rest (403).
 *
 * <p>The web clients of the player and of the relay ({@link PlayerWeb}) give a cookie back
 * through what this keeps. The player of the platform set up such a store for the whole
 * process at its first connection, so every video had it. This sets up the same: for the
 * process, in memory only, gone with the process, taking what the server that was asked
 * gives and nothing from another one.
 */
final class PlayerCookies {
    private PlayerCookies() {}

    /** Has the process keep cookies, unless something of it keeps them already. */
    static synchronized CookieHandler keep() {
        if (CookieHandler.getDefault() == null) CookieHandler.setDefault(new CookieManager());
        return CookieHandler.getDefault();
    }
}
