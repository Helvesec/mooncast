package tv.mooncast.receiver.card;

import android.animation.Animator;
import android.app.Activity;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import java.lang.reflect.Method;
import tv.mooncast.receiver.LogcatLog;
import tv.mooncast.receiver.R;

/**
 * A card as a window of its own, just as large as its glass, which is the background of the
 * window ({@link CardGlass.Form#WINDOW}): where Android blurs behind windows, it blurs what is
 * under the card within its rounded box, as far as the window is faded in, and the glass takes
 * the fill of the design; elsewhere the fill that reads without a blur (the design rule
 * 10). The radius of the blur is given by the theme of the window (CardWindowTheme, in
 * res/values-v31). Under the glass, its shadow is drawn apart ({@link CardShade}): in the
 * layout of the screen that holds the card, or in a second window for a card the service lays
 * over the other apps. How both are laid is said by {@link CardLayers}.
 * A music overlay uses its own translucent surface: system blur where available,
 * a smoked fill otherwise. The surface follows changes without replacing the window.
 *
 * <p>The card comes and goes as every card does ({@link CardMotion}): the window itself fades
 * and moves, and its shadow with it, so that the blur comes and goes with the card. It is
 * laid at nothing and comes in once it has drawn its first frame. A card called back as it
 * goes comes in again from where it is. What it does at each thing asked of it is said by
 * {@link CardLife}; this class does it to its windows.
 *
 * <p>Used from the main thread only.
 */
public final class CardWindow {
    /** How a card looks: what it is laid with. */
    public static final class Look {
        /** The corners of its glass, in pixels, at its own size. */
        public final float corner;
        /** How many times larger than its own size it is drawn. */
        public final float scale;
        /** Whether it has buttons, and takes the keys of its screen. */
        public final boolean takesKeys;
        /** The name of its window, as dumpsys window says it. */
        public final CharSequence title;

        public Look(float corner, float scale, boolean takesKeys, CharSequence title) {
            this.corner = corner;
            this.scale = scale;
            this.takesKeys = takesKeys;
            this.title = title;
        }
    }

    private final CardLayers.Host host;
    private final Activity activity;
    private final Resources resources;
    private final WindowManager windows;
    private final Look look;
    private final CardDialog dialog;
    private final Window window;
    private final CardHolder holder;
    private final CardSizeChange sizeChange;
    private final CardPreparedEntry preparedEntry;
    private final BubblePlace bubblePlace;
    private float cornerLeft, cornerBottom;
    private int bubbleHeight;
    private final CardShade shade;
    private final CardMotion motion;
    private final CardMotion.Moved moved = this::frame;
    private final ViewTreeObserver.OnPreDrawListener placeShade = () -> {
        placeShade();
        noteRest();
        return true;
    };
    /** What the card says in the log of where its window rests, and its look once it held. */
    private final CardRestNote restNote = new CardRestNote();
    private final Runnable lookAtRest = this::noteRest;
    private final CardWindowSurface surface;
    /** Where the card is, and what its windows are to do at each thing asked of it. */
    private final CardLife life = new CardLife();
    private Animator moving;
    private boolean softDeparture;
    /** What runs once the card was taken away and its windows removed. */
    private Runnable afterRemoval;
    private Runnable back;
    private CardMotion.Moved alongside;
    /** How whole the card was last drawn, and how many pixels under its place. */
    private float alpha;
    private int down;
    /** Where the window of the glass rests, as its y. */
    private int restY;
    /** What a card in a screen keeps free above and below it when it must. */
    private int roomAbove;
    private int roomBelow;
    /** The window of the shadow of a card over the other apps; null otherwise. */
    private WindowManager.LayoutParams shadePlace;
    /**
     * Whether that window was added, and is to be removed: Android says it is attached only
     * once it has drawn, and a card taken away before that left its shadow on screen for
     * good.
     */
    private boolean shadeLaid;

    private CardWindow(CardLayers.Host host, Activity activity, Context context, View content,
            CardShade shade, Look look, Drawable ownGlass) {
        this.host = host;
        this.activity = activity;
        this.resources = context.getResources();
        this.windows = context.getSystemService(WindowManager.class);
        this.look = look;
        this.shade = shade;
        preparedEntry = new CardPreparedEntry(shade);
        this.motion = new CardMotion(resources);
        bubblePlace = host == CardLayers.Host.OVER_APPS
                ? new BubblePlace(new BubblePlace.AndroidMotion(), this::bubbleFrame) : null;
        dialog = new CardDialog(context, ownGlass == null
                ? R.style.CardWindowTheme : R.style.CardWindowBase, activity,
                () -> { if (back != null) back.run(); });
        window = dialog.getWindow();
        if (host == CardLayers.Host.OVER_APPS) {
            window.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
        }
        window.addFlags(CardLayers.glassFlags(host, look.takesKeys));
        holder = new CardHolder(context, look.scale);
        sizeChange = new CardSizeChange(holder, new CardSizeChange.AndroidMotion());
        holder.addView(content);
        holder.seen = this::seen;
        holder.resized = this::resizeWindow;
        dialog.setContentView(holder);
        surface = new CardWindowSurface(resources, windows, window, look.corner,
                look.scale, ownGlass);
        WindowManager.LayoutParams place = window.getAttributes();
        place.gravity = CardLayers.gravity(host);
        place.height = WindowManager.LayoutParams.WRAP_CONTENT;
        place.windowAnimations = 0;
        place.alpha = 0;
        place.setTitle(look.title);
        playNoMoveOfItsOwn(place);
        window.setAttributes(place);
        shade.shape(look.corner, look.scale, host == CardLayers.Host.OVER_APPS
                ? CardLayers.shadeGain(CardLayers.SHADE_WINDOW_ALPHA) : 1);
        holder.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop,
                oldRight, oldBottom) -> placed());
        if (host == CardLayers.Host.ACTIVITY) {
            shade.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop,
                    oldRight, oldBottom) -> placed());
        }
    }

    /**
     * A card laid over the window of {@code activity}, which draws its shadow in
     * {@code shade}, a view of its layout as large as the screen.
     */
    public static CardWindow inActivity(Activity activity, View content, CardShade shade,
            Look look) {
        return new CardWindow(CardLayers.Host.ACTIVITY, activity, activity, content, shade,
                look, null);
    }

    /** A card the service lays over the other apps; it draws its shadow in a window of its own. */
    public static CardWindow overApps(Context context, View content, Look look) {
        return overApps(context, content, look, null);
    }

    /** Custom glass keeps its background and lifetime in the same translucent window. */
    public static CardWindow overApps(Context context, View content, Look look,
            Drawable glass) {
        if (look.takesKeys) throw new IllegalArgumentException("a card over the apps takes no keys");
        return new CardWindow(CardLayers.Host.OVER_APPS, null, context, content,
                new CardShade(context), look, glass);
    }

    /**
     * Lays the card in the middle of its screen, its glass {@code glassWidth} wide at its own
     * size. Where it is too high for that, it keeps {@code above} pixels free at the top, and
     * is never higher than the screen less {@code above} and {@code below}: what does not fit
     * scrolls in its glass. Again when a telephone turned.
     */
    public void placeInMiddle(int glassWidth, int above, int below) {
        roomAbove = above;
        roomBelow = below;
        setWidth(glassWidth);
        placed();
    }

    /**
     * Lays the card of a screen {@code x} pixels right of the middle, left of it below 0; its
     * shadow follows as the card is drawn. The card keeps its place from the top.
     */
    public void moveAcross(int x) {
        WindowManager.LayoutParams place = window.getAttributes();
        if (place.x == x) return;
        place.x = x;
        window.setAttributes(place);
    }

    /**
     * Lays the card from the bottom left corner of the screen, its glass {@code glassWidth}
     * wide, {@code leftShare} of the width from the left, {@code bottomShare} of the height
     * from the bottom.
     */
    public void placeFromCorner(int glassWidth, float leftShare, float bottomShare) {
        cornerLeft = leftShare;
        cornerBottom = bottomShare;
        setWidth(glassWidth);
        placeBubble(window.getAttributes().width, holder.height());
    }

    /** A validated top-left area for the overlay; null restores its ordinary bottom corner. */
    public void preferRegion(BubbleRegion region) {
        if (bubblePlace == null) throw new IllegalStateException("not an overlay card");
        bubblePlace.region(region);
        placeBubble(window.getAttributes().width, holder.height());
    }

    private void placeBubble(int width, int height) {
        if (bubblePlace == null) return;
        DisplayMetrics screen = resources.getDisplayMetrics();
        bubbleHeight = Math.max(0, height);
        bubblePlace.place(screen.widthPixels, screen.heightPixels, width, bubbleHeight,
                CardFit.windowOffset(screen.widthPixels, cornerLeft, 0),
                CardFit.windowOffset(screen.heightPixels, cornerBottom, 0),
                life.state() != CardLife.State.NEW);
    }

    private void bubbleFrame(int left, int top) {
        WindowManager.LayoutParams place = window.getAttributes();
        place.x = left;
        restY = resources.getDisplayMetrics().heightPixels - top - bubbleHeight;
        frame(alpha, down);
        placeShade();
    }

    /** Draws the card {@code scale} times its own size from now on. */
    public void scaleTo(float scale) {
        if (scale == holder.scale) return;
        int width = Math.round(window.getAttributes().width / holder.scale);
        holder.scale = scale;
        surface.scale(scale);
        shade.shape(look.corner, scale, host == CardLayers.Host.OVER_APPS
                ? CardLayers.shadeGain(CardLayers.SHADE_WINDOW_ALPHA) : 1);
        setWidth(width);
        holder.requestLayout();
    }

    /** What {@code alongside} moves comes and goes with the card, as the veil of the code. */
    public void setAlongside(CardMotion.Moved alongside) {
        this.alongside = alongside;
    }

    /** Changes transparent content, then animates its glass bounds and centered edges together. */
    public void resizeContent(Runnable change, Runnable ready) {
        sizeChange.replace(change, ready);
    }

    /** Stops a content resize without changing the visible size while this card leaves. */
    public void stopResizing() { sizeChange.cancel(false); }

    /** Retains the current glass bounds while this card steps aside. */
    public void holdSize() { sizeChange.cancel(false); holder.hold(); }

    /** What Back does while the card has the focus. */
    public void setOnBack(Runnable back) {
        this.back = back;
    }

    public CardGlass.Fill fill() {
        return surface.fill();
    }

    /**
     * Lays the card, at nothing, then brings it in once its window has drawn its first frame.
     *
     * @return false when Android refused it: the screen is going, or the permission to
     *         display over other apps was taken back
     */
    public boolean show() {
        if (!life.laysNow()) return !life.closed();
        if (activity != null && (activity.isFinishing() || activity.isDestroyed())) return false;
        frame(0, resources.getDimension(R.dimen.card_enter_rise));
        try {
            if (host == CardLayers.Host.OVER_APPS) layShade();
            dialog.show();
        } catch (RuntimeException refused) {
            Log.w(LogcatLog.TAG, "the card could not be laid", refused);
            close();
            return false;
        }
        life.laid();
        surface.open();
        window.getDecorView().getViewTreeObserver().addOnPreDrawListener(placeShade);
        comeInOnceDrawn();
        return true;
    }

    /** The code slows near transparency before its window disappears. */
    public void softenDeparture() { softDeparture = true; }

    /** Takes the card away: it goes, then its windows are removed, then {@code gone} runs. */
    public void leave(Runnable gone) {
        preparedEntry.cancel();
        afterRemoval = gone;
        take(life.leave());
    }

    /**
     * Takes the card away without removing its windows, under another card of the app;
     * {@link #comeBack} brings it in again.
     */
    public void stepAside() {
        preparedEntry.cancel();
        take(life.stepAside());
    }

    /** Hides the retained window immediately, giving focus back to what is underneath. */
    public void hide() {
        preparedEntry.cancel();
        take(life.hide());
    }

    /**
     * Brings the card in again, from where it is: going, it turns back; hidden, it comes in
     * from nothing; never laid, it is laid.
     */
    public void comeBack() {
        preparedEntry.cancel();
        take(life.comeBack());
    }

    /** Brings the card in from nothing, or shows its hidden window again. */
    public void comeInAnew() {
        preparedEntry.cancel();
        sizeChange.cancel(true);
        take(life.comeInAnew());
    }

    /** Paint and measure a returning home card after its scene has its latest layout. */
    public void comeInPrepared(Runnable prepare, Runnable shown) {
        if (life.closed()) return;
        stopMoving();
        frame(0, resources.getDimension(R.dimen.card_enter_rise));
        preparedEntry.afterLayout(() -> {
            sizeChange.cancel(true);
            prepare.run();
            restY = preparedEntry.measure(holder, window.getAttributes().width,
                    roomAbove, roomBelow);
            frame(0, resources.getDimension(R.dimen.card_enter_rise));
            CardLife.Step step = life.comeInAnew();
            if (step == CardLife.Step.ENTER_ANEW || step == CardLife.Step.ENTER_FROM_HERE)
                comeInOnceDrawn();
            else take(step);
            shown.run();
        });
    }

    /** Removes the card and its windows at once. Called as its screen goes, at the latest. */
    public void close() {
        if (!life.close()) return;
        preparedEntry.cancel();
        stopMoving();
        if (bubblePlace != null) bubblePlace.close();
        sizeChange.cancel(true);
        surface.close();
        window.getDecorView().getViewTreeObserver().removeOnPreDrawListener(placeShade);
        window.getDecorView().removeCallbacks(lookAtRest);
        dialog.dismiss();
        if (shadeLaid) windows.removeViewImmediate(shade);
        shadeLaid = false;
    }

    /** Does what {@link CardLife} says the windows are to do. */
    private void take(CardLife.Step step) {
        switch (step) {
            case LAY:
                show();
                break;
            case SHOW_AGAIN:
                frame(0, resources.getDimension(R.dimen.card_enter_rise));
                dialog.show();
                comeInOnceDrawn();
                break;
            case ENTER_FROM_HERE:
                stopMoving();
                moving = motion.enter(moved, alpha);
                break;
            case ENTER_ANEW:
                stopMoving();
                moving = motion.enter(moved, 0);
                break;
            case GO:
                stopMoving();
                Runnable left = () -> {
                    moving = null;
                    take(life.left());
                };
                moving = softDeparture ? motion.leaveSoftly(moved, alpha, left)
                        : motion.leave(moved, alpha, left);
                break;
            case HIDE:
                stopMoving();
                frame(0, 0);
                dialog.hide();
                sizeChange.cancel(true);
                shade.setMove(0, 0);
                break;
            case REMOVE:
                close();
                Runnable gone = afterRemoval;
                afterRemoval = null;
                if (gone != null) gone.run();
                break;
            default:
                break;
        }
    }

    private void comeInOnceDrawn() {
        preparedEntry.afterFrame(window.getDecorView(), () -> {
            if (!life.comesInOnceDrawn(moving != null)) return;
            moving = motion.enter(moved, alpha);
        });
    }

    private void stopMoving() {
        Animator stopped = moving;
        moving = null;
        if (stopped != null) stopped.cancel();
    }

    /** A frame of a move: the window of the glass and the shadow, {@code below} pixels down. */
    private void frame(float alpha, float below) {
        this.alpha = alpha;
        down = Math.round(below);
        WindowManager.LayoutParams place = window.getAttributes();
        place.alpha = alpha;
        place.y = CardLayers.windowY(host, restY, below);
        window.setAttributes(place);
        shade.setMove(alpha, below);
        if (alongside != null) alongside.frame(alpha, below);
    }

    private void setWidth(int glassWidth) {
        WindowManager.LayoutParams place = window.getAttributes();
        int width = Math.round(glassWidth * holder.scale);
        holder.wantedWidth = width;
        if (holder.pinned() || place.width == width) return;
        place.width = width;
        window.setAttributes(place);
    }

    /** Dimensions and placement are submitted together, using the height of this frame. */
    private void resizeWindow(int width, int height) {
        WindowManager.LayoutParams place = window.getAttributes();
        place.width = width;
        place.height = height;
        if (bubblePlace != null) {
            placeBubble(width, height >= 0 ? height : holder.height());
            return;
        }
        if (host == CardLayers.Host.ACTIVITY && shade.getHeight() > 0) {
            restY = CardLayers.middleY(shade.getHeight(),
                    height >= 0 ? height : holder.height(), roomAbove);
        }
        place.y = CardLayers.windowY(host, restY, down);
        window.setAttributes(place);
    }

    /** The card or its screen was laid out: where it rests, how high it may be, its shadow. */
    private void placed() {
        if (life.closed() || holder.held) return;
        if (host == CardLayers.Host.ACTIVITY) {
            int height = shade.getHeight();
            if (height <= 0) return;
            int tallest = CardFit.tallest(height, roomAbove, roomBelow);
            if (tallest != holder.tallest) {
                holder.tallest = tallest;
                holder.requestLayout();
            }
            int y = CardLayers.middleY(height, holder.height(), roomAbove);
            if (y != restY) {
                restY = y;
                frame(alpha, down);
            }
        }
        if (host == CardLayers.Host.OVER_APPS) placeBubble(holder.getWidth(), holder.getHeight());
        placeShade();
    }

    /** Puts the shadow under the glass, where the glass is now, less its move. */
    private void placeShade() {
        int width = holder.getWidth();
        int height = holder.getHeight();
        if (host == CardLayers.Host.OVER_APPS) {
            width = window.getAttributes().width;
            height = bubbleHeight;
        }
        if (width == 0 || height == 0) return;
        if (host == CardLayers.Host.ACTIVITY) {
            int[] glassAt = new int[2];
            int[] shadeAt = new int[2];
            holder.getLocationOnScreen(glassAt);
            shade.getLocationOnScreen(shadeAt);
            int left = glassAt[0] - shadeAt[0];
            int top = glassAt[1] - shadeAt[1] - down;
            shade.setBox(left, top, left + width, top + height);
            return;
        }
        if (shadePlace == null) return;
        // Over the other apps both windows are laid from the bottom of the screen: their y is
        // that of their bottom edge, and grows upwards.
        int[] room = shade.room();
        int left = window.getAttributes().x;
        int[] box = CardLayers.shadeBox(new int[] {left, restY, left + width, restY + height},
                new int[] {room[0], room[3], room[2], room[1]});
        if (shadePlace.x != box[0] || shadePlace.y != box[1]
                || shadePlace.width != box[2] - box[0] || shadePlace.height != box[3] - box[1]) {
            shadePlace.x = box[0];
            shadePlace.y = box[1];
            shadePlace.width = box[2] - box[0];
            shadePlace.height = box[3] - box[1];
            if (shadeLaid) windows.updateViewLayout(shade, shadePlace);
        }
        shade.setBox(room[0], room[1], room[0] + width, room[1] + height);
    }

    /**
     * Logs where the window of the glass rests, when CardRestNote says it is to be said; looks
     * again once a place waiting to be said has held, should nothing draw the window before.
     */
    private void noteRest() {
        View root = window.getDecorView();
        boolean resting = life.state() == CardLife.State.IN
                && (moving == null || !moving.isRunning()) && down == 0
                && root.getWindowVisibility() == View.VISIBLE;
        int[] at = new int[2];
        root.getLocationOnScreen(at);
        DisplayMetrics screen = resources.getDisplayMetrics();
        String line = restNote.at(look.title, resting, at[0], at[1], root.getWidth(),
                root.getHeight(), screen.widthPixels, screen.heightPixels,
                SystemClock.uptimeMillis());
        if (line != null) Log.i(LogcatLog.TAG, line);
        root.removeCallbacks(lookAtRest);
        if (restNote.waits()) root.postDelayed(lookAtRest, CardRestNote.HOLD_MS);
    }

    private void seen(int visibility) {
        restNote.seen(visibility == View.VISIBLE);
    }

    /** The window of the shadow of a card over the other apps, under the window of its glass. */
    private void layShade() {
        int width = window.getAttributes().width;
        holder.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        placeBubble(width, holder.getMeasuredHeight());
        shadePlace = new WindowManager.LayoutParams(1, 1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, CardLayers.shadeFlags(),
                PixelFormat.TRANSLUCENT);
        shadePlace.gravity = CardLayers.gravity(host);
        shadePlace.alpha = CardLayers.SHADE_WINDOW_ALPHA;
        shadePlace.windowAnimations = 0;
        shadePlace.setTitle(look.title + " shadow");
        int[] room = shade.room();
        int glassHeight = holder.getMeasuredHeight();
        shadePlace.x = window.getAttributes().x - room[0];
        shadePlace.y = restY - room[3];
        shadePlace.width = width + room[0] + room[2];
        shadePlace.height = glassHeight + room[1] + room[3];
        shade.setBox(room[0], room[1], room[0] + width, room[1] + glassHeight);
        playNoMoveOfItsOwn(shadePlace);
        windows.addView(shade, shadePlace);
        shadeLaid = true;
    }

    /**
     * Tells Android to play no move of its own on the window laid with {@code place}, where
     * {@link CardLayers#movedByTheAppAlone} says it can be told. Reached by its name: Android 11
     * does not have it, and the check of the build (bench/api-level.py) refuses a direct call.
     * Not found, Android plays its move, as before.
     */
    private static void playNoMoveOfItsOwn(WindowManager.LayoutParams place) {
        if (!CardLayers.movedByTheAppAlone(Build.VERSION.SDK_INT)) return;
        try {
            Method tell = WindowManager.LayoutParams.class.getMethod("setCanPlayMoveAnimation",
                    boolean.class);
            tell.invoke(place, false);
        } catch (ReflectiveOperationException | RuntimeException absent) {
            Log.w(LogcatLog.TAG, "Android plays its own move on the windows of the card", absent);
        }
    }

}
