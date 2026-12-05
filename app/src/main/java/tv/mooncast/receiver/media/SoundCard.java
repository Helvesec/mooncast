package tv.mooncast.receiver.media;

/**
 * The card of a sound, or of a music clip heard alone, handed over by its address,
 * laid over the other apps
 * in place of its screen (states 30 to 32 of the design): what the
 * presenter tells it while it is laid. Called on the main thread.
 */
public interface SoundCard {
    /** Enables the existing music-card controls for a clip heard without its picture. */
    default void forMusicClip(Runnable hide) {}

    /** What is laid over the sound now: the card says it ({@link SoundFace}). */
    void show(Overlay now);

    /** The sound is over, or has pictures after all: the card goes. */
    void lift();
}
