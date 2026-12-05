package tv.mooncast.receiver.card;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import tv.mooncast.receiver.R;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.hud.FocusHalo;
import tv.mooncast.receiver.hud.HaloPulse;
import tv.mooncast.receiver.media.SoundFace;
import tv.mooncast.receiver.music.CardMarks;
import tv.mooncast.receiver.music.CardRemote;
import tv.mooncast.receiver.music.MusicFace;
import tv.mooncast.receiver.music.MusicBubbleGlassRecipe;
import tv.mooncast.receiver.music.MusicGlassRecipe;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.music.TrackTime;
import tv.mooncast.receiver.volume.VolumeColumn;
import tv.mooncast.receiver.volume.VolumeFace;
import tv.mooncast.receiver.volume.VolumeShown;

/**
 * The card of the music (res/layout/music_card.xml), in the glass of the cards: what
 * {@link MusicFace} says of the track that plays, read from {@link NowPlaying}. The same
 * card is the window the service lays over other apps once the viewer leaves the music
 * screen, and the middle of a sound-by-address screen as a view. The music screen draws
 * its own composition ({@link MusicScreenView}) from the same face and state words.
 *
 * <p>While it follows the music and is in a window, it moves the position of the track on
 * every half second, as the screen of the music always did, and keeps the device awake
 * while sound arrives: a television that sleeps by its own rules while the sender is
 * paused finds the card again when it wakes. Nothing in it takes the focus.
 *
 * <p>Laid over the other apps, it also shows the volume its sender sets, as
 * {@link CardVolume} says, for as long as {@link VolumeFace} is told a level; and, while it
 * holds the remote, the mark of the stop that has it ({@link #mark}): a mark drawn, as the
 * HUD of a video draws its focus, with no view of it taking the focus of Android.
 */
public final class MusicCard extends LinearLayout implements VolumeFace {
    private static final long TICK_MS = 500;
    private static final float THE_WHOLE = 1f;
    /** The halo of a mark, lit and still: the card is no tile that breathes. */
    private static final float STILL = HaloPulse.light(0, 0);

    private final Runnable tick = this::tick;
    private final CardGlassDrawable glass;
    private final Rect shadow;
    private final int padding;
    private View cover;
    private ImageView noteView;
    private ImageView artworkView;
    private TextView originView;
    private TextView titleView;
    private TextView artistView;
    private TextView albumView;
    private View progressBlock;
    private CardProgress progressView;
    private TextView positionView;
    private TextView durationView;
    private TextView stateView;
    private ImageView signView;
    /** Holds the small thin ring of a sound that waits, in the round; gone otherwise. */
    private ImageView waitView;
    /** That ring, made the first time a sound waits. */
    private ThinRingDrawable ring;
    private View volumeLine;
    private View round;
    /** The stop of the remote marked on the card, or null; see {@link #mark}. */
    private CardRemote.Stop marked;
    /** Where the marks go, and how they are drawn: made the first time one is. */
    private CardMarks marks;
    private FocusHalo halo;
    /** What the round of the card says of the music, when no volume is shown. */
    private MusicFace.Sign musicSign = MusicFace.Sign.PAUSE;
    private VolumeColumn volume = VolumeColumn.of(null);
    private NowPlaying<Bitmap> music;
    private BooleanSupplier playing;
    private boolean withAlbum;
    /** The words that name this device, in "Son coupé sur la TV". */
    private String device = "";
    private MusicCardArtwork coverDrawing;
    /** Only a card over another app uses a translucent dark window. */
    private MusicCardGlassDrawable bubbleGlass;
    private MusicBubbleLayout bubbleLayout;
    private MusicCardRows rows;

    public MusicCard(Context context) {
        this(context, null);
    }

    public MusicCard(Context context, AttributeSet attributes) {
        super(context, attributes);
        setFocusable(false);
        Resources resources = context.getResources();
        glass = new CardGlassDrawable(resources,
                resources.getDimension(R.dimen.card_audio_corner));
        shadow = glass.margins();
        padding = resources.getDimensionPixelSize(R.dimen.card_audio_padding);
    }

    /**
     * The width of the view of a card whose glass is {@code cardWidth} wide: its shadow
     * takes room on both sides.
     */
    public int widthFor(int cardWidth) {
        return cardWidth + shadow.left + shadow.right;
    }

    /** The room the shadow takes around the glass, on each side. */
    public Rect shadow() {
        return new Rect(shadow);
    }

    /**
     * Dresses the card for a window that is its glass ({@link CardWindow}): the window draws
     * the glass, and the shadow is drawn under it, so that the card is its padding alone.
     * Laid as a view, in the screen of a sound, it keeps its own glass and the room of its
     * shadow.
     */
    public void dressForWindow() {
        setBackground(null);
        setPadding(padding, padding, padding, padding);
    }

    /** Keeps the card's layout while Android shows the other app through its dark glass. */
    public MusicCardGlassDrawable dressForBubble() {
        dressForWindow();
        dressBubbleLayout();
        titleView.setTypeface(CardFont.LOGO.typeface(getResources()));
        bubbleTextSize(originView, R.dimen.card_origin_size);
        bubbleTextSize(artistView, R.dimen.card_artist_size);
        bubbleTextSize(positionView, R.dimen.card_times_size);
        bubbleTextSize(durationView, R.dimen.card_times_size);
        positionView.setTypeface(CardFont.TITLE.typeface(getResources()));
        durationView.setTypeface(CardFont.TITLE.typeface(getResources()));
        for (TextView text : new TextView[] {originView, artistView, albumView, positionView,
                durationView, stateView}) text.setTextColor(MusicScreenDrawing.SECONDARY);
        for (TextView text : new TextView[] {titleView, positionView, durationView}) {
            text.setTextColor(MusicScreenDrawing.TEXT);
        }
        for (TextView text : new TextView[] {originView, titleView, artistView, albumView,
                positionView, durationView, stateView}) {
            float size = text.getTextSize();
            text.setShadowLayer(size * .04f, 0, size * .02f, 0x26000000);
        }
        Drawable airplay = getResources().getDrawable(R.drawable.music_airplay, null).mutate();
        airplay.setTint(MusicScreenDrawing.TEXT);
        int icon = Math.round(originView.getTextSize());
        airplay.setBounds(0, 0, icon, Math.round(icon * 37.7f / 48));
        originView.setCompoundDrawablePadding(Math.round(
                5 * getResources().getDisplayMetrics().density));
        originView.setCompoundDrawablesRelative(airplay, null, null, null);
        GradientDrawable button = new GradientDrawable();
        button.setShape(GradientDrawable.OVAL);
        button.setColor(0x3AFFFFFF);
        round.setBackground(button);
        signView.setImageTintList(ColorStateList.valueOf(MusicScreenDrawing.TEXT));
        GradientDrawable unknown = new GradientDrawable();
        unknown.setColors(new int[] {0x33202020, 0x55202020});
        unknown.setCornerRadius(getResources().getDimension(R.dimen.card_artwork_corner));
        cover.setBackground(unknown);
        noteView.setImageTintList(ColorStateList.valueOf(MusicScreenDrawing.TEXT));
        progressView.colours(MusicBubbleGlassRecipe.PROGRESS, MusicBubbleGlassRecipe.TRACK,
                MusicBubbleGlassRecipe.THUMB);
        bubbleGlass = new MusicCardGlassDrawable(getResources());
        return bubbleGlass;
    }

    private void bubbleTextSize(TextView text, int dimension) {
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(dimension) * MusicBubbleLayout.TEXT_SCALE);
    }

    private void dressBubbleLayout() {
        // The times and rail extend beyond the words column. Its own clipChildren flag
        // controls its descendants; this parent's flag controls the column's RenderNode.
        setClipChildren(false);
        bubbleLayout = MusicBubbleLayout.at(getResources().getDimension(R.dimen.card_audio_width));
        stateView.setMinLines(1);
        setPadding(Math.round(bubbleLayout.paddingStart), 0,
                Math.round(bubbleLayout.paddingEnd), 0);
        size(cover, bubbleLayout.cover);
        size(round, bubbleLayout.round);
        size(signView, bubbleLayout.sign);
        size(waitView, bubbleLayout.ring);
        MarginLayoutParams button = (MarginLayoutParams) round.getLayoutParams();
        button.setMarginStart(Math.round(bubbleLayout.roundGap));
        button.topMargin = -Math.round(bubbleLayout.roundRise);
        round.setLayoutParams(button);
        MarginLayoutParams volume = (MarginLayoutParams) volumeLine.getLayoutParams();
        volume.topMargin = button.topMargin;
        volumeLine.setLayoutParams(volume);
        LinearLayout column = (LinearLayout) progressBlock.getParent();
        column.setClipChildren(false);
        MarginLayoutParams words = (MarginLayoutParams) column.getLayoutParams();
        words.setMarginStart(Math.round(bubbleLayout.coverGap));
        column.setLayoutParams(words);
        LinearLayout progress = (LinearLayout) progressBlock;
        progress.setClipChildren(false);
        MarginLayoutParams block = (MarginLayoutParams) progress.getLayoutParams();
        block.setMarginEnd(-Math.round(bubbleLayout.progressExtension));
        progress.setLayoutParams(block);
        MarginLayoutParams bar = (MarginLayoutParams) progressView.getLayoutParams();
        bar.setMarginStart(Math.round(bubbleLayout.progressStartMargin()));
        bar.setMarginEnd(Math.round(bubbleLayout.progressEndMargin()));
        progressView.setLayoutParams(bar);
        progressView.dimensions(bubbleLayout.barHeight, bubbleLayout.dot);
    }

    private static void size(View view, float side) {
        android.view.ViewGroup.LayoutParams size = view.getLayoutParams();
        size.width = size.height = Math.round(side);
        view.setLayoutParams(size);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        if (bubbleLayout == null) { super.onMeasure(widthSpec, heightSpec); return; }
        // Settle the new rows and button margin before calculating their padding.
        setPadding(getPaddingLeft(), 0, getPaddingRight(), 0);
        super.onMeasure(widthSpec, heightSpec);
        MarginLayoutParams state = (MarginLayoutParams) stateView.getLayoutParams();
        int extra = stateView.getVisibility() != GONE && progressBlock.getVisibility() != GONE
                ? stateView.getMeasuredHeight() + state.topMargin + state.bottomMargin : 0;
        int rise = Math.round(bubbleLayout.roundRise(extra));
        MarginLayoutParams button = (MarginLayoutParams) round.getLayoutParams();
        MarginLayoutParams volume = (MarginLayoutParams) volumeLine.getLayoutParams();
        if (button.topMargin != -rise || volume.topMargin != -rise) {
            button.topMargin = volume.topMargin = -rise;
            super.onMeasure(widthSpec, heightSpec);
        }
        int vertical = Math.round(bubbleLayout.verticalPadding(getMeasuredHeight()));
        setPadding(getPaddingLeft(), vertical, getPaddingRight(), vertical);
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override protected void onFinishInflate() {
        super.onFinishInflate();
        Resources resources = getResources();
        setBackground(glass);
        setPadding(shadow.left + padding, shadow.top + padding, shadow.right + padding,
                shadow.bottom + padding);
        cover = findViewById(R.id.music_cover);
        noteView = findViewById(R.id.music_note);
        artworkView = findViewById(R.id.music_artwork);
        originView = findViewById(R.id.music_origin);
        titleView = findViewById(R.id.music_title);
        artistView = findViewById(R.id.music_artist);
        albumView = findViewById(R.id.music_album);
        progressBlock = findViewById(R.id.music_progress_block);
        progressView = findViewById(R.id.music_progress);
        positionView = findViewById(R.id.music_position);
        durationView = findViewById(R.id.music_duration);
        stateView = findViewById(R.id.music_state);
        signView = findViewById(R.id.music_sign);
        waitView = findViewById(R.id.music_wait);
        volumeLine = findViewById(R.id.music_volume);
        // The line stands in the padding after the round and takes no room in the row.
        MarginLayoutParams line = (MarginLayoutParams) volumeLine.getLayoutParams();
        line.setMarginEnd(-(line.width + line.getMarginStart()));

        float coverCorner = resources.getDimension(R.dimen.card_artwork_corner);
        cover.setBackground(emptyCover(resources, coverCorner));
        cover.setOutlineProvider(rounded(coverCorner));
        cover.setClipToOutline(true);
        round = findViewById(R.id.music_round);
        GradientDrawable roundGround = new GradientDrawable();
        roundGround.setShape(GradientDrawable.OVAL);
        roundGround.setColor(resources.getColor(R.color.card_round, null));
        round.setBackground(roundGround);

        write(originView, CardFont.TEXT, R.dimen.card_origin_tracking);
        write(titleView, CardFont.MEDIUM, R.dimen.card_track_tracking);
        write(artistView, CardFont.TEXT, 0);
        write(albumView, CardFont.TEXT, 0);
        write(positionView, CardFont.TEXT, 0);
        write(durationView, CardFont.TEXT, 0);
        write(stateView, CardFont.TEXT, 0);
        positionView.setFontFeatureSettings(CardFont.FIGURES_OF_ONE_WIDTH);
        durationView.setFontFeatureSettings(CardFont.FIGURES_OF_ONE_WIDTH);
    }

    /**
     * Shows the music from now on, with its album or without, and asks {@code soundArrives}
     * whether sound arrives each time it moves the position on. {@code device} names this
     * device where the card says the sound is off on it, or back on.
     */
    public void follow(NowPlaying<Bitmap> music, BooleanSupplier soundArrives, boolean album,
            String device) {
        this.music = music;
        this.playing = soundArrives;
        this.device = device;
        if (bubbleLayout != null && rows != null) stateView.setMinLines(rows.keepState(
                state -> stateText(getResources(), state, device), bubbleLayout.textWidth(),
                stateView.getPaint()::measureText));
        withAlbum = album;
        refresh();
        if (isAttachedToWindow()) tick();
    }

    /** Shows the music no longer: the card stops moving and lets the device sleep. */
    public void stopFollowing() {
        removeCallbacks(tick);
        if (coverDrawing != null) coverDrawing.stop();
        music = null;
        playing = null;
        setKeepScreenOn(false);
    }

    /** A laid card and its separate shadow change size together when rows come or go. */
    public void resizeWith(Consumer<Runnable> resize) { rows = new MusicCardRows(resize); }

    /** Says again what the music is: the track, its cover, the sender, the silence. */
    public void refresh() {
        if (music == null || rows != null && rows.waiting()) return;
        boolean arrives = playing.getAsBoolean();
        MusicFace face = MusicFace.of(music.track(), music.senderName(), arrives,
                music.silenced(), music.restored(), music.positionMs(), music.durationMs(),
                marked, !music.takesPlayPause());
        boolean times = face.progress && music.timesShown();
        boolean expected = music.timesExpected() && !face.unknown;
        Resources resources = getResources();
        String state = stateText(resources, face.state, device);
        if (rows != null && rows.changed(!face.artist.isEmpty(), withAlbum && !face.album.isEmpty(),
                times || expected, stateRow(state))) {
            rows.resize(this::refresh);
            return;
        }
        originView.setText(face.sender.isEmpty()
                ? resources.getString(R.string.music_card_origin_unnamed)
                : resources.getString(R.string.music_card_origin, face.sender));
        titleView.setText(face.title.isEmpty()
                ? resources.getString(R.string.music_card_untitled) : face.title);
        show(artistView, face.artist);
        show(albumView, withAlbum ? face.album : "");
        show(stateView, state);
        // Pause changes the words, not the window's height or its separate shadow.
        if (bubbleLayout != null && face.state == MusicFace.State.NONE)
            stateView.setVisibility(INVISIBLE);
        waitFor(false);
        musicSign = face.sign;
        showSign();
        showCover(music.artwork(), face.unknown, music.artworkWaiting());
        progressBlock.setVisibility(times ? VISIBLE
                : expected ? INVISIBLE : GONE);
        if (times) {
            long duration = music.durationMs();
            long position = music.barAim().shownPositionMs();
            progressView.setShare(duration > 0 ? (float) position / duration : 0);
            positionView.setText(TrackTime.format(position));
            durationView.setText(TrackTime.format(duration));
        }
    }

    /**
     * Shows a sound handed over by its address instead of the music (states 30 to 32): what
     * {@link SoundFace} says, a note for its cover, the name of {@code sender}; whoever lays
     * the card keeps the device awake as {@link SoundFace#keepsAwake} says. The line under
     * the title stands where the artist of a track does, as in the design; the small thin
     * ring takes the place of the sign while the sound waits.
     */
    public void showSound(SoundFace face, String sender) {
        if (rows != null && rows.waiting()) {
            rows.latest(() -> showSound(face, sender));
            return;
        }
        if (rows != null && rows.changed(true, false, face.progress, null)) {
            rows.resize(() -> showSound(face, sender));
            return;
        }
        stopFollowing();
        Resources resources = getResources();
        originView.setText(sender.isEmpty()
                ? resources.getString(R.string.music_card_origin_unnamed)
                : resources.getString(R.string.music_card_origin, sender));
        titleView.setText(face.title.isEmpty()
                ? resources.getString(R.string.music_card_untitled) : face.title);
        show(artistView, resources.getString(face.line.words));
        show(albumView, "");
        show(stateView, "");
        waitFor(face.sign == SoundFace.Sign.WAIT);
        if (face.sign != SoundFace.Sign.WAIT) {
            musicSign = face.sign == SoundFace.Sign.PLAY ? MusicFace.Sign.PLAY
                    : MusicFace.Sign.PAUSE;
            showSign();
        }
        showCover(null, false);
        progressBlock.setVisibility(face.progress ? VISIBLE : GONE);
        if (face.progress) {
            progressView.setShare(face.share);
            positionView.setText(face.played);
            durationView.setText(face.length);
        }
    }

    /**
     * The row the state {@code words} lay ({@link MusicCardRows}): the lines the bubble keeps
     * for them while they fit there, else the words, which take more lines.
     */
    private String stateRow(String words) {
        if (bubbleLayout == null) return words.isEmpty() ? null : MusicCardRows.ONE_LINE;
        return rows.stateRow(words);
    }

    /** A cover, a note for a known track, or a question when its sound is not identified. */
    private void showCover(Bitmap artwork, boolean unknown) {
        showCover(artwork, unknown, false);
    }

    private void showCover(Bitmap artwork, boolean unknown, boolean waiting) {
        if (coverDrawing == null) coverDrawing = new MusicCardArtwork(artworkView, noteView);
        coverDrawing.show(artwork, unknown, waiting);
    }

    /** Shows the small thin ring in the round in place of the sign, or the sign again. */
    private void waitFor(boolean waiting) {
        if (waiting && ring == null) {
            ring = ThinRingDrawable.small(getResources());
            if (bubbleGlass != null) ring.setColorFilter(new PorterDuffColorFilter(
                    MusicScreenDrawing.TEXT, PorterDuff.Mode.SRC_IN));
            waitView.setImageDrawable(ring);
        }
        if (ring != null) {
            if (waiting) ring.start(); else ring.stop();
        }
        waitView.setVisibility(waiting ? VISIBLE : GONE);
        signView.setVisibility(waiting ? GONE : VISIBLE);
    }

    /**
     * The level its sender set, or null: the line beside the round rises as that of the
     * screens, hidden but still in its place with no step, and gone with no level.
     */
    @Override public void onVolume(VolumeShown shown) {
        volume = VolumeColumn.of(shown);
        volumeLine.getBackground().setLevel(volume.level);
        volumeLine.setVisibility(!volume.shown ? GONE : volume.line ? VISIBLE : INVISIBLE);
        showSign();
    }

    private void showSign() {
        signView.setImageResource(signOf(CardVolume.sign(musicSign, volume)));
    }

    /**
     * Marks the stop of the remote {@code at}, the card holding the remote ({@link CardRemote}),
     * or no stop for null: a light rim on the edge of the card, or a rim and the halo of a
     * control of the reference layout around the bar or the round ({@link CardMarks}).
     */
    public void mark(CardRemote.Stop at) {
        if (at == marked) return;
        marked = at;
        // The line of state says what Back and OK do while the card holds the remote.
        refresh();
        if (at != null && marks == null) {
            Resources resources = getResources();
            marks = new CardMarks(bubbleGlass == null
                    ? resources.getDimension(R.dimen.card_audio_corner) : bubbleGlass.corner(),
                    Math.max(CardMarks.BAR_ROOM_DP * resources.getDisplayMetrics().density,
                            bubbleLayout == null ? 0 : bubbleLayout.dot / 2),
                    resources.getDimension(R.dimen.focus_halo_corner));
            halo = bubbleGlass == null ? new FocusHalo(resources)
                    : new FocusHalo(resources, MusicGlassRecipe.HALO, MusicGlassRecipe.HALO_RIM);
        }
        invalidate();
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        CardMarks.Box mark = marked == null ? null : marks.of(marked,
                new CardMarks.Box(0, 0, getWidth(), getHeight(), 0),
                progressBlock.getVisibility() != GONE ? boxOf(progressView) : null,
                boxOf((View) progressBlock.getParent()), boxOf(round));
        if (mark != null && mark.halo) drawMark(canvas, mark, true);
        super.dispatchDraw(canvas);
        if (mark != null) drawMark(canvas, mark, false);
    }

    /** The box of {@code view}, which the card holds, in the coordinates of the card. */
    private CardMarks.Box boxOf(View view) {
        Rect box = new Rect(0, 0, view.getWidth(), view.getHeight());
        offsetDescendantRectToMyCoords(view, box);
        return new CardMarks.Box(box.left, box.top, box.right, box.bottom, 0);
    }

    /** The halo of a mark, under what the card holds, or its rim, over it. */
    private void drawMark(Canvas canvas, CardMarks.Box mark, boolean behind) {
        int saved = canvas.save();
        canvas.translate(mark.left, mark.top);
        if (behind) {
            halo.behind(canvas, mark.width(), mark.height(), mark.radius, STILL, 1);
        } else {
            halo.rim(canvas, mark.width(), mark.height(), mark.radius, STILL, 1);
        }
        canvas.restoreToCount(saved);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (music != null) tick();
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        if (coverDrawing != null) coverDrawing.stop();
        super.onDetachedFromWindow();
    }

    /** Moves the position on, says the music again, and keeps the device awake while sound arrives. */
    private void tick() {
        removeCallbacks(tick);
        if (music == null) return;
        boolean arrives = playing.getAsBoolean();
        music.tick(System.nanoTime(), arrives);
        refresh();
        setKeepScreenOn(arrives);
        postDelayed(tick, TICK_MS);
    }

    public static String stateText(Resources resources, MusicFace.State state, String device) {
        switch (state) {
            case STREAMING: return resources.getString(R.string.music_card_streaming);
            case PAUSED: return resources.getString(R.string.music_card_paused);
            case SILENCED: return resources.getString(R.string.music_card_silenced, device);
            case RESTORED: return resources.getString(R.string.music_card_restored, device);
            case HELD_FRAME: return resources.getString(R.string.music_card_held_frame);
            case HELD: return resources.getString(R.string.music_card_held);
            case HELD_SILENCED: return resources.getString(R.string.music_card_held_silenced);
            default: return "";
        }
    }

    private int signOf(MusicFace.Sign sign) {
        switch (sign) {
            case PLAY: return R.drawable.card_play;
            case MUTE: return R.drawable.card_mute;
            case VOLUME: return R.drawable.card_volume;
            default: return bubbleGlass == null ? R.drawable.card_pause : R.drawable.music_pause;
        }
    }

    private void write(TextView view, CardFont font, int tracking) {
        view.setTypeface(font.typeface(getResources()));
        if (tracking != 0) view.setLetterSpacing(getResources().getFloat(tracking));
    }

    private static void show(TextView view, String text) {
        view.setText(text);
        view.setVisibility(text.isEmpty() ? GONE : VISIBLE);
    }

    /**
     * Where there is no cover: dark blue, with a pale gleam whose
     * middle is 30 % from the left and 25 % from the top, faded to nothing three quarters
     * of the way from there to the farthest corner.
     */
    private static LayerDrawable emptyCover(Resources resources, float corner) {
        GradientDrawable ground = new GradientDrawable();
        ground.setColor(resources.getColor(R.color.card_artwork_empty, null));
        ground.setCornerRadius(corner);
        float x = resources.getFraction(R.fraction.card_artwork_gleam_x, 1, 1);
        float y = resources.getFraction(R.fraction.card_artwork_gleam_y, 1, 1);
        float end = resources.getFraction(R.fraction.card_artwork_gleam_end, 1, 1);
        float side = resources.getDimension(R.dimen.card_artwork_size);
        float farthest = (float) Math.hypot(THE_WHOLE - x, THE_WHOLE - y) * side;
        GradientDrawable gleam = new GradientDrawable();
        gleam.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        gleam.setColors(new int[] {resources.getColor(R.color.card_artwork_gleam, null), 0});
        gleam.setGradientCenter(x, y);
        gleam.setGradientRadius(farthest * end);
        gleam.setCornerRadius(corner);
        return new LayerDrawable(new android.graphics.drawable.Drawable[] {ground, gleam});
    }

    private static ViewOutlineProvider rounded(float corner) {
        return new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), corner);
            }
        };
    }
}
