package tv.mooncast.receiver;

import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;
import tv.mooncast.receiver.media.Overlay;

/**
 * The times of what plays in the band of the HUD of a video
 * ({@code res/layout/media_hud.xml}): the line that says how far what plays is, the time
 * played and the length; they write what an {@link Overlay} says. What has no end says
 * "Live" in place of its length and keeps its line with nothing of it played.
 */
final class MediaTimes {
    private final ProgressBar progress;
    private final TextView played;
    private final TextView length;

    /** @param within the view the times are found in */
    MediaTimes(View within) {
        progress = within.findViewById(R.id.media_times_progress);
        played = within.findViewById(R.id.media_times_played);
        length = within.findViewById(R.id.media_times_length);
    }

    void show(Overlay shown) {
        played.setText(shown.played);
        if (shown.live()) {
            length.setText(R.string.hud_live);
            progress.setProgress(0);
            progress.setVisibility(View.VISIBLE);
        } else {
            length.setText(shown.length);
            progress.setProgress(shown.thousandths);
            progress.setVisibility(View.VISIBLE);
        }
    }
}
