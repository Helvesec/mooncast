package tv.mooncast.receiver;

import android.content.Intent;

/**
 * How the service brings one of its screens in front of what the television shows.
 *
 * <p>When a screen is opened, the system tells the one that was in front that its viewer
 * brings something else there, unless whoever opens the new screen says that no viewer
 * did. All service-owned presentations below declare an internal transition. The card of
 * a pairing code is laid over what is in front, which stays visible around it, and it comes
 * because a sender asked for a code: the viewer went nowhere, and what is under the card
 * must not hold its viewer for gone. The music screen did, and then closed for the rest
 * of its session the next time the television went to sleep.
 *
 * <p>The media screen comes because a sender handed a video or a photo over: the viewer
 * went nowhere either. A phone that plays its music here hands the video of its track over
 * from the session of that music, which stays open under the video; its music screen, told
 * that its viewer left, closed for the rest of the session, and after the video the sound
 * went on behind the home screen of the app. It now
 * only waits hidden under the media screen; Home on the media screen leaves it as well, which
 * the media screen tells it through the service
 * ({@link tv.mooncast.receiver.media.ScreenStop#leavesTheMusicUnder}).
 *
 * <p>The card of a failure comes because a video failed: the viewer went nowhere either,
 * and what is under the card, the mirror of a session or its music, must not hold its
 * viewer for gone.
 *
 * <p>The music screen returns when its covering video ends. Opening it must not tell that
 * video's closing window that the viewer left: a Back already held still belongs to the
 * session being returned. Home remains a departure reported by the system itself.
 */
final class ScreenLaunch {
    private ScreenLaunch() {}

    /** The flags of the request that opens {@code screen} from the service. */
    static int flags(Class<?> screen) {
        int flags = Intent.FLAG_ACTIVITY_NEW_TASK;
        if (screen == PairingCodeActivity.class || screen == MediaActivity.class
                || screen == FailureCardActivity.class || screen == MusicActivity.class) {
            flags |= Intent.FLAG_ACTIVITY_NO_USER_ACTION;
        }
        return flags;
    }
}
