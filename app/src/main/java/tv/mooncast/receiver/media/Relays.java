package tv.mooncast.receiver.media;

import tv.mooncast.receiver.airplay.SenderResources;

/**
 * Makes, for one video, what stands between its player and its sender when the player
 * cannot fetch the video by itself: see {@link SenderRelay}. The app gives the relays that
 * serve the player over HTTP on this device; a test gives one it answers by hand.
 */
interface Relays {
    /** The relay of one video; closed with its player. */
    interface Relay {
        /** Ends it: nothing more is served, asked or reported. */
        void close();
    }

    /**
     * Where a relay reports, on the main thread: ready once at the most, and failed once
     * for as long as it gives nothing. A host that keeps the video through a failure
     * ({@link PatientPlayer#keepsThrough}) hears of the next one only after the relay
     * has given something again.
     */
    interface Host {
        /** The video can be loaded from {@code localAddress}, an address of this device. */
        void onRelayReady(String localAddress);

        /**
         * The video cannot be read through its sender, now or after it was ready: the
         * sender gave nothing, said no, or the content is protected.
         *
         * @param cause why, as far as the viewer is told
         * @param why the same in the words of the log
         */
        void onRelayFailed(FailureCause cause, String why);

        /**
         * A look found that the video is not on the web: its address answers that
         * there is nothing there to give. No player will load it, however long it asks.
         */
        void onNotOnTheWeb(FailureCause cause, String why);
    }

    /** For a video whose address only its sender reads. */
    Relay open(String address, SenderResources sender, Host host);

    /**
     * For a video with an ordinary web address that its player could not load: looks
     * whether its playlists name what only its sender reads, and is ready if they do. It
     * fails, for no other reason than that, if they do not; and says so when the address
     * itself answers that the video is not there.
     */
    Relay look(String address, SenderResources sender, Host host);
}
