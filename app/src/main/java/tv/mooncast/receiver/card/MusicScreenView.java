package tv.mooncast.receiver.card;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import tv.mooncast.receiver.R;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.music.MusicFace;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.music.TrackTime;
import static tv.mooncast.receiver.card.MusicScreenDrawing.*;

/** Music presentation only: the service still owns all sound, focus and session rules. */
public final class MusicScreenView extends View {
    private record Picture(Content content, Bitmap blur, Controls progress, TrackInfo track,
            MusicProgressFade times, boolean landscape) { }
    private final MusicContentTransition<Picture> transition = new MusicContentTransition<>();
    private final ArtworkBackground artwork = new ArtworkBackground();
    private final Runnable tick = this::tick;
    private final Runnable frame = this::frame;
    private final Runnable landscapeReady = this::refresh;
    private final Runnable preparationTimeout = this::refresh;
    private static final long PREPARATION_LIMIT_MS = 1_000;
    private long preparationStarted;
    private boolean preparationRequested;
    private final Drawable backdrop = new Drawable() {
        @Override public void draw(Canvas canvas) { drawBackdrop(canvas); }
        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter filter) { }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    };
    private CardScene scene;
    private NowPlaying<Bitmap> music;
    private BooleanSupplier playing;
    private String device = "";
    private Bitmap requestedCover;
    private boolean requestedWaiting;
    private TrackInfo waitingForCover;
    private float requestedTitleTop;
    private Bitmap preparedBlur;
    private boolean artworkReady;
    private Picture beforeArtwork;
    private Picture olderArtwork;
    private float olderArtworkAlpha;
    private float beforeArtworkAlpha = 1;
    private Picture beforeBackdrop;
    private Picture shownBackdrop;
    private long backdropBegan;
    private float backdropFraction = 1;
    private Picture departingArtwork;
    private Picture scenePicture;
    private Picture sceneBefore;
    private float sceneAlpha = -1;
    private float sceneReveal = -1;
    private long artworkBegan;
    private MusicProgressFade times;
    private Controls controls = new Controls("", "", "", "", 0, false, "pause");
    private boolean visible;
    private boolean coveredByOpaqueCard;
    private boolean framesPaused;
    private long pausedAt;
    private float artworkFraction = 1;
    private AndroidMusicPen drawing;
    private Layout layout;
    private float layoutDensity;
    private MusicWordCover wordCover;
    private MusicControlsVisibility commands;
    private final ScreenBar bar = new ScreenBar();
    private MusicCoverTurn<Bitmap> coverTurn;
    private float departingCoverReveal = 1;
    private float coverShadow = 1, outgoingShadow = 1;
    private boolean coverWithdrawal;
    private final Runnable quiet = this::frame;

    public MusicScreenView(Context context, AttributeSet attributes) {
        super(context, attributes);
        setFocusable(false);
    }

    public void scene(CardScene scene) {
        this.scene = scene;
        scene.musicBackground(backdrop, FALLBACK_VEIL);
    }

    public void follow(NowPlaying<Bitmap> music, BooleanSupplier playing, String device) {
        this.music = music;
        this.playing = playing;
        this.device = device;
        if (commands == null) commands = new MusicControlsVisibility(SystemClock.uptimeMillis());
        armQuietTime();
        refresh();
        tick();
    }

    /** Only two scalar values cross a configuration change, never a View or a bitmap. */
    public float[] commandsState() {
        if (commands == null) return null;
        long now = SystemClock.uptimeMillis();
        boolean animate = ValueAnimator.areAnimatorsEnabled();
        return new float[] {commands.alpha(now, animate), commands.rest(now, animate)};
    }

    public void restoreCommands(float[] state) {
        if (state == null || state.length != 2) return;
        long now = SystemClock.uptimeMillis();
        commands = new MusicControlsVisibility(now);
        commands.restore(now, state[0], state[1]);
    }

    /** Remote keys recall commands; vertical ones only that while hidden ({@link ScreenBar}). */
    public boolean remoteKey(int keyCode, int repeats) {
        if (commands == null) return false;
        boolean revealOnly = bar.key(keyCode, repeats, commands.remote(SystemClock.uptimeMillis(),
                ValueAnimator.areAnimatorsEnabled()), controls.progress());
        armQuietTime();
        frame();
        return revealOnly;
    }

    public boolean barMarked() { return bar.marked(controls.progress()); }

    private void armQuietTime() {
        removeCallbacks(quiet);
        if (commands == null || !visible || coveredByOpaqueCard) return;
        long delay = commands.untilQuiet(SystemClock.uptimeMillis());
        if (delay > 0) postDelayed(quiet, delay);
    }

    private float commandsAlpha() {
        return commands == null ? 1 : commands.alpha(SystemClock.uptimeMillis(),
                ValueAnimator.areAnimatorsEnabled());
    }

    private float commandsPosition() {
        return commands == null ? 1 : 1 - commands.rest(SystemClock.uptimeMillis(),
                ValueAnimator.areAnimatorsEnabled());
    }

    /** An opaque app card hides pixels, not the session or its presentation clock. */
    public void coveredByOpaqueCard(boolean covered) {
        if (coveredByOpaqueCard == covered) return;
        coveredByOpaqueCard = covered;
        if (scene != null) scene.coveredByOpaqueCard(covered);
        long now = SystemClock.uptimeMillis();
        if (covered) {
            if (commands != null) commands.hidden(now, ValueAnimator.areAnimatorsEnabled());
            removeCallbacks(frame);
            removeCallbacks(quiet);
        } else {
            if (commands != null && visible) commands.returned(now);
            armQuietTime();
            refresh();
        }
    }

    /** A translucent card must never share its reading area with the music's words. */
    public void wordsCoveredByCard(boolean covered) {
        if (wordCover == null) wordCover = new MusicWordCover();
        wordCover.covered(covered, presentationTime(), ValueAnimator.areAnimatorsEnabled());
        frame();
    }

    public void stopFollowing() {
        music = null;
        playing = null;
        requestedCover = null;
        waitingForCover = null;
        preparedBlur = null;
        artworkReady = false;
        preparationRequested = false;
        coverWithdrawal = false;
        removeCallbacks(preparationTimeout);
        // Keep the final frame until the window detaches; closing is not a new landscape.
        artwork.close();
        if (coverTurn != null) coverTurn.clear();
        if (drawing != null) drawing.clearCover();
        if (scene != null) scene.cancelLandscapePreparation();
        removeCallbacks(tick);
        removeCallbacks(frame);
        removeCallbacks(quiet);
        setKeepScreenOn(false);
    }

    public void refresh() {
        if (music == null) return;
        boolean arrives = playing.getAsBoolean();
        long position = music.barAim().shownPositionMs(), duration = music.durationMs();
        TrackInfo track = music.track();
        MusicFace face = MusicFace.of(track, music.senderName(), arrives, music.silenced(),
                music.restored(), position, duration);
        setKeepScreenOn(arrives);
        String origin = face.sender.isEmpty() ? getResources().getString(
                R.string.music_card_origin_unnamed) : getResources().getString(
                R.string.music_card_origin, face.sender);
        String title = face.title.isEmpty() ? getResources().getString(
                R.string.music_card_untitled) : face.title;
        boolean currentProgress = music.timesShown();
        controls = new Controls(origin, MusicCard.stateText(getResources(), face.state, device),
                TrackTime.format(position), TrackTime.format(duration),
                duration > 0 ? (float) position / duration : 0, face.progress && currentProgress,
                face.sign.name().toLowerCase(Locale.ROOT));
        long now = presentationTime();
        boolean animate = ValueAnimator.areAnimatorsEnabled();
        Bitmap cover = face.unknown ? null : music.artwork();
        boolean waiting = cover == null && music.artworkWaiting();
        if (waiting) waitingForCover = track;
        boolean coverArrived = cover != null && waitingForCover != null
                && MusicProgressFade.same(waitingForCover, track);
        if (cover != null && (getWidth() <= 0 || getHeight() <= 0)) return;
        float titleTop = cover == null ? 0 : layout().title().top() / getHeight();
        if (!preparationRequested || cover != requestedCover || titleTop != requestedTitleTop
                || waiting != requestedWaiting) {
            preparationRequested = true;
            requestedCover = cover;
            requestedWaiting = waiting;
            requestedTitleTop = titleTop;
            Picture current = transition.shown();
            preparedBlur = current == null ? null : current.blur;
            artworkReady = false;
            preparationStarted = SystemClock.uptimeMillis();
            removeCallbacks(preparationTimeout);
            postDelayed(preparationTimeout, PREPARATION_LIMIT_MS);
            if (waiting) artwork.close();
        }
        if (cover == null) artworkReady = true;
        // Briefly wait for a complete image. A slow worker must not hide a whole short track;
        // after one second the words use the best prepared background (or dark ground).
        if (!waiting) artwork.request(cover, titleTop, blurred -> {
            if (music == null || requestedCover != cover || requestedTitleTop != titleTop) return;
            preparedBlur = blurred;
            artworkReady = true;
            refresh();
        });
        setContentDescription(origin + ". " + title + ". " + face.artist + ". "
                + controls.state());
        boolean landscapeReady = true;
        if (scene != null) {
            if (cover == null && !waiting || (waiting || !artworkReady)
                    && transition.shown() != null && transition.shown().landscape)
                landscapeReady = scene.prepareLandscape(this.landscapeReady);
            else scene.cancelLandscapePreparation();
        }
        // An undecided cover or a pending blur keeps the last ground and its landscape reserved.
        // Its JPEG can enter immediately; a slower blur then dissolves independently.
        boolean preparing = !waiting && !coverArrived
                && (!artworkReady || animate && !landscapeReady);
        if (!preparing) removeCallbacks(preparationTimeout);
        if (preparing && SystemClock.uptimeMillis() - preparationStarted < PREPARATION_LIMIT_MS) {
            transition.awaitPicture();
            updateTimes(track, now, animate);
            frame();
            return;
        }
        transition.advance(now, animate);
        updateTimes(track, now, animate);
        Picture previous = transition.shown();
        // A removed image finishes its turn with the mixture beneath it. The empty case
        // dissolves from its resting face; a newer JPEG can still join the running turn.
        coverWithdrawal = animate && cover == null && previous != null
                && previous.content.cover() != null && MusicProgressFade.same(previous.track, track)
                && coverTurn != null && coverTurn.turning(now);
        if (coverWithdrawal) { frame(); return; }
        Picture next = new Picture(new Content(cover, title, face.artist, face.album,
                face.unknown, waiting), preparedBlur, controls, track, times,
                cover == null && !waiting
                        || (waiting || !artworkReady) && previous != null && previous.landscape);
        boolean wasLeaving = transition.leaving();
        transition.update(track, next, now, animate);
        if (previous != null && transition.leaving()) {
            previous.times.depart(now);
            if (!wasLeaving) {
                departingArtwork = previous;
                artworkFraction = coverFraction(now);
                backdropFraction = backdropFraction(now);
                departingCoverReveal = coverTurn == null ? 1 : coverTurn.reveal(now);
            }
        }
        Picture shown = transition.shown();
        if (animate && transition.alpha() > 0 && previous != null && shown != previous) {
            // JPEG and blur arrive independently; neither restarts the other's reveal.
            if (shown.content.cover() != previous.content.cover()
                    || shown.content.artworkWaiting() != previous.content.artworkWaiting()) {
                boolean joins = shown.content.cover() != null && coverTurn != null
                        && coverTurn.turning(now);
                if (!joins) {
                    float reveal = coverFraction(now);
                    olderArtwork = shown.content.cover() != null ? beforeArtwork : null;
                    olderArtworkAlpha = olderArtwork == null ? 0 : 1 - reveal;
                    beforeArtworkAlpha = olderArtwork == null ? 1 : reveal;
                    beforeArtwork = previous;
                    outgoingShadow = coverShadow;
                    artworkBegan = now;
                }
            }
        }
        if (coverArrived && artworkReady) waitingForCover = null;
        frame();
    }

    private void updateTimes(TrackInfo track, long now, boolean animate) {
        Picture shown = transition.shown();
        if (times == null || !MusicProgressFade.same(times.track, track))
            times = new MusicProgressFade(track);
        times.enrich(track);
        boolean wordsVisible = shown != null && transition.alpha() > 0
                && !transition.leaving() && MusicProgressFade.same(shown.track, track);
        times.update(controls.progress(), now, animate, wordsVisible);
    }

    private void tick() {
        removeCallbacks(tick);
        if (music == null || !visible) return;
        music.tick(System.nanoTime(), playing.getAsBoolean());
        refresh();
        postDelayed(tick, 500);
    }

    private void frame() {
        removeCallbacks(frame);
        long now = presentationTime();
        boolean animate = ValueAnimator.areAnimatorsEnabled();
        if (coverWithdrawal && (coverTurn == null || !coverTurn.turning(now) || !animate)) {
            coverWithdrawal = false;
            refresh();
            return;
        }
        transition.advance(now, animate);
        Picture picture = transition.shown();
        if (coverTurn == null) coverTurn = new MusicCoverTurn<>();
        Bitmap shownCover = picture == null ? null : (Bitmap) picture.content.cover();
        boolean newTurn = picture != null && (visible && !coveredByOpaqueCard || !animate)
                && coverTurn.shown(shownCover, now, animate, beforeArtwork == null
                        || departingArtwork != null && picture != departingArtwork);
        if (newTurn) outgoingShadow = coverShadow;
        if (newTurn && drawing != null) drawing.clearCover();
        if (visible && !coveredByOpaqueCard && animate
                && coverTurn.moving(now, true) && shownCover != null) {
            if (drawing == null) drawing = new AndroidMusicPen(getResources());
            Layout at = layout();
            drawing.prepareCover(shownCover, at.cover(), 20 * at.unit(), frame);
        } else if (drawing != null && !coverTurn.moving(now, animate)) drawing.clearCover();
        if (departingArtwork != null && (!transition.leaving() || picture != departingArtwork)) {
            departingArtwork = null;
            beforeArtwork = null;
            beforeBackdrop = null;
            shownBackdrop = null;
        }
        if (!animate || departingArtwork == null
                && now - artworkBegan >= MusicContentTransition.FADE_MILLIS) beforeArtwork = null;
        if (beforeArtwork == null) olderArtwork = null;
        if (departingArtwork == null) artworkFraction = coverFraction(now);
        advanceBackdrop(picture, now, animate);
        if (coveredByOpaqueCard) return;
        if (scene != null) {
            scene.musicHeaderAlpha(commandsAlpha());
            boolean currentLandscape = shownBackdrop != null && shownBackdrop.landscape;
            if (currentLandscape && (scenePicture == null
                    || !scenePicture.landscape)) scene.usePreparedLandscape();
            boolean previousLandscape = beforeBackdrop != null
                    && beforeBackdrop.landscape;
            float reveal = backdropReveal();
            float landscape = beforeBackdrop == null ? (currentLandscape ? 1 : 0)
                    : previousLandscape ? outgoingAlpha(backdropReveal(), transition.alpha())
                            : currentLandscape ? reveal : 0;
            float credit = beforeBackdrop == null ? landscape
                    : (previousLandscape ? 1 - reveal : 0) + (currentLandscape ? reveal : 0);
            scene.artworkBackground(backdrop, landscape * transition.alpha(),
                    credit * transition.alpha(), currentLandscape && beforeBackdrop != null);
            if (!sameBackdrop(shownBackdrop, scenePicture) || !sameBackdrop(beforeBackdrop, sceneBefore)
                    || sceneAlpha != transition.alpha() || sceneReveal != reveal) {
                scene.invalidate();
                scenePicture = shownBackdrop;
                sceneBefore = beforeBackdrop;
                sceneAlpha = transition.alpha();
                sceneReveal = reveal;
            }
        }
        invalidate();
        boolean timesMoving = animate && picture != null && picture.times.moving(now)
                && transition.alpha() > 0;
        boolean artworkMoving = (beforeArtwork != null || beforeBackdrop != null)
                && departingArtwork == null;
        boolean wordsMoving = wordCover != null && wordCover.moving(now, animate);
        boolean commandsMoving = commands != null
                && commands.moving(SystemClock.uptimeMillis(), animate);
        if (visible && (transition.moving() || artworkMoving || timesMoving || wordsMoving
                || commandsMoving || coverTurn.moving(now, animate)))
            postOnAnimation(frame);
    }

    private static boolean sameBackdrop(Picture first, Picture second) {
        return first == second || first != null && second != null
                && first.blur == second.blur && first.landscape == second.landscape;
    }

    private long presentationTime() {
        return framesPaused ? pausedAt : SystemClock.uptimeMillis();
    }

    /** A departing track keeps the exact image mixture that was visible when it left. */
    private float coverFraction(long now) {
        return beforeArtwork == null ? 1 : CardCurve.FAST_OUT_SLOW_IN.at(
                (now - artworkBegan) / (float) MusicContentTransition.FADE_MILLIS);
    }

    private float artworkReveal() { return beforeArtwork == null ? 1 : artworkFraction; }

    /** The two opaque images dissolve as one group under the track's departure alpha. */
    private float outgoingArtwork() {
        return outgoingAlpha(artworkReveal(), transition.alpha());
    }

    private void advanceBackdrop(Picture target, long now, boolean animate) {
        if (shownBackdrop == null || !animate) {
            shownBackdrop = target;
            beforeBackdrop = null;
            backdropFraction = 1;
            return;
        }
        if (departingArtwork != null) return;
        if (now - backdropBegan >= MusicContentTransition.FADE_MILLIS) beforeBackdrop = null;
        // Finish the visible mixture before consuming the latest target. This keeps at most
        // the two painted backgrounds and the newest one, never a chain of retained layers.
        if (beforeBackdrop == null && !sameBackdrop(shownBackdrop, target)) {
            beforeBackdrop = shownBackdrop;
            shownBackdrop = target;
            backdropBegan = now;
        }
        backdropFraction = backdropFraction(now);
    }

    private float backdropFraction(long now) {
        return beforeBackdrop == null ? 1 : CardCurve.FAST_OUT_SLOW_IN.at(
                (now - backdropBegan) / (float) MusicContentTransition.FADE_MILLIS);
    }

    private float backdropReveal() { return beforeBackdrop == null ? 1 : backdropFraction; }

    @Override protected void onDraw(Canvas canvas) {
        if (coveredByOpaqueCard) return;
        Picture picture = transition.shown();
        Layout at = layout();
        AndroidMusicPen pen = pen(canvas);
        float wordsAlpha = wordCover == null ? 1 : wordCover.alpha(presentationTime(),
                ValueAnimator.areAnimatorsEnabled());
        if (picture != null) {
            float degrees = coverTurn == null ? 0 : coverTurn.angle(presentationTime(),
                    ValueAnimator.areAnimatorsEnabled());
            pen.pushTranslation(contentOffset(at, commandsPosition()));
            pen.pushAlpha(transition.alpha());
            Bitmap cover = (Bitmap) picture.content.cover();
            boolean turningArrival = coverTurn != null && coverTurn.owns(cover)
                    && beforeArtwork != null;
            float chrome = coverTurn == null ? 1 : coverTurn.chrome(presentationTime(),
                    ValueAnimator.areAnimatorsEnabled());
            coverShadow = drawCoverTransition(pen, at,
                    olderArtwork == null ? null : olderArtwork.content,
                    olderArtworkAlpha, beforeArtworkAlpha,
                    beforeArtwork == null ? null : beforeArtwork.content, picture.content,
                    artworkReveal(), pen.isOpaque(cover)
                            ? outgoingArtwork() : 1 - artworkReveal(), degrees, chrome,
                    turningArrival, transition.leaving() ? departingCoverReveal
                            : coverTurn == null ? 1 : coverTurn.reveal(presentationTime()),
                    outgoingShadow);
            pen.pushAlpha(wordsAlpha);
            drawWords(pen, at, picture.content);
            pen.popAlpha();
            pen.popAlpha();
            pen.popTranslation();
        }
        Controls shown = progress(picture);
        float progressAlpha = picture == null ? 0 : picture.times.alpha(presentationTime(),
                transition.alpha(), ValueAnimator.areAnimatorsEnabled());
        pen.pushAlpha(commandsAlpha());
        drawPanel(pen, at, controls, shown, progressAlpha,
                shown == null ? "" : shown.state(), transition.alpha(), wordsAlpha, barMarked());
        pen.popAlpha();
        pen.unbind();
        if (picture != null && transition.alpha() > 0 && commands != null
                && commands.drawn(SystemClock.uptimeMillis())) {
            armQuietTime();
            postOnAnimation(frame);
        }
    }

    private Controls progress(Picture picture) {
        if (picture == null) return null;
        return !transition.leaving() && times != null
                && MusicProgressFade.same(picture.track, times.track) ? controls : picture.progress;
    }

    private void drawBackdrop(Canvas canvas) {
        if (coveredByOpaqueCard) return;
        Picture picture = shownBackdrop;
        if (picture == null) return;
        AndroidMusicPen pen = pen(canvas);
        Box screen = layout().screen();
        float reveal = backdropReveal();
        if (beforeBackdrop != null && !beforeBackdrop.landscape) {
            drawBackdropLayer(canvas, pen, screen, beforeBackdrop,
                    transition.alpha() * outgoingAlpha(backdropReveal(), transition.alpha()));
        }
        if (!picture.landscape) {
            drawBackdropLayer(canvas, pen, screen, picture, reveal * transition.alpha());
        }
        pen.unbind();
    }

    private void drawBackdropLayer(Canvas canvas, AndroidMusicPen pen, Box screen,
            Picture picture, float alpha) {
        // Composite the complete backdrop, including its local shade, as one image.
        // Fading each primitive separately would darken overlapping identical backdrops.
        int layer = alpha < 1 ? canvas.saveLayerAlpha(screen.left(), screen.top(), screen.right(),
                screen.bottom(), Math.round(alpha * 255)) : -1;
        // Even a failed blur is a complete dark scene, hiding what it replaces gradually.
        pen.fill(screen, getResources().getColor(R.color.card_scene, null), 0);
        MusicScreenDrawing.drawBackdrop(pen, screen, picture.blur, 1);
        pen.fill(screen, BACKDROP_VEIL, 0);
        if (layer >= 0) canvas.restoreToCount(layer);
    }

    private AndroidMusicPen pen(Canvas canvas) {
        if (drawing == null) drawing = new AndroidMusicPen(getResources(), canvas);
        else drawing.bind(canvas);
        return drawing;
    }

    private Layout layout() {
        float density = getResources().getDisplayMetrics().scaledDensity;
        if (layout == null || layout.screen().width() != getWidth()
                || layout.screen().height() != getHeight() || layoutDensity != density) {
            layout = MusicScreenDrawing.layout(getWidth(), getHeight(), density);
            layoutDensity = density;
        }
        return layout;
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        refresh();
    }

    @Override public void onVisibilityAggregated(boolean shown) {
        super.onVisibilityAggregated(shown);
        long now = SystemClock.uptimeMillis();
        if (shown && framesPaused) {
            long hidden = Math.max(0, now - pausedAt);
            if (commands != null && !coveredByOpaqueCard) commands.returned(now);
            transition.delay(hidden);
            if (times != null) times.delay(hidden);
            Picture picture = transition.shown();
            if (picture != null && picture.times != times) picture.times.delay(hidden);
            artworkBegan += hidden;
            backdropBegan += hidden;
            if (coverTurn != null) coverTurn.delay(hidden);
            framesPaused = false;
        } else if (!shown && !framesPaused) {
            frame();
            if (commands != null) commands.hidden(now, ValueAnimator.areAnimatorsEnabled());
            pausedAt = now;
            framesPaused = true;
        }
        visible = shown;
        if (shown) { armQuietTime(); tick(); frame(); }
        else {
            removeCallbacks(tick); removeCallbacks(frame); removeCallbacks(quiet);
            if (drawing != null && (coverTurn == null || !coverTurn.moving(presentationTime(),
                    ValueAnimator.areAnimatorsEnabled()))) drawing.clearCover();
        }
    }

    @Override protected void onDetachedFromWindow() {
        beforeArtwork = null;
        olderArtwork = null;
        beforeBackdrop = null;
        shownBackdrop = null;
        departingArtwork = null;
        scenePicture = null;
        sceneBefore = null;
        transition.clear();
        coverWithdrawal = false;
        if (coverTurn != null) coverTurn.clear();
        if (drawing != null) drawing.clearCover();
        removeCallbacks(preparationTimeout);
        removeCallbacks(tick);
        removeCallbacks(frame);
        removeCallbacks(quiet);
        super.onDetachedFromWindow();
    }
}
