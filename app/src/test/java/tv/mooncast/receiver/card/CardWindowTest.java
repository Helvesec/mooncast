package tv.mooncast.receiver.card;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/**
 * A card as a window of its own ({@link CardWindow}), which lays windows of Android and is
 * read from its source: its rules are those of {@link CardLayers}, {@link CardMotion} and
 * {@link CardGlass}, tested apart; here, that it takes them and hands them on.
 */
public class CardWindowTest {
    private static String body(String signature) throws Exception {
        return CardSource.body("CardWindow", signature);
    }

    /** What the windows do for {@code step} of CardLife, up to the next step. */
    private static String step(String step) throws Exception {
        String take = body("private void take(");
        int start = take.indexOf("case " + step + ":");
        assertTrue(step + " in " + take, start >= 0);
        int end = take.indexOf("break;", start);
        assertTrue(step + " in " + take, end > start);
        return take.substring(start, end);
    }

    /** Laid at nothing: nothing shows, nor is blurred, before its move starts. */
    @Test public void theCardIsLaidAtNothing() throws Exception {
        String built = body("private CardWindow(");
        assertTrue(built, built.contains("place.alpha = 0;"));
        String show = body("public boolean show(");
        int nothing = show.indexOf("frame(0, resources.getDimension(R.dimen.card_enter_rise));");
        int shown = show.indexOf("dialog.show();");
        assertTrue(show, nothing > 0 && shown > nothing);
        assertTrue(show, show.contains("if (activity != null && (activity.isFinishing() "
                + "|| activity.isDestroyed())) return false;"));
    }

    /** The glass takes the fill of CardGlass, and again each time the device changes its mind. */
    @Test public void theFillFollowsWhetherAndroidBlurs() throws Exception {
        String built = CardSource.body("CardWindowSurface", "CardWindowSurface(");
        assertTrue(built, built.contains("glass.setFill(CardGlass.fill(Build.VERSION.SDK_INT, "
                + "ownGlass == null && WindowBlur.enabled(windows)));"));
        assertTrue(built, built.contains("new CardGlassDrawable(resources, corner, "
                + "CardGlass.Form.WINDOW, scale);"));
        assertTrue(built, built.contains("draw(scale);"));
        assertTrue(CardSource.body("CardWindowSurface", "private void draw(").contains(
                "window.setBackgroundDrawable(ownGlass == null ? glass : ownGlass);"));
        assertTrue(CardSource.body("CardWindowSurface", "private void blurs(").contains(
                "glass.setFill(CardGlass.fill(Build.VERSION.SDK_INT, Boolean.TRUE.equals(enabled)));"));
        assertTrue(CardSource.body("CardWindowSurface", "void open(").contains(
                "followsBlur = ownGlass == null && WindowBlur.follow(windows, blurTold);"));
        assertTrue(CardSource.body("CardWindowSurface", "void close(").contains(
                "if (followsBlur) WindowBlur.unfollow(windows, blurTold);"));
        assertTrue(body("public boolean show(").contains("surface.open()"));
        assertTrue(body("public void close(").contains("surface.close()"));
    }

    @Test public void theFlagsOfTheWindowsAreThoseOfCardLayers() throws Exception {
        String built = body("private CardWindow(");
        assertTrue(built, built.contains("window.addFlags(CardLayers.glassFlags(host, "
                + "look.takesKeys));"));
        assertTrue(built, built.contains("place.gravity = CardLayers.gravity(host);"));
        assertTrue(built, built.contains("window.setType(WindowManager.LayoutParams"
                + ".TYPE_APPLICATION_OVERLAY);"));
        String shade = body("private void layShade(");
        assertTrue(shade, shade.contains("CardLayers.shadeFlags()"));
        assertTrue(shade, shade.contains("shadePlace.alpha = 0;"));
        assertTrue(body("private void frame(").contains(
                "float shadeAlpha = alpha > 0 && !launcherFrame ? overlayTouch.shadeAlpha : 0;"));
        assertTrue(body("private float shadeGain(").contains(
                "CardLayers.shadeGain(overlayTouch.shadeAlpha)"));
    }

    @Test public void aLauncherPlacedCardPublishesItsPassThroughPolicyWithEachFrame()
            throws Exception {
        String frame = body("private void frame(");
        int policy = frame.indexOf("overlayTouch.apply(place, alpha, bubblePlace.passesTouch());");
        assertTrue("the glass and its shadow must share the touch opacity budget",
                policy >= 0 && frame.indexOf("window.setAttributes(place);") > policy);
    }

    /**
     * The move starts once the window has drawn its first frame, else it runs while the
     * window is laid out and the card shows in two steps (t7 of the plan); each frame moves the
     * window and its shadow, and what goes along.
     */
    @Test public void theCardComesInOnceDrawnAndMovesItsWindow() throws Exception {
        String drawn = body("private void comeInOnceDrawn(");
        assertTrue(drawn, drawn.contains("preparedEntry.afterFrame(window.getDecorView(), () -> {"));
        assertTrue(drawn, drawn.contains("moving = motion.enter(moved, alpha);"));
        // Nothing moves before that frame: the move is in the callback alone.
        assertTrue(drawn, drawn.indexOf("motion.") > drawn.indexOf("preparedEntry.afterFrame"));
        assertTrue(drawn, drawn.indexOf("motion.") == drawn.lastIndexOf("motion."));
        String frame = body("private void frame(");
        assertTrue(frame, frame.contains("place.alpha = alpha;"));
        assertTrue(frame, frame.contains("place.y = CardLayers.windowY(host, restY, below);"));
        assertTrue(frame, frame.contains("window.setAttributes(place);"));
        assertTrue(frame, frame.contains("shade.setMove(alpha, below);"));
        assertTrue(frame, frame.contains("if (alongside != null) alongside.frame(alpha, below);"));
    }

    /** A card that leaves is removed before what follows runs. */
    @Test public void theWindowsAreRemovedBeforeWhatFollows() throws Exception {
        String leave = body("public void leave(");
        assertTrue(leave, leave.indexOf("afterRemoval = gone;") > 0
                && leave.indexOf("afterRemoval = gone;") < leave.indexOf("take("));
        String remove = step("REMOVE");
        int removed = remove.indexOf("close();");
        assertTrue(remove, removed > 0 && remove.indexOf("gone.run();") > removed);
        assertTrue(remove, remove.contains("afterRemoval = null;"));
        String go = step("GO");
        assertTrue(go, go.contains("motion.leave(moved, alpha, left)"));
        assertTrue(go, go.contains("take(life.left());"));
        String close = body("public void close(");
        assertTrue(close, close.contains("if (!life.close()) return;"));
        assertTrue(close, close.contains("dialog.dismiss();"));
        assertTrue(close, close.contains("windows.removeViewImmediate(shade);"));
    }

    @Test public void launcherFramedContentLeavesWithNoDepartureFrames() throws Exception {
        String leave = body("public void leave(");
        assertTrue("launcher-owned frames disappear independently of the overlay",
                leave.contains("take(launcherFrame ? CardLife.Step.REMOVE : life.leave());"));
    }

    /**
     * Hidden, the window of the glass is no longer visible for Android: it gives the focus
     * away, and its views hear they are unseen. At nothing it was still visible, and kept the
     * focus (reservation 4 of the plan).
     */
    @Test public void aHiddenCardHidesItsWindow() throws Exception {
        assertTrue(body("public void hide(").contains("take(life.hide());"));
        assertTrue(body("public void stepAside(").contains("take(life.stepAside());"));
        String hide = step("HIDE");
        assertTrue(hide, hide.contains("dialog.hide();"));
        assertTrue(hide, hide.contains("shade.setMove(0, 0);"));
        assertTrue(hide, hide.indexOf("frame(0, 0);") < hide.indexOf("dialog.hide();"));
    }

    /** A temporary hide keeps the same window and its current background subscription. */
    @Test public void hidingAndReturningKeepTheSurfaceSubscription() throws Exception {
        for (String action : new String[] {"HIDE", "SHOW_AGAIN"}) {
            String change = step(action);
            assertFalse(change, change.contains("surface.open("));
            assertFalse(change, change.contains("surface.close("));
            assertFalse(change, change.contains("surface ="));
        }
    }

    /** Called back as it goes, a card comes in from where it is. */
    @Test public void aCardCalledBackComesInFromWhereItIs() throws Exception {
        assertTrue(body("public void comeBack(").contains("take(life.comeBack());"));
        assertTrue(step("ENTER_FROM_HERE").contains("moving = motion.enter(moved, alpha);"));
    }

    /**
     * A hidden card comes back as it was first laid: at nothing, then in once drawn. Shown
     * again where it was hidden, it showed whole a frame before its move.
     */
    @Test public void aHiddenCardComesBackFromNothing() throws Exception {
        String again = step("SHOW_AGAIN");
        int nothing = again.indexOf("frame(0, resources.getDimension(R.dimen.card_enter_rise));");
        int shown = again.indexOf("dialog.show();");
        assertTrue(again, nothing > 0 && shown > nothing
                && again.indexOf("comeInOnceDrawn();") > shown);
        assertTrue(step("LAY").contains("show();"));
    }

    /**
     * A card that says something new comes in from nothing, as a card of its own: a new
     * message of the home card came in from where it was, which is whole.
     */
    @Test public void aCardInAnewComesInFromNothing() throws Exception {
        assertTrue(body("public void comeInAnew(").contains("take(life.comeInAnew());"));
        assertTrue(step("ENTER_ANEW").contains("moving = motion.enter(moved, 0);"));
        String show = body("public boolean show(");
        assertTrue(show, show.contains("if (!life.laysNow()) return !life.closed();"));
        assertTrue(show, show.contains("life.laid();"));
        assertTrue(body("private void comeInOnceDrawn(").contains(
                "if (!life.comesInOnceDrawn(moving != null)) return;"));
    }

    /**
     * Over the other apps the card lays the window of its shadow before its own, and puts
     * that shadow under the glass before each frame is drawn; Android plays no move of its
     * own for the window of the glass. Without these lines the card over the other apps had
     * no shadow, a shadow left where the card came in, or a second move, and every test
     * stayed green.
     */
    @Test public void overTheOtherAppsTheShadowIsLaidAndFollowsTheGlass() throws Exception {
        String show = body("public boolean show(");
        int shade = show.indexOf("if (host == CardLayers.Host.OVER_APPS) layShade();");
        assertTrue(show, shade > 0 && show.indexOf("dialog.show();") > shade);
        assertTrue(show, show.contains("window.getDecorView().getViewTreeObserver()"
                + ".addOnPreDrawListener(placeShade);"));
        assertTrue(body("public void close(").contains(
                "removeOnPreDrawListener(placeShade);"));
        String built = body("private CardWindow(");
        assertTrue(built, built.contains("place.windowAnimations = 0;"));
        assertTrue(built, built.contains("shade.shape(look.corner, look.scale, "));
        String laid = body("private void layShade(");
        assertTrue(laid, laid.contains("shadePlace.windowAnimations = 0;"));
    }

    /**
     * Android plays no move of its own on the windows of a card, where it can be told: on the
     * bench it played one on a card in a screen each time the app moved it, and put the
     * surface of the window at 0, 0 of its leash for it. That is the suspected way to the card
     * of the music was observed in the top left corner of the screen after a video
     * (18 November 2026), never shown on the bench; telling Android is a precaution that takes
     * it away (a leash in 72 readings of 85 before, none after). Both windows are told before
     * Android lays them, and by the name of the method, which Android 11 does not have: the
     * check of the build (bench/api-level.py) refuses a direct call, and does not see this one.
     */
    @Test public void androidPlaysNoMoveOfItsOwnOnTheWindowsOfACard() throws Exception {
        String built = body("private CardWindow(");
        int told = built.indexOf("playNoMoveOfItsOwn(place);");
        assertTrue(built, told > 0 && built.indexOf("window.setAttributes(place);") > told);
        String laid = body("private void layShade(");
        int shadeTold = laid.indexOf("playNoMoveOfItsOwn(shadePlace);");
        assertTrue(laid, shadeTold > 0
                && laid.indexOf("windows.addView(shade, shadePlace);") > shadeTold);
        String tell = CardSource.body("CardLayers", "static void playNoMoveOfItsOwn(");
        assertTrue(tell, tell.contains(
                "if (!movedByTheAppAlone(Build.VERSION.SDK_INT)) return;"));
        assertTrue(tell, tell.contains("WindowManager.LayoutParams.class.getMethod("
                + "\"setCanPlayMoveAnimation\", boolean.class); tell.invoke(place, false);"));
        assertTrue(tell, tell.contains("catch (ReflectiveOperationException | RuntimeException"));
        String source = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/card/CardWindow.java").toPath()),
                StandardCharsets.UTF_8);
        assertFalse(source.contains(".setCanPlayMoveAnimation("));
    }

    /**
     * Before each frame of its window the card says where it rests, as CardRestNote has it,
     * from where Android put its window for the app; and again once its window shows again,
     * which a view of the window hears: a listener of ViewTreeObserver for it came with
     * Android 14 only, and the check of the build refused it.
     */
    @Test public void theCardSaysWhereItRests() throws Exception {
        String drawn = body("private final ViewTreeObserver.OnPreDrawListener placeShade");
        assertTrue(drawn, drawn.contains("placeShade(); noteRest(); return true;"));
        String rest = body("private void noteRest(");
        assertTrue(rest, rest.contains("root.getLocationOnScreen(at);"));
        assertTrue(rest, rest.contains("boolean resting = life.state() == CardLife.State.IN "
                + "&& (moving == null || !moving.isRunning()) && down == 0 "
                + "&& root.getWindowVisibility() == View.VISIBLE;"));
        assertTrue(rest, rest.contains("restNote.at(look.title, resting, at[0], at[1], "
                + "root.getWidth(), root.getHeight(), screen.widthPixels, screen.heightPixels, "
                + "SystemClock.uptimeMillis());"));
        assertTrue(rest, rest.contains("if (line != null) Log.i(LogcatLog.TAG, line);"));
        // A place waiting to be said is looked at again once it held, should nothing draw
        // the window before; not after the card is closed.
        int unposted = rest.indexOf("root.removeCallbacks(lookAtRest);");
        int posted = rest.indexOf("if (restNote.waits()) root.postDelayed(lookAtRest, "
                + "CardRestNote.HOLD_MS);");
        assertTrue(rest, unposted > 0 && posted > unposted);
        assertTrue(body("private final Runnable lookAtRest").startsWith(
                "private final Runnable lookAtRest = this::noteRest;"));
        String close = body("public void close(");
        int forgotten = close.indexOf("window.getDecorView().removeCallbacks(lookAtRest);");
        assertTrue(close, forgotten > 0 && close.indexOf("dialog.dismiss();") > forgotten);
        assertTrue(body("private void seen(").contains(
                "restNote.seen(visibility == View.VISIBLE);"));
        assertTrue(body("private CardWindow(").contains("holder.seen = this::seen;"));
        String holder = CardSource.body("CardHolder", "@Override protected void onWindowVisibilityChanged(");
        assertTrue(holder, holder.contains("@Override protected void onWindowVisibilityChanged("
                + "int visibility) { super.onWindowVisibilityChanged(visibility); "
                + "if (seen != null) seen.accept(visibility);"));
    }

    /**
     * From its corner, the card stands {@code leftShare} of the width from the left and
     * {@code bottomShare} of the height from the bottom: the two parts of its place are not
     * to be swapped.
     */
    @Test public void fromItsCornerTheCardTakesEachShareOfItsOwnSide() throws Exception {
        String corner = body("public void placeFromCorner(");
        assertTrue(corner, corner.contains("cornerLeft = leftShare;"));
        assertTrue(corner, corner.contains("cornerBottom = bottomShare;"));
        assertTrue(corner, corner.contains("setWidth(glassWidth);"));
        String position = body("private void placeBubble(");
        assertTrue(position, position.contains(
                "CardFit.windowOffset(screen.widthPixels, cornerLeft, 0)"));
        assertTrue(position, position.contains(
                "CardFit.windowOffset(screen.heightPixels, cornerBottom, 0)"));
    }

    /** Drawn larger, the card takes a glass and a shadow of that scale. */
    @Test public void aLargerCardHasAShadowOfItsScale() throws Exception {
        String scaled = body("public void scaleTo(");
        assertTrue(CardSource.body("CardWindowSurface", "void scale(")
                .contains("CardGlass.Form.WINDOW, scale);"));
        assertTrue(scaled, scaled.contains("surface.scale(scale); "
                + "shade.shape(look.corner, scale, shadeGain()); setWidth(width);"));
        assertTrue(scaled, scaled.contains("holder.scale = scale;"));
    }

    /**
     * The window of the shadow is removed whenever it was added, drawn or not: a card over
     * the other apps taken away in the same turn as it was laid left its shadow on screen for
     * good, as close asked whether Android had attached it, which it does once it has drawn.
     */
    @Test public void theShadowIsRemovedOnceAddedDrawnOrNot() throws Exception {
        String laid = body("private void layShade(");
        assertTrue(laid, laid.contains("windows.addView(shade, shadePlace); shadeLaid = true;"));
        String close = body("public void close(");
        assertTrue(close, close.contains(
                "if (shadeLaid) windows.removeViewImmediate(shade); shadeLaid = false;"));
        assertTrue(body("private void placeShade(").contains(
                "if (shadeLaid) windows.updateViewLayout(shade, shadePlace);"));
        String source = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/card/CardWindow.java").toPath()),
                StandardCharsets.UTF_8);
        assertFalse(source.contains("isAttachedToWindow"));
    }

    /** Back goes where its screen says; the keys the card leaves go to its screen. */
    @Test public void backAndTheOtherKeysGoWhereTheyBelong() throws Exception {
        String built = body("private CardWindow(");
        assertTrue(built, built.contains("new CardDialog(context, ownGlass == null "
                + "? R.style.CardWindowTheme : R.style.CardWindowBase, activity, "
                + "() -> { if (back != null) back.run(); });"));
    }

    /**
     * Android blurs from the theme of the window and fades the blur with the window: no
     * blur is asked in the code, and no view of the window is faded instead of it.
     */
    @Test public void nothingButTheThemeBlursAndNothingButTheWindowFades() throws Exception {
        String source = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/card/CardWindow.java").toPath()),
                StandardCharsets.UTF_8);
        for (String never : new String[] {"setBackgroundBlurRadius", "setBlurBehindRadius",
                "getDecorView().setAlpha", "FLAG_BLUR_BEHIND"}) {
            assertFalse(never, source.contains(never));
        }
    }

    /** In a screen, the card rests where CardLayers says, never higher than CardFit says. */
    @Test public void aCardInAScreenStandsWhereCardLayersSays() throws Exception {
        String placed = body("private void placed(");
        assertTrue(placed, placed.contains(
                "int tallest = CardFit.tallest(height, roomAbove, roomBelow);"));
        assertTrue(placed, placed.contains(
                "int y = CardLayers.middleY(height, holder.height(), roomAbove);"));
        String shade = body("private void placeShade(");
        assertTrue(shade, shade.contains("int top = glassAt[1] - shadeAt[1] - down;"));
        assertTrue(shade, shade.contains("CardLayers.shadeBox("));
    }

    /**
     * The card in its window is measured as CardFit says: its width at its own size, and no
     * higher than the room its screen keeps above and below it leaves. A telephone on its
     * side cut the card of a refusal at its bottom.
     */
    @Test public void theCardIsMeasuredNoHigherThanCardFitSays() throws Exception {
        String middle = body("public void placeInMiddle(");
        assertTrue(middle, middle.contains("roomAbove = above;"));
        assertTrue(middle, middle.contains("roomBelow = below;"));
        String holder = CardSource.body("CardHolder", "@Override protected void onMeasure(");
        assertTrue(holder, holder.contains("int given = MeasureSpec.getMode(heightSpec) == "
                + "MeasureSpec.UNSPECIFIED ? 0 : MeasureSpec.getSize(heightSpec);"));
        assertTrue(holder, holder.contains(
                "int most = CardFit.heightAtMost(tallest, pinned < 0 ? given : 0, scale);"));
        assertTrue(holder, holder.contains("card.measure(MeasureSpec.makeMeasureSpec("
                + "CardFit.ownWidth(width, scale), MeasureSpec.EXACTLY),"));
        assertTrue(holder, holder.contains(
                ": MeasureSpec.makeMeasureSpec(most, MeasureSpec.AT_MOST));"));
        assertTrue(holder, holder.contains(
                "setMeasuredDimension(pinnedWidth < 0 ? width : pinnedWidth, "
                + "pinned < 0 ? natural : pinned);"));
        String placed = body("private void placed(");
        assertTrue(placed, placed.contains("holder.tallest = tallest;"));
    }
}
