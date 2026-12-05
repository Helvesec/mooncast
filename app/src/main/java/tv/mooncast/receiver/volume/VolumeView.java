package tv.mooncast.receiver.volume;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.util.AttributeSet;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import tv.mooncast.receiver.R;

/**
 * The volume a sender sets, drawn on a screen of the app (res/layout/volume_view.xml): what
 * {@link VolumeColumn} says of the level {@link VolumeFace} is given, where
 * {@link VolumeRoom} says it stands on a screen of its height. It comes and goes at once,
 * as the controls of the HUD do, and keeps nothing between two levels. It never takes the
 * focus, is never touched and is not read out: it is a sister of the HUD, not a part of it,
 * and changes nothing of it.
 */
public final class VolumeView extends LinearLayout implements VolumeFace {
    /** The bands of the HUD on this screen as it is now: a telephone may have turned. */
    private VolumeRoom.Sizes sizes;
    /** Between the line and the button, as laid out. */
    private final int spacing;
    private View line;
    private View button;
    private ImageView sign;
    /** What is drawn now. */
    private VolumeColumn seen = VolumeColumn.of(null);
    /** The room of the column on this screen; null until it is measured. */
    private VolumeRoom room;
    /** Where what the column must not come near starts and ends, from the left; none at first. */
    private float glassStart = VolumeRoom.Avoided.NOTHING.start;
    private float glassEnd = VolumeRoom.Avoided.NOTHING.end;
    /** Where a panel of the HUD of a video stands, from the left; none at first. */
    private VolumeRoom.Avoided panel = VolumeRoom.Avoided.NOTHING;

    public VolumeView(Context context) {
        this(context, null);
    }

    public VolumeView(Context context, AttributeSet attributes) {
        super(context, attributes);
        setFocusable(false);
        setClickable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        Resources resources = context.getResources();
        spacing = resources.getDimensionPixelSize(R.dimen.hud_volume_spacing);
        sizes = sizesOf(resources);
    }

    /**
     * The initial room before a video HUD has been measured, also used on screens which
     * have no video HUD. A video's actual measured band replaces the estimate at measure.
     */
    private static VolumeRoom.Sizes sizesOf(Resources resources) {
        return VolumeRoom.Sizes.ofHud(
                resources.getDimension(R.dimen.hud_top_padding_vertical),
                resources.getDimension(R.dimen.hud_icon_box),
                resources.getDimension(R.dimen.hud_band_padding_vertical),
                resources.getDimension(R.dimen.hud_play_size),
                resources.getDimension(R.dimen.hud_band_spacing),
                resources.getDimension(R.dimen.hud_fit_quick_row_height),
                resources.getDimension(R.dimen.hud_volume_button_size),
                resources.getDimension(R.dimen.hud_volume_spacing),
                resources.getDimension(R.dimen.hud_volume_track_height),
                resources.getDimension(R.dimen.hud_volume_track_least_height));
    }

    /**
     * The screen was turned or changed its size. It is not made anew for that (configChanges
     * of the manifest): the bands of the HUD are taken again, as the HUD of a video takes its
     * own, and the column its room once measured again.
     */
    @Override protected void onConfigurationChanged(Configuration changed) {
        super.onConfigurationChanged(changed);
        sizes = sizesOf(getResources());
        room = null;
        requestLayout();
    }

    @Override protected void onFinishInflate() {
        super.onFinishInflate();
        line = findViewById(R.id.volume_track);
        button = findViewById(R.id.volume_button);
        sign = findViewById(R.id.volume_sign);
    }

    /**
     * Over a mirrored screen or a video the window is laid out again when the column comes,
     * goes, or loses or finds its line ({@link VolumeColumn#reshapes}): a visibility that
     * changes in place lays nothing out, and the system would go on leaving the column out
     * over the picture.
     */
    @Override public void onVolume(VolumeShown shown) {
        VolumeColumn column = VolumeColumn.of(shown);
        if (column.reshapes(seen)) requestLayout();
        seen = column;
        line.getBackground().setLevel(column.level);
        line.setVisibility(column.line ? VISIBLE : INVISIBLE);
        sign.setImageResource(column.sign == VolumeColumn.Sign.SILENT
                ? R.drawable.hud_volume_off : R.drawable.hud_volume);
        showSeen();
    }

    /**
     * On the screen of the music, its card stands from {@code start} to {@code end}, from the
     * left: the column is not drawn where it would come nearer to it than it keeps from the
     * bands of the HUD, on either side of it.
     */
    public void keepClearOf(float start, float end) {
        glassStart = start;
        glassEnd = end;
        showSeen();
    }

    /**
     * As {@link #keepClearOf(float, float)}, for what may be nothing
     * ({@link VolumeRoom.Avoided#NOTHING}): the card of a sound on the screen of a video.
     */
    public void keepClearOf(VolumeRoom.Avoided avoided) {
        keepClearOf(avoided.start, avoided.end);
    }

    /**
     * A panel of the HUD of a video stands so, from the left, or nothing: the column is not
     * drawn where it would come nearer to it than it keeps from the bands of the HUD, as
     * beside the card of a sound. Both are kept clear of, each told on its own.
     */
    public void keepClearOfPanel(VolumeRoom.Avoided panel) {
        this.panel = panel;
        showSeen();
    }

    /** The column takes the room the height of its screen leaves it, before it is measured. */
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        View band = getRootView().findViewById(R.id.media_hud_band);
        if (band != null) sizes = sizes.withBottomBand(band.getMeasuredHeight());
        if (MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED) {
            VolumeRoom now = VolumeRoom.of(sizes, MeasureSpec.getSize(heightSpec));
            if (!now.equals(room)) {
                room = now;
                fit(now);
            }
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    /** Its line as long as there is room for, and the column as far from the middle as asked. */
    private void fit(VolumeRoom room) {
        line.getLayoutParams().height = room.line;
        ((LayoutParams) button.getLayoutParams()).topMargin = room.line > 0 ? spacing : 0;
        setPadding(0, Math.max(0, 2 * room.shift), 0, Math.max(0, -2 * room.shift));
        showSeen();
    }

    private void showSeen() {
        boolean laidOut = getWidth() != 0;
        boolean drawn = VolumeRoom.drawn(seen.shown, room, sizes, laidOut, getLeft(),
                getRight(), glassStart, glassEnd) && VolumeRoom.drawn(seen.shown, room, sizes,
                laidOut, getLeft(), getRight(), panel.start, panel.end);
        setVisibility(drawn ? VISIBLE : INVISIBLE);
    }
}
