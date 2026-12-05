package tv.mooncast.receiver;

import android.view.PixelCopy;

/**
 * Whether the mirror screen still waits for the first picture of its sender: what says
 * "Connexion à votre appareil…" until then (state 17 of the design). The
 * screen opens when the sender announces the format of its pictures; the first is drawn a
 * moment later, or much later on a slow network. Nothing tells the screen when: it asks
 * Android, every {@link #LOOK_EVERY_MS}, to copy what its surface shows, which Android does
 * once something was drawn on it and refuses, for want of anything, until then.
 *
 * <p>An answer that is neither stops the looking: what cannot be read is taken as drawn, so
 * that the words never stay over a picture. Only the first picture of a screen is waited
 * for: one that comes back from under the media screen shows what it is given at once.
 * Knows nothing of Android but the numbers of its answers; used from the main thread only.
 */
final class FirstPicture {
    /** What Android answered when asked to copy what the surface shows. */
    enum Copy {
        /** Something was drawn: the copy is made. */
        DRAWN,
        /** Nothing was drawn on the surface yet. */
        NOTHING_YET,
        /** The surface could not be read: gone, or of a kind that is not copied. */
        UNREADABLE;

        /** What the result {@code PixelCopy} gave its listener says. */
        static Copy of(int pixelCopyResult) {
            return pixelCopyResult == PixelCopy.SUCCESS ? DRAWN
                    : pixelCopyResult == PixelCopy.ERROR_SOURCE_NO_DATA ? NOTHING_YET
                    : UNREADABLE;
        }
    }

    /** How often the surface is looked at while nothing is drawn on it. */
    static final long LOOK_EVERY_MS = 100;

    private boolean waiting = true;

    /** True until the first picture came, or nothing is to be waited for any more. */
    boolean waiting() { return waiting; }

    /**
     * What a copy of the surface answered.
     *
     * @return true when the screen still waits, and the surface is looked at again
     */
    boolean copied(Copy answer) {
        if (answer != Copy.NOTHING_YET) waiting = false;
        return waiting;
    }
}
