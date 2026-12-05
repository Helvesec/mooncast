package tv.mooncast.receiver.media;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Point;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.SurfaceHolder;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.ParserException;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.util.Util;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlaybackException;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.drm.DrmSessionManager;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory;
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.upstream.ParsingLoadable;
import androidx.media3.extractor.DefaultExtractorsFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import tv.mooncast.receiver.ThisDevice;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * media3 (ExoPlayer) as a {@link PlatformPlayer}: the player of the videos and sounds a
 * sender hands over by their address. It reads files (MP4 with its index at either end,
 * fragmented MP4, MPEG-TS, MP3, AAC and the other containers of media3) and live-stream
 * playlists with their qualities, their separate sound and their pieces in either form.
 *
 * <p>What it is given and what it is kept from:
 * <ul>
 * <li>it fetches over HTTP and HTTPS and nothing else, and follows a redirection from one
 * to the other: the relay of a video read through its sender is asked in clear on this
 * device and sends the player on to addresses of the web;</li>
 * <li>a cookie a server gives is given back to it: see {@link PlayerCookies};</li>
 * <li>nothing that manages rights is set up. A file or a playlist that names a scheme of
 * protection media3 knows fails by itself for want of one; a playlist that names a key of
 * protected content in any other way is refused when it is read ({@link PlaylistGuard}),
 * and so is an MP4 file whose tracks are described as protected ({@link Mp4Guard});</li>
 * <li>a track of an MP4 file that media3 has no reader for is one media3 does not speak
 * of: what the index of the file describes is compared with what media3 read of it, and
 * pictures or a sound that are missing are told as ones that no decoder takes
 * ({@link PlayerCourse#leftOut});</li>
 * <li>when the first decoder of a kind cannot be set up the next one is tried, and no
 * decoder is set up for an odd width or height: see {@link PlayerCourse#forDecoder};</li>
 * <li>the screen is given to media3 once the video is loaded and was told where to
 * start, not before: media3 draws the first picture it has as soon as it has a screen,
 * and that would be the one at 0 s of a video that starts further on;</li>
 * <li>of its tracks of text it reads the one the sender of the video chose, else the one
 * the caption setting of Android asks for, or none, and hands its captions over as text:
 * see {@link Media3Captions};</li>
 * <li>of its tracks of sound it plays the one the sender of the video chose, else its own:
 * see {@link Media3Sound};</li>
 * <li>a clip heard alone releases its video decoder by disabling that track type, and
 * restores it when its surface comes back, without restarting its sound:
 * see {@link Media3Pictures};</li>
 * <li>on a device of little memory it holds less of the video loaded ahead than media3
 * does by itself: see {@link BufferLimits};</li>
 * <li>on a television media3 is told that its screen does not turn, and a video whose
 * pictures a decoder refused is read again in a smaller quality when its playlist has
 * one: see {@link PictureSizes}.</li>
 * </ul>
 *
 * <p>What its states mean for the video is the rule of {@link PlayerCourse}. Made and
 * used on the main thread, where it reports as well.
 */
@OptIn(markerClass = UnstableApi.class)
final class Media3Player implements PlatformPlayer, Player.Listener {
    /** How often the share of the video that is loaded is told, as the platform's did. */
    private static final long BUFFERED_EVERY_MS = 1_000;
    /** The longest playlist that is read; one of a day of four-second pieces is 2 MB. */
    private static final int LONGEST_PLAYLIST = 16 * 1024 * 1024;

    /**
     * The players of the app, which all fetch with the same settings and hold as much of
     * a video loaded as the memory of the device allows: see {@link BufferLimits}.
     *
     * @param chosen what the sender of the video chose among its tracks
     * @param littleMemory a trial has the device taken for one of little memory
     */
    static Factory factory(Context context, CaptionBoard captions, SenderTracks chosen,
            boolean littleMemory, ReceiverLog log) {
        Context app = context.getApplicationContext();
        PlayerCookies.keep();
        ActivityManager system = app.getSystemService(ActivityManager.class);
        BufferLimits limits = BufferLimits.of(system.isLowRamDevice(),
                system.getMemoryClass(), littleMemory);
        // The size of the screen in its mode, as media3 reads it for itself.
        Point screen = Util.getCurrentDisplayModeSize(app);
        boolean television = ThisDevice.isTelevision(app);
        PictureSizes.Size fixed = PictureSizes.fixedScreen(television, screen.x, screen.y);
        return reports -> {
            log.info("Player: media3 " + limits);
            log.info("Player: media3 " + PictureSizes.told(television, fixed));
            return new Media3Player(app, reports, captions, chosen, limits, fixed);
        };
    }

    private final Reports reports;
    private final PlayerCourse course;
    private final Media3Pictures pictures = new Media3Pictures();
    private final StreamClock clock = new StreamClock();
    private final ExoPlayer player;
    /** media3 as the rules of a stream ask and order it. */
    private final Media3Stream stream;
    private final StreamReload reload;
    private final Media3Captions captions;
    private final Media3Sound sound;
    private final Media3Choices television;
    private final OkHttpDataSource.Factory web = new OkHttpDataSource.Factory(PlayerWeb.player());
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable tellBuffered = this::tellBuffered;
    private final Runnable moveTakesLong = this::moveTakesLong;
    /** Filled anew each time it is asked for: see {@link #latestMs}. */
    private final Timeline.Window window = new Timeline.Window();
    private Uri address;
    private LinkKind readAs;
    /** The screen of a television, which does not turn, or null: see {@link PictureSizes}. */
    private final PictureSizes.Size screen;
    /** What the video was refused in by a decoder, and drawn in. */
    private final PictureSizes.Tries sizes = new PictureSizes.Tries(PictureSizes.REFUSED);
    /** The qualities of its pictures, as media3 last listed them. */
    private List<PictureSizes.Quality> qualities = new ArrayList<>();
    /** What the address turned out not to be when read as a file, before it was read as a playlist. */
    private String notAFile;
    /**
     * What the index of the file being read describes, left there by the thread that
     * loads it; null for a playlist, and holding null until the index was read.
     */
    private AtomicReference<Mp4Guard.Described> inFile;
    /** The screen to draw on, kept until the video is loaded. */
    private SurfaceHolder display;
    private boolean released;
    /** Reports and drop counts for each activation of the video renderer. */
    private final Media3News news;

    /** @param screen the screen of a television, or null: see {@link PictureSizes} */
    private Media3Player(Context context, Reports reports, CaptionBoard board,
            SenderTracks chosen, BufferLimits limits, PictureSizes.Size screen) {
        this.reports = reports;
        this.screen = screen;
        this.course = new PlayerCourse(reports);
        ExoPlayer.Builder builder = new ExoPlayer.Builder(context)
                .setRenderersFactory(
                        new Media3Renderers(context, sizes).setEnableDecoderFallback(true))
                .setLooper(Looper.getMainLooper())
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(), /* handleAudioFocus= */ false);
        if (limits.bounded) builder.setLoadControl(held(limits));
        player = builder.build();
        // media3 reads the screen in its mode at each choice, as one that does not turn.
        if (screen != null) {
            player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                    .setViewportSizeToPhysicalDisplaySize(false).build());
        }
        stream = new Media3Stream(player, reports);
        reload = new StreamReload(clock, stream);
        player.addListener(this);
        TrackNews tracks = new TrackNews(reports);
        captions = new Media3Captions(context, player, board, chosen, reports, tracks);
        sound = new Media3Sound(player, chosen, reports, tracks);
        television = new Media3Choices(player, chosen, tracks, board);
        news = new Media3News(course, reports, () -> released);
        player.addAnalyticsListener(news);
    }

    /**
     * What media3 holds loaded on a device of little memory: no further ahead than the
     * rule says, and no more bytes, the bytes deciding when the two disagree. When it
     * starts to play, and again after a wait, is as media3 sets it.
     */
    private static DefaultLoadControl held(BufferLimits limits) {
        return new DefaultLoadControl.Builder()
                .setBufferDurationsMs(BufferLimits.SHORT_MS, BufferLimits.SHORT_MS,
                        DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                        DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS)
                .setTargetBufferBytes(BufferLimits.SHORT_BYTES)
                .setPrioritizeTimeOverSizeThresholds(false)
                .build();
    }

    // ---- Orders ----

    @Override public void setVolume(float gain) { player.setVolume(gain); }

    @Override public void setPicturesNeeded(boolean needed) { pictures.needed(player, needed); }

    @Override public void load(String location) {
        address = Uri.parse(location);
        readAs = LinkKind.of(location);
        player.setMediaSource(source());
        player.prepare();
        main.postDelayed(tellBuffered, BUFFERED_EVERY_MS);
    }

    /**
     * media3 stands idle once it has reported an error, and keeps its place, its
     * source, its screen and whether it runs: prepared again, it loads from that place.
     * Where a stream that is still being made is loaded from, and where it goes on once
     * its playlist is read anew, is the rule of {@link StreamReload}.
     */
    @Override public boolean loadAgain() {
        course.loadsAgain();
        reload.again();
        if (!released) player.prepare();
        return true;
    }

    @Override public void setDisplay(SurfaceHolder holder) {
        display = holder;
        if (holder == null) {
            player.clearVideoSurface();
        } else if (course.isLoaded()) {
            player.setVideoSurfaceHolder(holder);
        }
    }

    @Override public void seekTo(long positionMs) {
        course.moveAsked();
        main.removeCallbacks(moveTakesLong);
        main.postDelayed(moveTakesLong, PlayerCourse.MOVE_IN_SILENCE_MS);
        long length = player.getDuration();
        player.seekTo(clock.inWindow(positionMs, windowStartMs(),
                length == C.TIME_UNSET ? 0 : length));
    }

    @Override public void start() { player.play(); }

    @Override public void pause() { player.pause(); }

    @Override public void setSpeed(float speed) { setSpeed(player, speed); }

    static void setSpeed(Player player, float speed) {
        player.setPlaybackParameters(new PlaybackParameters(speed, 1f));
    }

    @Override public boolean isLive() { return stream.stillMade(); }

    @Override public long positionMs() {
        return clock.told(player.getCurrentPosition(), windowStartMs());
    }

    @Override public long earliestMs() { return clock.counted(0, windowStartMs()); }

    /**
     * The end of a file, or of a stream that is whole. For a stream that is still being
     * made, the place media3 starts it at and holds it to: a few pieces behind the last
     * one made, so that there is always one more to load. None for a video media3 does
     * not move in: see {@link StreamClock#latest}.
     */
    @Override public long latestMs() {
        Timeline timeline = player.getCurrentTimeline();
        if (timeline.isEmpty()) return -1;
        timeline.getWindow(player.getCurrentMediaItemIndex(), window);
        // What media3 has no time for is its C.TIME_UNSET, which is less than 0.
        return clock.latest(window.isSeekable, window.isDynamic
                ? window.getDefaultPositionMs() : window.getDurationMs(), windowStartMs());
    }

    private long windowStartMs() { return stream.windowStartMs(); }

    /** Losses not yet announced by the current activation of media3's video renderer. */
    @Override public int droppedUnsaid() {
        return news.droppedUnsaid(player.getVideoDecoderCounters());
    }

    @Override public void release() {
        released = true;
        course.close();
        captions.release();
        sound.release();
        television.release();
        main.removeCallbacks(tellBuffered);
        main.removeCallbacks(moveTakesLong);
        player.release();
    }

    // ---- What is loaded, and how ----

    private MediaSource source() {
        MediaItem item = MediaItem.fromUri(address);
        inFile = null;
        if (readAs == LinkKind.PLAYLIST) {
            return new HlsMediaSource.Factory(web)
                    .setPlaylistParserFactory(new GuardedPlaylists())
                    .experimentalParseSubtitlesDuringExtraction(true)
                    .setDrmSessionManagerProvider(unused -> DrmSessionManager.DRM_UNSUPPORTED)
                    .createMediaSource(item);
        }
        inFile = new AtomicReference<>();
        return new ProgressiveMediaSource.Factory(GuardedFile.over(web, inFile),
                new DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)
                        .setTextTrackTranscodingEnabled(true))
                .setDrmSessionManagerProvider(unused -> DrmSessionManager.DRM_UNSUPPORTED)
                .createMediaSource(item);
    }

    /** The playlist readers of media3, each behind {@link PlaylistGuard}. */
    private static final class GuardedPlaylists implements HlsPlaylistParserFactory {
        private final HlsPlaylistParserFactory readers = new DefaultHlsPlaylistParserFactory();

        @Override public ParsingLoadable.Parser<androidx.media3.exoplayer.hls.playlist.HlsPlaylist>
                createPlaylistParser() {
            return guarded(readers.createPlaylistParser());
        }

        @Override public ParsingLoadable.Parser<androidx.media3.exoplayer.hls.playlist.HlsPlaylist>
                createPlaylistParser(HlsMultivariantPlaylist multivariantPlaylist,
                        HlsMediaPlaylist previousMediaPlaylist) {
            return guarded(readers.createPlaylistParser(multivariantPlaylist,
                    previousMediaPlaylist));
        }

        private static ParsingLoadable.Parser<androidx.media3.exoplayer.hls.playlist.HlsPlaylist>
                guarded(ParsingLoadable.Parser<
                        androidx.media3.exoplayer.hls.playlist.HlsPlaylist> reader) {
            return (uri, stream) -> {
                byte[] body = whole(stream);
                String protection =
                        PlaylistGuard.protection(new String(body, StandardCharsets.UTF_8));
                if (protection != null) {
                    throw new GuardedFile.Refused(protection, C.DATA_TYPE_MANIFEST);
                }
                return reader.parse(uri, new ByteArrayInputStream(body));
            };
        }

        private static byte[] whole(InputStream stream) throws IOException {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            byte[] piece = new byte[8192];
            for (int read; (read = stream.read(piece)) >= 0; ) {
                body.write(piece, 0, read);
                if (body.size() > LONGEST_PLAYLIST) {
                    throw ParserException.createForMalformedManifest(
                            "a playlist of more than " + LONGEST_PLAYLIST + " bytes", null);
                }
            }
            return body.toByteArray();
        }
    }

    // ---- Reports of media3 ----

    @Override public void onPlaybackStateChanged(int state) {
        if (released) return;
        PlayerCourse.State now = state == Player.STATE_READY ? PlayerCourse.State.READY
                : state == Player.STATE_BUFFERING ? PlayerCourse.State.BUFFERING
                : state == Player.STATE_ENDED ? PlayerCourse.State.ENDED
                : PlayerCourse.State.IDLE;
        boolean wasLoaded = course.isLoaded();
        // A file of which media3 read no track at all never says what it chose.
        if (state == Player.STATE_READY || state == Player.STATE_ENDED) {
            tellChosen(player.getCurrentTracks());
            if (released) return;
        }
        if (state == Player.STATE_READY) reload.ready();
        long duration = player.getDuration();
        Format pictures = player.getVideoFormat();
        int[] size = pictures == null ? new int[] {0, 0}
                : PlayerCourse.shown(pictures.width, pictures.height,
                        pictures.pixelWidthHeightRatio, pictures.rotationDegrees);
        course.state(now, StreamClock.length(duration == C.TIME_UNSET ? 0 : duration,
                player.isCurrentMediaItemDynamic()), size[0], size[1]);
        // The video heard that it is loaded and said where it starts: now the screen.
        if (!released && !wasLoaded && course.isLoaded() && display != null) {
            player.setVideoSurfaceHolder(display);
        }
    }

    /** Each time media3 has read the playlist of a stream, and when it is given one. */
    @Override public void onTimelineChanged(Timeline timeline, int reason) {
        if (!released) reload.listed();
    }

    @Override public void onRenderedFirstFrame() {
        if (released) return;
        course.pictureDrawn();
        picturesDrawn();
    }

    @Override public void onVideoSizeChanged(VideoSize size) {
        if (released) return;
        // media3 has turned the picture already; the shape of its points is still to apply.
        int[] shown = PlayerCourse.shown(size.width, size.height, size.pixelWidthHeightRatio, 0);
        if (shown[0] > 0) reports.onPictureSize(shown[0], shown[1]);
        picturesDrawn();
    }

    /** Pictures are drawn, on a screen it was given once loaded, in the quality decoded. */
    private void picturesDrawn() {
        Format pictures = player.getVideoFormat();
        if (!course.isLoaded() || pictures == null) return;
        String said = sizes.drawnNews(pictures.sampleMimeType,
                PictureSizes.size(pictures.width, pictures.height));
        if (said != null) {
            reports.onNews(PlayerNews.QUALITY, pictures.width + "x" + pictures.height
                    + ", drawn: " + said);
        }
    }

    /** What the file is tagged with, or what a radio says of itself and of what it plays. */
    @Override public void onMediaMetadataChanged(MediaMetadata said) {
        if (!released) reports.onTitle(MediaTitle.of(said.title, said.station));
    }

    @Override public void onTracksChanged(Tracks tracks) {
        if (released) return;
        List<PictureSizes.Quality> listed = qualities(tracks);
        if (!listed.isEmpty()) qualities = listed;
        tellChosen(tracks);
    }

    /** The sizes of the tracks of pictures media3 read in the video. */
    private static List<PictureSizes.Quality> qualities(Tracks tracks) {
        List<PictureSizes.Quality> sizes = new ArrayList<>();
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_VIDEO) continue;
            for (int track = 0; track < group.length; track++) {
                Format format = group.getTrackFormat(track);
                sizes.add(PictureSizes.quality(format.id, format.sampleMimeType,
                        format.width, format.height));
            }
        }
        return sizes;
    }

    /** The pictures a renderer gave up on; of a size not known when none did. */
    private static PictureSizes.Quality refusedPictures(PlaybackException error) {
        Format format = error instanceof ExoPlaybackException
                && ((ExoPlaybackException) error).type == ExoPlaybackException.TYPE_RENDERER
                ? ((ExoPlaybackException) error).rendererFormat : null;
        return format == null ? PictureSizes.quality(null, 0, 0) : PictureSizes.quality(
                format.id, format.sampleMimeType, format.width, format.height);
    }

    /** Tells what of the video is not played, from what media3 read and chose of it. */
    private void tellChosen(Tracks tracks) {
        Mp4Guard.Described file = inFile == null ? null : inFile.get();
        if (has(tracks, C.TRACK_TYPE_VIDEO)) reports.onVideoTrack();
        course.chosen(
                pictures.omittedOnPurpose(tracks) ? null
                        : PlayerCourse.leftOut("its pictures", leftOut(tracks, C.TRACK_TYPE_VIDEO),
                        has(tracks, C.TRACK_TYPE_VIDEO), file == null ? null : file.pictures),
                PlayerCourse.leftOut("its sound", leftOut(tracks, C.TRACK_TYPE_AUDIO),
                        has(tracks, C.TRACK_TYPE_AUDIO), file == null ? null : file.sound));
    }

    /** True when media3 read a track of that kind in the video. */
    private static boolean has(Tracks tracks, int kind) {
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() == kind) return true;
        }
        return false;
    }

    /** What the tracks of one kind are when there are some and none is played; else null. */
    private static String leftOut(Tracks tracks, int kind) {
        String what = null;
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != kind) continue;
            if (group.isSelected()) return null;
            if (what == null && group.length > 0) {
                Format format = group.getTrackFormat(0);
                what = (kind == C.TRACK_TYPE_VIDEO ? "its pictures, " : "its sound, ")
                        + (format.sampleMimeType == null ? "of a kind unknown"
                                : format.sampleMimeType)
                        + (format.codecs == null ? "" : " " + format.codecs)
                        + (format.width > 0 ? " " + format.width + "x" + format.height : "");
            }
        }
        return what;
    }

    @Override public void onPlayerError(PlaybackException error) {
        if (released) return;
        String said = PlayerWords.error(error.errorCode, error.getErrorCodeName(),
                error.getCause());
        if (!course.isLoaded() && readAs == LinkKind.FILE && !GuardedFile.refused(error)
                && error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED) {
            // Its address did not say what it is and it is no file media3 knows: it may
            // be a playlist, which is read in another way.
            readAs = LinkKind.PLAYLIST;
            notAFile = said;
            player.setMediaSource(source());
            player.prepare();
            return;
        }
        if (course.isLoaded() && !clock.isLost()
                && error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            // Paused, or without data, for longer than the stream keeps its pieces: the
            // one it was at is gone. It goes on from where the stream is now, which is
            // what media3 calls its default position, and loads it anew from there.
            clock.startsAgain(player.getCurrentPosition(), windowStartMs());
            reports.onNews(PlayerNews.SLOW, "its stream no longer holds the piece it was at ("
                    + said + "); it goes on from where the stream is now");
            if (released) return;
            player.seekToDefaultPosition();
            player.prepare();
            return;
        }
        PictureSizes.Quality refused = refusedPictures(error);
        PictureSizes.Size next = sizes.refusal(error.errorCode, refused, qualities, screen);
        if (next != null) {
            // Its decoder did not take these pictures: it is read again from where it was,
            // in the qualities left, the refused one put behind every other.
            reports.onNews(PlayerNews.QUALITY, next + " at the most, read again from where "
                    + "they were: its decoder refused " + refused + " (" + said + ")");
            if (released) return;
            course.loadsAgain();
            player.prepare();
            return;
        }
        String request = refusedRequest(error,
                RequestShapes.relayOf(address == null ? null : address.toString()));
        if (request != null) said = said + "; " + request;
        reports.onError(Failures.ofMedia3(error.errorCode, GuardedFile.refused(error),
                answered(error), error.getCause(), System.currentTimeMillis()),
                notAFile == null ? said : said + "; read as a file before that: " + notAFile);
    }

    /**
     * The request a server answered with a status that is no answer, as far as the log
     * may say it ({@link RequestShapes#failed}); null when none was. {@code relay} is the
     * start of the addresses of the relay the player reads from, or null.
     */
    private static String refusedRequest(Throwable error, String relay) {
        for (int depth = 0; error != null && depth < 8; depth++) {
            if (error instanceof HttpDataSource.InvalidResponseCodeException) {
                HttpDataSource.InvalidResponseCodeException refused =
                        (HttpDataSource.InvalidResponseCodeException) error;
                String range = RequestShapes.range(refused.dataSpec.position,
                        refused.dataSpec.length);
                List<String> headers =
                        new ArrayList<>(refused.dataSpec.httpRequestHeaders.keySet());
                if (range != null) headers.add("Range");
                return RequestShapes.failed(refused.dataSpec.uri.toString(), relay, headers,
                        range, refused.responseCode, refused.headerFields.keySet(),
                        refused.responseBody);
            }
            error = error.getCause();
        }
        return null;
    }

    /** The status a server answered instead of the video, 0 when none did. */
    private static int answered(Throwable error) {
        for (int depth = 0; error != null && depth < 8; depth++) {
            if (error instanceof HttpDataSource.InvalidResponseCodeException) {
                return ((HttpDataSource.InvalidResponseCodeException) error).responseCode;
            }
            error = error.getCause();
        }
        return 0;
    }

    private void moveTakesLong() {
        if (!released) course.moveTakesLong();
    }

    private void tellBuffered() {
        if (released) return;
        if (course.isLoaded()) reports.onBuffered(player.getBufferedPercentage());
        main.postDelayed(tellBuffered, BUFFERED_EVERY_MS);
    }
}
