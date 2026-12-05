package tv.mooncast.receiver;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Bundle;
import android.os.IBinder;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;
import tv.mooncast.receiver.card.CardButton;
import tv.mooncast.receiver.card.CardFit;
import tv.mooncast.receiver.card.CardFont;
import tv.mooncast.receiver.card.CardLine;
import tv.mooncast.receiver.card.CardScene;
import tv.mooncast.receiver.card.CardShade;
import tv.mooncast.receiver.card.CardWindow;
import tv.mooncast.receiver.media.FailureCause;
import tv.mooncast.receiver.music.ViewerElsewhere;

/**
 * The card that says why a video failed, laid for eight
 * seconds over what the screen of the video covered, which stays visible around it: the
 * mirror of a session, its music, another app. The service opens it, and the board of the
 * service says what it says and when it goes ({@link FailureBoard}). Back and "Close" close
 * it sooner; the second button, for two causes, opens the settings that mend the cause and
 * closes it.
 *
 * <p>The card is a window of its own over this screen ({@link CardWindow}), which draws its
 * shadow, and its own scene under it when MoonCast may not display over other apps and so
 * cannot let another app show (the full-screen card rule). Where Android blurs behind windows,
 * the card blurs what is under it, the scene included, as far as it is faded in, in the
 * fill of the design; elsewhere it has the fill that reads without a blur.
 * The card has the buttons, and the keys: Back reaches the card, and closes it.
 */
public final class FailureCardActivity extends Activity
        implements FailureBoard.Screen, ServiceConnection {
    private ViewGroup card;
    private CardWindow window;
    /** How wide the design draws the card, which a narrow screen makes narrower. */
    private int wide;
    private ImageView icon;
    private TextView title;
    private TextView hint;
    private TextView more;
    private CardButton close;
    private CardButton remedy;
    private ReceiverService service;
    private boolean bound;
    private boolean attached;
    private boolean shown;
    /** Whether the card stays, goes, or its screen closes. */
    private final FailureCardStage stage = new FailureCardStage();
    /** What the system said of a viewer who brings something else to the front. */
    private final ViewerElsewhere viewer = new ViewerElsewhere();

    @SuppressLint("InflateParams") // The card root is attached to its own CardWindow.
    @Override protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        Resources resources = getResources();
        card = (ViewGroup) getLayoutInflater().inflate(R.layout.failure_card, null);
        card.setPadding(resources.getDimensionPixelSize(R.dimen.card_padding),
                resources.getDimensionPixelSize(R.dimen.card_padding),
                resources.getDimensionPixelSize(R.dimen.card_padding),
                resources.getDimensionPixelSize(R.dimen.card_padding_bottom));
        wide = resources.getDimensionPixelSize(R.dimen.card_width_wide);
        // Under the card: its shadow, and the scene of MoonCast where nothing else may show.
        FrameLayout ground = new FrameLayout(this);
        CardScene scene = new CardScene(this);
        CardGround lies = CardGround.of(CardGround.Card.FAILURE, OverlayAccess.read(this),
                ThisDevice.kind(this));
        scene.setVisibility(lies == CardGround.SCENE ? View.VISIBLE : View.GONE);
        ground.addView(scene, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        CardShade shade = new CardShade(this);
        ground.addView(shade, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(ground);
        WindowInsetsController insets = getWindow().getInsetsController();
        if (insets != null) {
            insets.hide(WindowInsets.Type.systemBars());
            insets.setSystemBarsBehavior(
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
        // What a screen too low for the card cannot hold scrolls in its glass.
        ScrollView held = new ScrollView(this);
        held.setClipChildren(false);
        held.addView(card);
        window = CardWindow.inActivity(this, held, shade, new CardWindow.Look(
                resources.getDimension(R.dimen.card_corner), 1, true, "MoonCast failure"));
        window.setOnBack(this::closedByViewer);
        fit();
        icon = card.findViewById(R.id.failure_icon);
        title = card.findViewById(R.id.failure_title);
        hint = card.findViewById(R.id.failure_hint);
        more = card.findViewById(R.id.failure_more);
        close = card.findViewById(R.id.failure_close);
        remedy = card.findViewById(R.id.failure_remedy);
        title.setTypeface(CardFont.TITLE.typeface(resources));
        title.setLetterSpacing(resources.getFloat(R.dimen.card_title_tracking));
        CardLine.set(title, resources.getFloat(R.dimen.card_title_line));
        for (TextView sentence : new TextView[] {hint, more}) {
            sentence.setTypeface(CardFont.TEXT.typeface(resources));
            CardLine.set(sentence, resources.getFloat(R.dimen.card_sentence_line));
        }
        close.setQuiet(FailureWords.quiet(FailureWords.CLOSE));
        close.setOnClickListener(pressed -> closedByViewer());
        bound = bindService(new Intent(this, ReceiverService.class), this,
                Context.BIND_AUTO_CREATE);
        if (!bound) finish();
    }

    /** A telephone turned: the card fits the new width. */
    @Override public void onConfigurationChanged(Configuration changed) {
        super.onConfigurationChanged(changed);
        fit();
    }

    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        service = ((ReceiverService.Connection) binder).service();
        if (stage.leaving()) return;
        // False when the time of the words was over before this card was up.
        attached = service.failures().attach(this);
        if (!attached) finish();
    }

    @Override public void onServiceDisconnected(ComponentName name) {
        // Same process: this only happens when the service is gone for good.
        attached = false;
        finish();
    }

    @Override public void onFailure(FailureCause cause) {
        icon.setImageResource(FailureWords.icon(cause));
        title.setText(getString(FailureWords.title(cause), DeviceWord.of(this)));
        hint.setText(FailureWords.hint(cause));
        int second = FailureWords.more(cause);
        more.setVisibility(second == 0 ? View.GONE : View.VISIBLE);
        if (second != 0) more.setText(second);
        FailureWords.Remedy offered = FailureWords.remedy(cause);
        Intent settings = settingsFor(offered);
        remedy.setVisibility(settings == null ? View.GONE : View.VISIBLE);
        if (settings != null) {
            remedy.setText(offered.label);
            remedy.setQuiet(FailureWords.quiet(offered.label));
            remedy.setOnClickListener(pressed -> open(settings));
        }
        close.requestFocus();
        if (shown) return;
        shown = true;
        window.show();
    }

    @Override public void onFailureOver() {
        attached = false;
        leave();
    }

    @Override public void onBackPressed() {
        closedByViewer();
    }

    /** In front, also again after a screen brought under it for a moment. */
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
     * No longer shown: a viewer who went elsewhere left the card, which goes at once,
     * unseen; anything else leaves it its time ({@link FailureBoard#hidden}). The screen of
     * the music under the card, covered, hears nothing of it: it was left with the card
     * ({@link tv.mooncast.receiver.music.NowPlaying#onCardLeftForElsewhere}).
     */
    @Override protected void onStop() {
        boolean elsewhere = viewer.wentElsewhere();
        boolean told = attached && service != null;
        boolean gone = told ? service.failures().hidden(this, elsewhere) : elsewhere;
        if (told && gone) service.music().onCardLeftForElsewhere();
        if (gone && stage.close()) {
            attached = false;
            finish();
        }
        super.onStop();
    }

    @Override protected void onDestroy() {
        window.close();
        if (service != null) service.failures().detach(this);
        attached = false;
        if (bound) {
            unbindService(this);
            bound = false;
        }
        super.onDestroy();
    }

    /** The screen of the settings {@code offered} this device has, or null. */
    private Intent settingsFor(FailureWords.Remedy offered) {
        switch (offered) {
            case NETWORK: return SettingScreens.network(this);
            case DATE: return SettingScreens.date(this);
            default: return null;
        }
    }

    private void open(Intent settings) {
        try {
            startActivity(settings);
        } catch (ActivityNotFoundException | SecurityException refused) {
            // The card stays as it was: "Close" is still there.
            return;
        }
        closedByViewer();
    }

    /** The viewer closed the card, or went to mend the cause: its words are over. */
    private void closedByViewer() {
        if (attached && service != null) service.failures().over();
        else leave();
    }

    /**
     * Asked for again: a failure was said while the card was going, and the system gave the
     * request to this screen, still up. The card comes back for it, from where it is, or
     * goes on going when nothing is left to say. Left to go, it closed its screen and the
     * failure was said by no card.
     */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (service == null || !stage.comeBack()) return;
        attached = service.failures().attach(this);
        if (attached) window.comeBack();
        else leave();
    }

    /** Takes the card away, then closes the screen; at once if it was never shown. */
    private void leave() {
        if (!shown) {
            if (stage.close()) finish();
            return;
        }
        if (!stage.go()) return;
        window.leave(() -> {
            if (stage.gone()) {
                if (service != null) service.failures().detach(this);
                finish();
            }
        });
    }

    /**
     * Fits the card to the screen, in its middle: as wide as the design draws it, or as a
     * telephone held upright allows, keeping a margin from either edge ({@link CardFit}); no
     * higher than the screen less that margin above and below, where a telephone held on its
     * side would cut its buttons off. Its shadow, drawn by this screen, may pass the edges.
     */
    private void fit() {
        Resources resources = getResources();
        int screen = resources.getDisplayMetrics().widthPixels;
        int margin = Math.round(CardFit.MARGIN_DP * resources.getDisplayMetrics().density);
        int box = CardFit.box(wide, screen, margin);
        window.placeInMiddle(box, margin, margin);
    }
}
