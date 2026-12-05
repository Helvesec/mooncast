package tv.mooncast.receiver.media;

import java.util.function.BooleanSupplier;
import tv.mooncast.receiver.airplay.Photo;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.media.MediaScreens.Content;

/**
 * The photo on the screen of the media, or on its way there: kept for the screen that
 * comes, waited for a limited time, given up, or taken away. It shares the screen with the
 * video through the {@link MediaScreens} of the presenter, and lets {@code replaces} end
 * what a photo read takes the place of.
 *
 * <p>Used from the main thread only.
 */
final class PhotoShow {
    private final ReceiverLog log;
    private final MediaScreens<MediaPresenter.Screen> screens;
    private final MediaPresenter.Host host;
    private final int screenWidth;
    private final int screenHeight;
    private final BooleanSupplier replaces;
    /** The wait of a photo for its screen. */
    private final ScreenWait photoWait;
    private DecodedPhoto photo;
    /** The device that shows it. */
    private String device;

    /** @param replaces ends the old media; false if that release yielded playback */
    PhotoShow(MainThread main, ReceiverLog log, MediaScreens<MediaPresenter.Screen> screens,
            MediaPresenter.Host host, int screenWidth, int screenHeight, BooleanSupplier replaces) {
        this.log = log;
        this.screens = screens;
        this.host = host;
        this.screenWidth = screenWidth;
        this.screenHeight = screenHeight;
        this.replaces = replaces;
        this.photoWait = new ScreenWait(main, MediaPresenter.SCREEN_LIMIT_MS, this::onPhotoUnseen);
    }

    /**
     * Shows the photo {@code shown}, read as {@code picture}, on the screen that is up or on
     * the one it asks for; null when it is not an image this device reads.
     */
    void show(Photo shown, DecodedPhoto picture) {
        if (picture == null) {
            // For the core the photo is on screen all the same: its sender clears it, or
            // the next one replaces it. The photo before must not stand in for it.
            drop();
            boolean cleared = screens.cannotShow(Content.PHOTO);
            log.warn("Photo: " + shown + " is not an image this device reads"
                    + (cleared ? "; the photo before is taken off the screen" : ""), null);
            return;
        }
        if (!replaces.getAsBoolean()) return;
        photo = picture;
        device = shown.senderDevice;
        log.info("Photo: " + shown + " shown as " + picture.width + "x" + picture.height
                + " in a frame of " + frameOf(picture));
        boolean open = screens.show(Content.PHOTO);
        MediaPresenter.Screen up = screens.attached();
        if (up != null) {
            showOn(up);
            return;
        }
        photoWait.begin();
        if (open) host.openMediaScreen();
    }

    /** A screen came: the photo waits for one no longer. */
    void screenCame() {
        photoWait.end();
    }

    /** Shows the photo kept on the screen {@code shown}, which is up. */
    void showOn(MediaPresenter.Screen shown) {
        shown.onPhoto(photo.picture);
        host.onMediaSeen(device);
    }

    /** No screen came for the photo within its limit: nobody sees it, and it is given up. */
    private void onPhotoUnseen() {
        log.info("Photo: given up, no screen opened within "
                + MediaPresenter.SCREEN_LIMIT_MS / 1000 + " s");
        drop();
        // Nothing is shown from now on; the stop the core sends back finds nothing to end.
        screens.clear();
        host.onPhotoUnseen();
    }

    /** Whether a photo is kept, on its screen or for the screen it waits for. */
    boolean keeps() {
        return photo != null;
    }

    /** Lets go of the photo, and of its wait for a screen with it. */
    void drop() {
        photo = null;
        photoWait.end();
    }

    private String frameOf(DecodedPhoto picture) {
        PhotoFrame frame = PhotoFrame.fit(picture.width, picture.height, 0, screenWidth,
                screenHeight);
        return frame.width + "x" + frame.height;
    }

    /** The sender took its photo away. */
    void clear() {
        if (screens.content() != Content.PHOTO && photo == null) return;
        log.info("Photo: cleared");
        drop();
        if (screens.content() == Content.PHOTO) screens.clear();
    }
}
