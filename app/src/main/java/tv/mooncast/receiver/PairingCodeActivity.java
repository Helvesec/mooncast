package tv.mooncast.receiver;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.IBinder;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.LinearLayout;
import android.widget.TextView;
import tv.mooncast.receiver.card.CardFit;
import tv.mooncast.receiver.card.CardFont;
import tv.mooncast.receiver.card.CardLine;
import tv.mooncast.receiver.card.CardShade;
import tv.mooncast.receiver.card.CardWindow;
import tv.mooncast.receiver.music.ViewerElsewhere;

/**
 * Shows the code of a pairing in the card of the design, over a veil of
 * night blue, over whatever is on screen: the launcher, another app, MoonCast itself. When
 * MoonCast may not display over other apps, it can only be in front, and it draws its own
 * scene under the veil (the full-screen card rule). The service opens it when a sender asks for a
 * code, and it closes as soon as the code has served or was given up. The card comes in
 * and goes as the cards of the design do, in 180 ms, and the veil, and the scene when
 * there is one, fade with it, frame by frame.
 *
 * <p>The card is a window of its own over this screen, which draws the veil and the shadow
 * of the card ({@link CardWindow}): where Android blurs behind windows, the card blurs what
 * is under it, veil and scene included, in the fill of the design; elsewhere it has the
 * fill that reads without a blur. It has no button and takes no key: Back reaches this
 * screen. Its sizes are those of card.xml; {@link PairingCodeCard} sums where its lines
 * stand.
 */
public final class PairingCodeActivity extends Activity
        implements PairingCodeBoard.Screen, ServiceConnection {
    private static final int[] FIGURES = {R.id.pairing_code_digit_1, R.id.pairing_code_digit_2,
            R.id.pairing_code_digit_3, R.id.pairing_code_digit_4};

    private final TextView[] figures = new TextView[FIGURES.length];
    private final PairingCodeStage stage = new PairingCodeStage();
    private LinearLayout card;
    private View ground;
    private CardWindow window;
    private View figuresRow;
    private TextView sentence;
    private ReceiverService service;
    private PairingCodeBoard codes;
    private boolean sceneBehind;
    private boolean bound;
    private boolean visible;
    private boolean attached;
    /** What the system said of a viewer who brings something else to the front. */
    private final ViewerElsewhere viewer = new ViewerElsewhere();

    @SuppressLint("InflateParams") // The card root is attached to its own CardWindow.
    @Override protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        setContentView(R.layout.pairing_code_activity);
        WindowInsetsController insets = getWindow().getInsetsController();
        if (insets != null) {
            insets.hide(WindowInsets.Type.systemBars());
            insets.setSystemBarsBehavior(
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        card = (LinearLayout) getLayoutInflater().inflate(R.layout.pairing_code_card, null);
        ground = findViewById(R.id.pairing_code_ground);
        CardShade shade = findViewById(R.id.pairing_code_shade);
        window = CardWindow.inActivity(this, card, shade, new CardWindow.Look(
                getResources().getDimension(R.dimen.card_corner), 1, false, "MoonCast code"));
        window.softenDeparture();
        // The veil and the scene come and go with the card, frame by frame.
        window.setAlongside((alpha, below) -> cardFrame(alpha));
        figuresRow = card.findViewById(R.id.pairing_code_digits);
        sentence = card.findViewById(R.id.pairing_code_hint);
        for (int i = 0; i < FIGURES.length; i++) figures[i] = card.findViewById(FIGURES[i]);
        CardGround ground = CardGround.of(CardGround.Card.CODE, OverlayAccess.read(this),
                ThisDevice.kind(this));
        sceneBehind = ground == CardGround.SCENE;
        findViewById(R.id.pairing_code_scene).setVisibility(
                sceneBehind ? View.VISIBLE : View.GONE);
        letter();
        fit();
    }

    /**
     * Writes the card in Instrument Sans at the weights of the design, and puts the half
     * leading of each line of CSS in the margins of its view.
     */
    private void letter() {
        Resources resources = getResources();
        TextView title = card.findViewById(R.id.pairing_code_title);
        title.setTypeface(CardFont.TEXT.typeface(resources));
        sentence.setTypeface(CardFont.TEXT.typeface(resources));
        float tracking = resources.getFloat(R.dimen.card_code_digits_tracking);
        for (TextView figure : figures) {
            figure.setTypeface(CardFont.BOOK.typeface(resources));
            figure.setFontFeatureSettings(CardFont.FIGURES_OF_ONE_WIDTH);
            figure.setLetterSpacing(tracking);
        }
        PairingCodeCard.Line sentenceLine = line(sentence,
                resources.getFloat(R.dimen.card_sentence_line));
        CardLine.set(sentence, sentenceLine.lineHeight);
        PairingCodeCard.Margins placed = PairingCodeCard.margins(
                line(figures[0], resources.getFloat(R.dimen.card_code_digits_line)),
                sentenceLine, resources.getDimension(R.dimen.card_code_digits_above),
                resources.getDimension(R.dimen.card_code_digits_below),
                resources.getDimension(R.dimen.card_sentence_above));
        margins(figuresRow, placed.figuresAbove, placed.figuresBelow);
        margins(sentence, placed.sentenceAbove, placed.sentenceBelow);
    }

    /** The line of {@code text}, in its font as it is now, {@code lineHeight} times its size. */
    private static PairingCodeCard.Line line(TextView text, float lineHeight) {
        Paint.FontMetrics font = text.getPaint().getFontMetrics();
        return new PairingCodeCard.Line(text.getTextSize(), lineHeight, font.ascent,
                font.descent);
    }

    private static void margins(View view, float above, float below) {
        ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams)
                view.getLayoutParams();
        margins.topMargin = Math.round(above);
        margins.bottomMargin = Math.round(below);
        view.setLayoutParams(margins);
    }

    /**
     * Gives the card its padding and its width on this screen, in its middle: its window is
     * the card alone, its shadow drawn by this screen under it, so that the card may come
     * near the edges of a small screen.
     */
    private void fit() {
        Resources resources = getResources();
        float rim = resources.getDimension(R.dimen.card_glass_rim_width);
        int side = Math.round(rim + resources.getDimension(R.dimen.card_padding));
        int bottom = Math.round(rim + resources.getDimension(R.dimen.card_padding_bottom));
        card.setPadding(side, side, side, bottom);
        int screen = Math.round(resources.getConfiguration().screenWidthDp
                * resources.getDisplayMetrics().density);
        float widest = 0;
        for (char digit = '0'; digit <= '9'; digit++) {
            widest = Math.max(widest, figures[0].getPaint().measureText(String.valueOf(digit)));
        }
        int desired = PairingCodeCard.widthForFigures(
                resources.getDimensionPixelSize(R.dimen.card_width), widest,
                resources.getDimension(R.dimen.card_code_digits_gap), side);
        int width = CardFit.box(desired, screen,
                resources.getDimensionPixelSize(R.dimen.pairing_code_side_room));
        window.placeInMiddle(width, 0, 0);
    }

    /** A telephone turned on its side: the activity stays, the card takes its new width. */
    @Override public void onConfigurationChanged(Configuration changed) {
        super.onConfigurationChanged(changed);
        fit();
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        bound = bindService(new Intent(this, ReceiverService.class), this,
                Context.BIND_AUTO_CREATE);
        if (!bound) finish();
    }

    /** In front, also again after something that only covered it went. */
    @Override protected void onResume() {
        super.onResume();
        viewer.onBeforeViewer();
    }

    /** The viewer brings something else to the front, as Home does. */
    @Override protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        viewer.onLeaveHint();
    }

    /**
     * No longer visible: a code is never kept on a screen in the background. When the code
     * was still good, because the viewer pressed Back or went elsewhere, the board has the
     * receiver withdraw it. A viewer who went elsewhere left with the card the screen of the
     * music under it, which is covered and hears nothing of it
     * ({@link tv.mooncast.receiver.music.NowPlaying#onCardLeftForElsewhere}); Back and a
     * code that served leave that screen in front.
     */
    @Override protected void onStop() {
        visible = false;
        stage.close();
        // Its window goes with the screen, which closes here.
        window.close();
        if (codes != null) codes.detach(this);
        if (service != null && attached && viewer.wentElsewhere()) {
            service.music().onCardLeftForElsewhere();
        }
        attached = false;
        if (bound) {
            unbindService(this);
            bound = false;
        }
        if (!isFinishing()) finish();
        super.onStop();
    }

    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        service = ((ReceiverService.Connection) binder).service();
        codes = service.pairingCodes();
        if (!visible) return;
        // False when the code was proved or given up before this screen was up.
        attached = service.pairingCodes().attach(this);
        if (attached) enter();
        else finish();
    }

    /**
     * Asked for again: the code it showed is gone and a new one came while the card was
     * going. The card comes back for it, or goes on going if it is gone already.
     */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (!visible || service == null || !stage.comeBack()) return;
        attached = service.pairingCodes().attach(this);
        if (attached) enter();
        else leave();
    }

    /** Back sends the card away; the code is withdrawn when its screen has closed. */
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        leave();
    }

    @Override protected void onDestroy() {
        window.close();
        super.onDestroy();
    }

    @Override public void onServiceDisconnected(ComponentName name) {
        // Same process: this only happens when the service is gone for good.
        attached = false;
        finish();
    }

    @Override public void onCode(String code) {
        String[] shown = PairingCodeCard.figures(code, figures.length);
        for (int i = 0; i < figures.length; i++) figures[i].setText(shown[i]);
        figuresRow.setContentDescription(PairingCodeCard.spoken(code));
    }

    @Override public void onCodeGone() {
        attached = false;
        leave();
    }

    private void cardFrame(float alpha) {
        ground.setAlpha(alpha);
        if (codes != null) codes.cover(this, sceneBehind && alpha == 1 && !stage.going());
    }

    /** Brings the card in, or back from where it is if it was going. */
    private void enter() {
        window.comeBack();
    }

    /** Takes the card away, then closes the screen; at once if it is going already. */
    private void leave() {
        if (!stage.go()) return;
        if (codes != null) codes.cover(this, false);
        window.leave(() -> {
            if (stage.gone()) {
                if (codes != null) codes.detach(this);
                finish();
            }
        });
    }
}
