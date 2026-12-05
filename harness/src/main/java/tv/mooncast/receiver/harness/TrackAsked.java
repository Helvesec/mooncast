package tv.mooncast.receiver.harness;

import java.util.ArrayList;
import java.util.List;

/**
 * What a receiver asks a sender of music to say of the track it plays, read from the
 * feature bits it announces: bit 15 for the cover, bit 16 for the progress, bit 17 for
 * the title, the artist and the album.
 *
 * <p>An iPhone said nothing of its track to a receiver that announced {@code 0x8004293}
 * (15 November 2026), and all three to one that announced {@code 0x803C293} (16 November).
 * That each bit asks for its own part alone is what the public description of the protocol
 * says; it was not measured.
 */
final class TrackAsked {
    final boolean cover;
    final boolean progress;
    final boolean texts;

    private TrackAsked(boolean cover, boolean progress, boolean texts) {
        this.cover = cover;
        this.progress = progress;
        this.texts = texts;
    }

    /** What a receiver that announces {@code features} asks for. */
    static TrackAsked by(long features) {
        return new TrackAsked((features & (1L << 15)) != 0, (features & (1L << 16)) != 0,
                (features & (1L << 17)) != 0);
    }

    /**
     * The words of what a sender had to say and is not asked for, separated by commas: the
     * texts when {@code texts}, the cover when {@code cover}, the progress when
     * {@code progress}. Empty when everything it had to say is asked for.
     */
    String unasked(boolean texts, boolean cover, boolean progress) {
        List<String> left = new ArrayList<>();
        if (texts && !this.texts) left.add("the title");
        if (cover && !this.cover) left.add("the cover");
        if (progress && !this.progress) left.add("the progress");
        return String.join(", ", left);
    }
}
