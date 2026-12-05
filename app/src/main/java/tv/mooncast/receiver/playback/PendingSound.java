package tv.mooncast.receiver.playback;

/** What {@link AudioPlayback} knows about a frame until the samples of it come back. */
final class PendingSound {
    final long tag;
    /** Where its first sample is in the sender's count of samples. */
    final long position;
    final long senderTimeNs;
    final long deliveredNs;
    final boolean lost;
    /** It does not start where the frame before it ended. */
    final boolean jumped;
    /** The frames before it were left out undecoded for being late. */
    final boolean afterLateSound;
    /** It was held through a pause and timed again: see {@link SoundPiece#held}. */
    final boolean held;
    /** It does not go on from what is written before it: see {@link SoundPiece#apart}. */
    final boolean apart;
    final boolean resumeJoin;
    /** How many samples of each channel a piece has; 0 for a frame of the stream. */
    final int frames;
    /** Its samples are silence made here: it was lost, or could not be decoded. */
    boolean silent;

    PendingSound(long tag, long position, long senderTimeNs, long deliveredNs, boolean lost,
            boolean jumped, boolean afterLateSound) {
        this(tag, position, senderTimeNs, deliveredNs, lost, jumped, afterLateSound, false, false,
                false, 0);
    }

    /** A piece that needs no decoder. */
    PendingSound(long tag, SoundPiece piece, boolean jumped) {
        this(tag, piece.position, piece.senderTimeNs, piece.deliveredNs, piece.lost(), jumped,
                false, piece.held, piece.apart, piece.resumeJoin, piece.frames);
    }

    private PendingSound(long tag, long position, long senderTimeNs, long deliveredNs,
            boolean lost, boolean jumped, boolean afterLateSound, boolean held, boolean apart,
            boolean resumeJoin, int frames) {
        this.tag = tag;
        this.position = position;
        this.senderTimeNs = senderTimeNs;
        this.deliveredNs = deliveredNs;
        this.lost = lost;
        this.jumped = jumped;
        this.afterLateSound = afterLateSound;
        this.held = held;
        this.apart = apart;
        this.resumeJoin = resumeJoin;
        this.frames = frames;
        silent = lost;
    }

    /** Samples a decoder gave for the frame of that tag, all of it or a part. */
    static final class Chunk {
        final long tag;
        final short[] samples;

        Chunk(long tag, short[] samples) {
            this.tag = tag;
            this.samples = samples;
        }
    }
}
