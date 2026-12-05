package tv.mooncast.receiver.media;

/** One track of sound of a video, as far as the choice of its sender looks at it. */
final class SoundTrack {
    /** The language the track is said to be in, as a language tag; null when unsaid. */
    final String language;
    /** The name the stream gives the track, as a menu shows it; null when unsaid. */
    final String name;
    /** A track the device can play. */
    final boolean readable;

    SoundTrack(String language, String name, boolean readable) {
        this.language = language;
        this.name = name;
        this.readable = readable;
    }
}
