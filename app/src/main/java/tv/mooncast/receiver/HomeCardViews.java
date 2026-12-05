package tv.mooncast.receiver;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.res.Resources;
import android.graphics.text.LineBreaker;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.LeadingMarginSpan;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import tv.mooncast.receiver.card.CardButton;
import tv.mooncast.receiver.card.CardFit;
import tv.mooncast.receiver.card.CardFont;
import tv.mooncast.receiver.card.CardLine;
import tv.mooncast.receiver.card.CardShade;
import tv.mooncast.receiver.card.CardWindow;
import tv.mooncast.receiver.card.ThinRingDrawable;

/**
 * The views of the card of the home screen (home_card.xml), dressed in the matter of the
 * design: they show what a {@link HomeCard} says, and nothing decides
 * here. The card is a window of its own over the home screen ({@link CardWindow}), which
 * draws its shadow and, where the card cannot lie over the other apps, the scene of
 * MoonCast: the card blurs it where Android blurs behind windows. It has the buttons, and the
 * keys. Used from the main thread, by {@link MainActivity}.
 */
final class HomeCardViews {
    private final Resources resources;
    private final HomeContentChange changes;
    private HomeCard last;
    private HomeCard painted;
    private int available;
    private boolean besideSettings;
    private final CardWindow window;
    private final ViewGroup card;
    private final ImageView iconView;
    private final TextView nameView;
    private final View statusRow;
    private final View dotView;
    private final TextView stateView;
    private final TextView sentenceView;
    private final TextView stepsView;
    private final TextView warningView;
    private final ImageView ringView;
    private final ThinRingDrawable ring;
    private final TextView commandHintView;
    private final TextView commandView;
    private final TextView lifetimeView;
    private final View actionsRow;
    /** The buttons of the card, in the order of the card: the quiet ones first. */
    private final Map<HomeCard.Action, CardButton> buttons =
            new EnumMap<>(HomeCard.Action.class);
    /** What the card last said it offers, the last of which takes the focus. */
    private List<HomeCard.Action> actions = List.of();
    /** How wide the card is now, and how far from the top of the screen it stays: 0 off the scene. */
    private int box;
    private int clearance;

    /**
     * Makes the card, its shadow drawn by {@code shade} of the home screen, and dresses it; a
     * button pressed is told {@code pressed}, and Back goes to {@code screen}.
     */
    @SuppressLint("InflateParams") // The card root is attached to its own CardWindow.
    HomeCardViews(Activity screen, CardShade shade, Consumer<HomeCard.Action> pressed,
            Runnable openPrivacyPolicy) {
        resources = screen.getResources();
        View texts = screen.getLayoutInflater().inflate(R.layout.home_card, null);
        window = CardWindow.inActivity(screen, texts, shade, new CardWindow.Look(
                resources.getDimension(R.dimen.card_corner), 1, true, "MoonCast home"));
        changes = new HomeContentChange(texts, window);
        window.setOnBack(screen::onBackPressed);
        card = texts.findViewById(R.id.home_card);
        iconView = texts.findViewById(R.id.home_icon);
        nameView = texts.findViewById(R.id.receiver_name);
        statusRow = texts.findViewById(R.id.home_status);
        dotView = texts.findViewById(R.id.home_dot);
        stateView = texts.findViewById(R.id.receiver_state);
        sentenceView = texts.findViewById(R.id.home_sentence);
        stepsView = texts.findViewById(R.id.home_steps);
        warningView = texts.findViewById(R.id.home_warning);
        ringView = texts.findViewById(R.id.home_ring);
        commandHintView = texts.findViewById(R.id.overlay_command_hint);
        commandView = texts.findViewById(R.id.overlay_command);
        lifetimeView = texts.findViewById(R.id.lifetime_note);
        actionsRow = texts.findViewById(R.id.home_actions);
        CardButton privacyPolicy = texts.findViewById(R.id.home_privacy_policy);
        privacyPolicy.setQuiet(true);
        privacyPolicy.setOnClickListener(view -> openPrivacyPolicy.run());
        buttons.put(HomeCard.Action.CLOSE, texts.findViewById(R.id.home_close));
        buttons.put(HomeCard.Action.LATER, texts.findViewById(R.id.home_later));
        buttons.put(HomeCard.Action.CONNECTION, texts.findViewById(R.id.home_connection));
        buttons.put(HomeCard.Action.RETRY, texts.findViewById(R.id.home_retry));
        buttons.put(HomeCard.Action.ALLOW, texts.findViewById(R.id.home_allow));
        buttons.put(HomeCard.Action.OPEN_SETTINGS, texts.findViewById(R.id.home_open_settings));
        buttons.put(HomeCard.Action.CONTINUE, texts.findViewById(R.id.home_continue));
        ring = ThinRingDrawable.large(resources);
        ringView.setImageDrawable(ring);
        for (TextView text : new TextView[] {stateView, sentenceView, stepsView, warningView,
                commandHintView, lifetimeView}) {
            text.setTypeface(CardFont.TEXT.typeface(resources));
        }
        CardLine.set(sentenceView, resources.getFloat(R.dimen.card_sentence_line));
        CardLine.set(stepsView, resources.getFloat(R.dimen.home_steps_line));
        // A step that takes two lines leaves no word alone on the second (lines()), nor does
        // the small line under the steps.
        stepsView.setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED);
        warningView.setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED);
        for (Map.Entry<HomeCard.Action, CardButton> each : buttons.entrySet()) {
            HomeCard.Action action = each.getKey();
            each.getValue().setQuiet(action == HomeCard.Action.CLOSE
                    || action == HomeCard.Action.LATER);
            each.getValue().setOnClickListener(view -> pressed.accept(action));
        }
    }

    /**
     * Keeps the card {@code clearance} pixels from the top of the screen where it is too high
     * to stand in its middle, under the row of the scene; 0 off the scene. What it holds
     * beyond the screen then scrolls in its glass (card/CardLayers.middleY, CardFit.tallest).
     */
    void keepClear(int clearance) {
        this.clearance = clearance;
        placeWindow();
    }

    /**
     * Puts what {@code next} says in the views of the card, and {@code lifetime} under it,
     * the line that says the receiver stays active while the app is open; null for none.
     */
    void draw(HomeCard next, String lifetime, boolean anew) {
        boolean contentChanged = last != null && !anew;
        last = next;
        changes.replace(() -> paint(next, lifetime), contentChanged);
    }

    private void paint(HomeCard next, String lifetime) {
        iconView.setImageResource(icon(next.icon));
        nameView.setText(next.title);
        nameView.setTypeface((next.titleIsName ? CardFont.MEDIUM : CardFont.TITLE)
                .typeface(resources));
        nameView.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(
                next.titleIsName ? R.dimen.card_name_size : R.dimen.card_title_size));
        nameView.setLetterSpacing(resources.getFloat(next.titleIsName
                ? R.dimen.card_name_tracking : R.dimen.card_title_tracking));
        CardLine.set(nameView, resources.getFloat(R.dimen.card_title_line));
        statusRow.setVisibility(next.status == null ? View.GONE : View.VISIBLE);
        dotView.setVisibility(next.readyDot ? View.VISIBLE : View.GONE);
        stateView.setText(next.status);
        nameView.setBreakStrategy(lines(next));
        sentenceView.setBreakStrategy(lines(next));
        showText(sentenceView, next.sentence);
        showSteps(next.steps);
        showText(warningView, next.warning);
        ringView.setVisibility(next.ring ? View.VISIBLE : View.GONE);
        if (next.ring) ring.start();
        else ring.stop();
        showText(commandHintView, next.commandHint);
        showText(commandView, next.command);
        showText(lifetimeView, lifetime);
        boolean otherActions = !actions.equals(next.actions);
        actions = next.actions;
        actionsRow.setVisibility(actions.isEmpty() ? View.GONE : View.VISIBLE);
        boolean before = false;
        // The first button has no gap before it; each one after another has one.
        for (Map.Entry<HomeCard.Action, CardButton> each : buttons.entrySet()) {
            boolean shown = actions.contains(each.getKey());
            each.getValue().setVisibility(shown ? View.VISIBLE : View.GONE);
            if (!shown) continue;
            setStart(each.getValue(), before);
            before = true;
        }
        painted = next;
        sizePainted();
        if (otherActions) focusTheLastButton();
    }

    /** The pictogram of the card that shows {@code icon}. */
    static int icon(HomeCard.Icon icon) {
        switch (icon) {
            case WIFI: return R.drawable.card_wifi;
            case BELL: return R.drawable.card_bell;
            default: return R.drawable.card_airplay;
        }
    }

    /**
     * How the title and the sentence of {@code card} break their lines: balanced on the cards
     * of the remote of the card ({@link HomeCard#balanced}): the one that tells steps, whose
     * title of 37 letters left its last word alone on a second line, and its line before the
     * steps "puis :"; the
     * one that says the setting is on, whose sentence left "Retour le cache." alone on its
     * third line. Every other card breaks them as
     * Android does by default, unchanged.
     */
    static int lines(HomeCard card) {
        return card.balanced ? LineBreaker.BREAK_STRATEGY_BALANCED
                : LineBreaker.BREAK_STRATEGY_HIGH_QUALITY;
    }

    /** The focus goes to the last button, the one that does what the card is for. */
    void focusTheLastButton() {
        if (!actions.isEmpty()) buttons.get(actions.get(actions.size() - 1)).requestFocus();
    }

    /**
     * Brings the card in, or back from where it is, hidden or going; a card that is in comes
     * in again, as each message comes in as a card of its own. The remote lands on the button
     * that does what the card is for: a window that was hidden gave its focus away, and found
     * the first button again as it came back.
     */
    void enter() {
        window.comeInPrepared(changes::uncover, this::focusTheLastButton);
    }

    /** Fade under the covering card, retaining its words until the next entry. */
    void hide() {
        changes.cover();
        window.holdSize();
        window.stepAside();
    }

    /** Takes the card away, then runs {@code gone}. */
    void leave(Runnable gone) {
        changes.close();
        window.leave(gone);
    }

    /** Removes the card at once, as the home screen goes. */
    void close() {
        window.close();
        changes.close();
    }

    /**
     * Sizes the card as the design does, the wide one or not, narrower on a screen
     * {@code available} pixels wide, and pads it. Its window is the card alone. While
     * {@code besideSettings}, the card stands beside the panel of the settings the card
     * opened, whole where it can ({@link SettingsBeside}), in the middle otherwise.
     */
    void size(int available, boolean besideSettings) {
        this.available = available;
        this.besideSettings = besideSettings;
        sizePainted();
    }

    /** A pending message cannot reflow the old, still opaque words. */
    private void sizePainted() {
        if (painted == null || available <= 0) return;
        box = CardFit.box(resources.getDimensionPixelSize(
                        painted.wide ? R.dimen.card_width_wide : R.dimen.card_width),
                available, resources.getDimensionPixelSize(R.dimen.home_gutter));
        int padding = resources.getDimensionPixelSize(R.dimen.home_card_padding);
        card.setPadding(padding, padding, padding,
                resources.getDimensionPixelSize(R.dimen.home_card_padding_bottom));
        placeWindow();
        int gutter = resources.getDimensionPixelSize(R.dimen.home_gutter);
        int panel = Math.round(SettingsBeside.PANEL_DP * resources.getDisplayMetrics().density);
        window.moveAcross(besideSettings ? SettingsBeside.offset(available, box, gutter, panel)
                : 0);
    }

    private void placeWindow() {
        int edge = bottomClearance();
        // A centered card without the scene header needs the same room at both ends.
        window.placeInMiddle(box, Math.max(clearance, edge), edge);
    }

    /** Leave a television-safe lower edge; excess large text remains scrollable. */
    private int bottomClearance() {
        return Math.max(resources.getDimensionPixelSize(R.dimen.home_gutter),
                Math.round(resources.getDisplayMetrics().heightPixels * .05f));
    }

    /**
     * The steps, numbered, one paragraph each: the texts start in one column after the widest
     * number, and a line that goes on stays under its text, not under its number. The margin
     * of each step is set on its own paragraph once the whole list is written: a margin set at
     * the end of the text would stretch over every step written after it, and add up. A step
     * alone has no number ({@link #number}).
     */
    private void showSteps(List<String> steps) {
        stepsView.setVisibility(steps.isEmpty() ? View.GONE : View.VISIBLE);
        TextPaint paint = stepsView.getPaint();
        int count = steps.size();
        float column = 0;
        for (int each = 0; each < count; each++) {
            column = Math.max(column, paint.measureText(number(each, count)));
        }
        SpannableStringBuilder list = new SpannableStringBuilder(numbered(steps));
        int[] bounds = bounds(steps);
        for (int each = 0; each < count; each++) {
            int first = Math.round(column - paint.measureText(number(each, count)));
            list.setSpan(new LeadingMarginSpan.Standard(first, Math.round(column)),
                    bounds[each], bounds[each + 1], Spanned.SPAN_PARAGRAPH);
        }
        stepsView.setText(list);
    }

    /** The steps, each after its number, one line each. */
    static String numbered(List<String> steps) {
        StringBuilder list = new StringBuilder();
        for (int each = 0; each < steps.size(); each++) {
            if (each > 0) list.append('\n');
            list.append(number(each, steps.size())).append(steps.get(each));
        }
        return list.toString();
    }

    /**
     * Where each step begins in {@link #numbered}, then where the list ends: step {@code k}
     * is its paragraph from {@code bounds[k]} to {@code bounds[k + 1]}, its line end included.
     */
    static int[] bounds(List<String> steps) {
        int count = steps.size();
        int[] bounds = new int[count + 1];
        for (int each = 0; each < count; each++) {
            bounds[each + 1] = bounds[each] + number(each, count).length()
                    + steps.get(each).length() + (each < count - 1 ? 1 : 0);
        }
        return bounds;
    }

    /**
     * The number of step {@code index} of {@code count}, from 1, and the space after it;
     * nothing for a step alone, which has nothing to be counted among: the page of the setting
     * itself leaves one.
     */
    static String number(int index, int count) {
        return count == 1 ? "" : (index + 1) + ". ";
    }

    private static void showText(TextView view, String text) {
        view.setVisibility(text == null ? View.GONE : View.VISIBLE);
        view.setText(text);
    }

    private void setStart(View button, boolean afterAnother) {
        ViewGroup.MarginLayoutParams place = (ViewGroup.MarginLayoutParams) button.getLayoutParams();
        int start = afterAnother ? resources.getDimensionPixelSize(R.dimen.card_buttons_gap) : 0;
        if (place.getMarginStart() == start) return;
        place.setMarginStart(start);
        button.setLayoutParams(place);
    }
}
