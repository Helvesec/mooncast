package tv.mooncast.receiver.media;

import androidx.annotation.OptIn;
import androidx.media3.common.Format;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DecoderCounters;
import androidx.media3.exoplayer.DecoderReuseEvaluation;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import java.util.function.BooleanSupplier;

/** The player's quality and timing reports, heard on the main thread. */
@OptIn(markerClass = UnstableApi.class)
final class Media3News implements AnalyticsListener {
    /** media3 allocates new counters each time it enables its video renderer. */
    private static final class Drops {
        final DecoderCounters counters;
        int said;

        Drops(DecoderCounters counters) {
            this.counters = counters;
        }
    }

    private final PlayerCourse course;
    private final PlatformPlayer.Reports reports;
    private final BooleanSupplier released;
    private Drops drops;

    Media3News(PlayerCourse course, PlatformPlayer.Reports reports, BooleanSupplier released) {
        this.course = course;
        this.reports = reports;
        this.released = released;
    }

    @Override public void onVideoEnabled(EventTime when, DecoderCounters counters) {
        if (released.getAsBoolean()) return;
        drops = new Drops(counters);
    }

    @Override public void onVideoInputFormatChanged(EventTime when, Format format,
            DecoderReuseEvaluation decoder) {
        if (released.getAsBoolean()) return;
        course.quality(format.width + "x" + format.height
                + (format.bitrate > 0 ? " at " + format.bitrate / 1000 + " kbit/s" : "")
                + (decoder == null ? "" : decoder.result == DecoderReuseEvaluation.REUSE_RESULT_NO
                        ? ", with a new decoder" : ", with the same decoder"));
    }

    @Override public void onDroppedVideoFrames(EventTime when, int dropped, long elapsedMs) {
        if (released.getAsBoolean()) return;
        if (drops != null) drops.said += dropped;
        reports.onNews(PlayerNews.SLOW, dropped + " pictures dropped in " + elapsedMs
                + " ms, decoded too late to be shown");
    }

    /**
     * The losses not yet reported for the counters the player currently exposes. That may
     * already be the next activation while its onVideoEnabled callback is still queued.
     */
    int droppedUnsaid(DecoderCounters current) {
        if (current == null) return 0;
        current.ensureUpdated();
        int said = drops != null && drops.counters == current ? drops.said : 0;
        return Math.max(0, current.droppedBufferCount - said);
    }

    @Override public void onAudioUnderrun(EventTime when, int bufferSize,
            long bufferSizeMs, long elapsedSinceLastFeedMs) {
        if (released.getAsBoolean()) return;
        reports.onNews(PlayerNews.SLOW, "its sound ran dry, nothing fed for "
                + elapsedSinceLastFeedMs + " ms into a buffer of " + bufferSizeMs
                + " ms");
    }
}
