package tv.mooncast.receiver.media;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What the video that plays says in captions at this moment, between the player, which
 * writes it at each change, and the media screen, which reads it while it is up. It
 * keeps the last thing written: a screen that opens in the middle of a line is told
 * that line at once. A player that is released writes that nothing is said.
 *
 * <p>Main thread only.
 */
public final class CaptionBoard {
    /** Who draws the captions. */
    public interface Reader {
        /** @param said the captions to show from now on; none to show nothing */
        void onCaptions(List<Caption> said);
    }

    private List<Caption> said = Collections.emptyList();
    private Reader reader;

    /** The captions shown from now on are these, and only these. */
    void say(List<Caption> now) {
        if (said.isEmpty() && now.isEmpty()) return;
        said = Collections.unmodifiableList(new ArrayList<>(now));
        if (reader != null) reader.onCaptions(said);
    }

    /** A screen is up: it is told what is said now, and of every change from here on. */
    public void read(Reader screen) {
        reader = screen;
        screen.onCaptions(said);
    }

    /** A screen is gone. One that was replaced by another meanwhile changes nothing. */
    public void leave(Reader screen) {
        if (reader == screen) reader = null;
    }
}
