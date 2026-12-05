package tv.mooncast.receiver.media;

/**
 * How long a video played from its address is given for each step of its loading, with
 * what was measured on the bench behind each limit. {@link LinkPlayer} sets the clocks
 * and does what each one says when it runs out.
 */
final class LoadLimits {
    /**
     * How long the move to the start position may take before the video plays from wherever
     * it is. The player reports every move it completes; this only keeps a video from
     * waiting for ever on one that it never reports.
     */
    static final long START_SEEK_MS = 10_000;
    /**
     * How long the video may take to load. Measured on the bench with media3: a file or a
     * playlist of the local network loads in 0.04 to 0.3 s, and one behind a network of
     * 900 kbit/s in 1 to 3 s; the player gives up by itself after 3 s on an address that
     * answers 404, and had not given up after 30 s on a port that does not answer nor on
     * a server that accepts the connection and stays silent. (The player of the platform
     * gave up after 30 s on a 404, after 132 s on a closed port, and never on a silent
     * server.) The sender is on "loading" meanwhile and the screen is black and kept lit.
     */
    static final long LOAD_MS = 30_000;
    /**
     * How long a video of the web may take to load before the relay looks at its
     * playlists. Measured on the bench: given a playlist that names a resource under a
     * scheme of a sender's own making, the player of the platform asks the web server for
     * that name as for a relative one, twice, gets 404, and then says nothing: no error
     * in 14 s, a black screen until the load limit. media3, given the same playlist, had
     * said nothing either when the look was due, and the video then loaded through the
     * relay, 2.2 s after the request. A playlist of the local network loads in 0.04 to
     * 0.3 s. The look is beside the player, which goes on loading meanwhile.
     */
    static final long LOOK_AFTER_MS = 2_000;

    private LoadLimits() {}
}
