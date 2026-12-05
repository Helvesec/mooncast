package tv.mooncast.receiver.media;

import android.graphics.Bitmap;

/** The media screen, while it is up; called on the main thread. */
public interface MediaScreen extends MediaScreens.Screen {
    /** A video is to be shown: the screen offers its surface with {@link MediaPresenter#setDisplay}. */
    void onVideo();

    void onVideoSize(int width, int height);

    /**
     * What plays turned out to be a sound without pictures, or to have pictures after
     * all: the screen says that a sound is playing instead of staying black.
     */
    void onSoundOnly(boolean soundOnly);

    /**
     * What is laid over the video changed: the screen draws what {@code shown} says,
     * and only that.
     */
    void onOverlay(Overlay shown);

    void onPhoto(Bitmap photo);

    /**
     * Another card of the app is up over the screen, the pairing code or the words of a
     * failure, or none is any more: the screen keeps its scene and lets the card of a
     * sound in its middle go meanwhile. Told when it changes, and to a screen that
     * attaches under such a card.
     */
    default void onOtherCard(boolean up) {}
}
