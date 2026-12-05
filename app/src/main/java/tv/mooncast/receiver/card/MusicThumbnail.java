package tv.mooncast.receiver.card;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.text.TextUtils;
import tv.mooncast.receiver.R;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;
import tv.mooncast.receiver.music.CardRemote;
import tv.mooncast.receiver.music.MusicBubbleGlassRecipe;
import tv.mooncast.receiver.music.MusicFace;

/** The launcher-sized face of the same music overlay. */
final class MusicThumbnail {
    record Content(String title, String artist, String elapsed, String duration,
            float progress, boolean times, MusicFace.Sign sign, boolean waiting,
            CardRemote.Stop marked) { }

    private static final int WHITE = 0xFFFFFFFF;
    private static final int SECONDARY = 0xFFD8E2E8;
    private static final int FOCUS = 0xFF94E6FF;
    private final Resources resources;
    private final AndroidMusicPen pen;
    private final Paint record = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Word[] words = new Word[6];
    private MusicThumbnailLayout layout;
    private Shader vinyl;
    private int width, height;
    private String sender = "";
    private Bitmap artwork;

    MusicThumbnail(Resources resources) {
        this.resources = resources;
        pen = new AndroidMusicPen(resources);
    }

    void sender(String sender) { this.sender = sender; }
    void artwork(Bitmap artwork) { this.artwork = artwork; }

    void draw(Canvas canvas, int width, int height, float corner, boolean rtl, Content content) {
        if (width <= 0 || height <= 0) return;
        if (layout == null || this.width != width || this.height != height || layout.rtl() != rtl) {
            this.width = width;
            this.height = height;
            layout = MusicThumbnailLayout.at(width, height, rtl);
            Box disc = layout.disc();
            vinyl = new SweepGradient(midX(disc), midY(disc), new int[] {0xFF101215,
                    0xFF343A42, 0xFF0D1013, 0xFF393D42, 0xFF101215}, null);
        }
        MusicThumbnailLayout at = layout;
        float u = at.unit();
        pen.bind(canvas);
        pen.gradient(at.frame(), 0xFF475865, 0xFF33434F, corner);
        pen.gradient(at.panel(), 0xFF122531, 0xFF19242C, 16 * u);
        pen.gradient(at.hero(), 0xFF152C38, 0xFF0D1D26, 16 * u);
        pen.fill(new Box(at.hero().left(), at.hero().bottom() - 17 * u,
                at.hero().right(), at.hero().bottom()), 0xFF0D1D26, 0);
        pen.glyph("airplay", at.airplay(), WHITE);
        drawHeader(canvas, at);
        drawRecord(canvas, at, content);
        word(canvas, 1, content.title(), at.title(), 32 * u, WHITE, true, rtl);
        word(canvas, 2, content.artist(), at.artist(), 20 * u, SECONDARY, false, rtl);
        if (content.times()) {
            drawProgress(at, content.progress());
            word(canvas, 3, content.elapsed(), at.elapsed(), 16 * u, WHITE, true, rtl);
            word(canvas, 4, content.duration(), at.duration(), 16 * u, WHITE, true, !rtl);
        }
        if (content.marked() != null) {
            Box mark = switch (content.marked()) {
                case FRAME -> at.frame();
                case BUTTON -> at.button();
                case BAR -> content.times() ? at.rail().inset(-5 * u) : at.title();
            };
            float radius = mark == at.frame() ? corner
                    : mark == at.button() ? mark.height() / 2 : 7 * u;
            pen.strokeInset(mark, 1.5f * u, FOCUS, FOCUS, radius, 3 * u);
        }
        pen.unbind();
    }

    private void drawHeader(Canvas canvas, MusicThumbnailLayout at) {
        Box row = at.origin();
        float u = at.unit();
        boolean rtl = at.rtl();
        float width = Math.min(row.width(), 118 * u
                * Math.min(1.5f, resources.getConfiguration().fontScale));
        float split = rtl ? row.right() - width : row.left() + width;
        Box brand = rtl ? new Box(split, row.top(), row.right(), row.bottom())
                : new Box(row.left(), row.top(), split, row.bottom());
        Box name = rtl ? new Box(row.left(), row.top(), split - 8 * u, row.bottom())
                : new Box(split + 8 * u, row.top(), row.right(), row.bottom());
        word(canvas, 0, resources.getString(R.string.music_card_origin_unnamed), brand,
                31 * u, WHITE, true, rtl);
        word(canvas, 5, sender, name, 21 * u, SECONDARY, false, rtl);
    }

    private void drawRecord(Canvas canvas, MusicThumbnailLayout at, Content content) {
        Box disc = at.disc();
        float x = midX(disc), y = midY(disc), radius = disc.width() / 2;
        record.setColor(0xFF080F16);
        canvas.drawCircle(x, y + 2 * at.unit(), radius, record);
        record.setShader(vinyl);
        canvas.drawCircle(x, y, radius, record);
        record.setShader(null);
        record.setStyle(Paint.Style.STROKE);
        record.setStrokeWidth(Math.max(.4f, radius / 125));
        for (int groove = 6; groove <= 23; groove++) {
            record.setColor(groove == 23 ? 0x657D858E : 0x50697078);
            canvas.drawCircle(x, y, radius * groove / 24, record);
        }
        record.setStyle(Paint.Style.FILL);
        Box label = at.button();
        pen.gradient(label, 0xFFFF6B23, 0xFFC82C0E, label.width() / 2);
        Box cover = at.cover();
        float rounding = 5 * at.unit();
        if (artwork == null) {
            pen.gradient(cover, 0xFF274556, 0xFF142632, rounding);
            pen.glyph("music", cover.inset(cover.width() * .30f), SECONDARY);
        } else pen.image(artwork, cover, rounding, 1);
        pen.strokeInset(cover, .5f * at.unit(), 0x99B4BEC5, 0x5572808B, rounding, at.unit());
        Box glyph = label.inset(label.width() * .28f);
        if (content.waiting()) {
            record.setColor(WHITE);
            record.setStyle(Paint.Style.STROKE);
            record.setStrokeWidth(2 * at.unit());
            canvas.drawArc(glyph.left(), glyph.top(), glyph.right(), glyph.bottom(),
                    -75, 275, false, record);
            record.setStyle(Paint.Style.FILL);
        } else pen.glyph(switch (content.sign()) {
            case PLAY -> "play";
            case PAUSE -> "music_pause";
            case MUTE -> "mute";
            case VOLUME -> "volume";
        }, glyph, WHITE);
    }

    private void drawProgress(MusicThumbnailLayout at, float share) {
        Box rail = at.rail();
        float radius = rail.height() / 2;
        float anchor = at.anchor(), end = at.progressAt(share);
        pen.fill(rail, 0xFF647883, radius);
        pen.fillArea(Math.min(anchor, end), rail.top(), Math.max(anchor, end), rail.bottom(),
                MusicBubbleGlassRecipe.PROGRESS, radius);
        float dot = 5.3f * at.unit();
        pen.fillArea(end - dot, midY(rail) - dot, end + dot, midY(rail) + dot,
                MusicBubbleGlassRecipe.THUMB, dot);
    }

    private void word(Canvas canvas, int index, String value, Box box, float size, int color,
            boolean bold, boolean right) {
        if (value.isEmpty()) return;
        size = Math.min(size * resources.getConfiguration().fontScale, box.height() * .88f);
        int room = (int) box.width();
        if (room <= 0 || size <= 0) return;
        boolean rtl = layout.rtl();
        Word cached = words[index];
        if (cached == null || cached.room() != room || cached.size() != size
                || cached.rtl() != rtl || !cached.value().equals(value)) {
            TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(color);
            paint.setTextSize(size);
            paint.setTypeface((bold ? CardFont.TITLE : CardFont.TEXT).typeface(resources));
            paint.setFontFeatureSettings(CardFont.FIGURES_OF_ONE_WIDTH);
            Layout line = StaticLayout.Builder.obtain(value, 0, value.length(), paint, room)
                    .setTextDirection(rtl ? TextDirectionHeuristics.FIRSTSTRONG_RTL
                            : TextDirectionHeuristics.FIRSTSTRONG_LTR)
                    .setMaxLines(1).setEllipsize(TextUtils.TruncateAt.END)
                    .setIncludePad(false).build();
            words[index] = cached = new Word(value, size, room, rtl, line);
        }
        Layout line = cached.line();
        canvas.save();
        canvas.clipRect(box.left(), box.top(), box.right(), box.bottom());
        canvas.translate(right ? box.right() - line.getLineRight(0)
                        : box.left() - line.getLineLeft(0), midY(box) - line.getHeight() / 2f);
        line.draw(canvas);
        canvas.restore();
    }

    private static float midX(Box box) { return (box.left() + box.right()) / 2; }
    private static float midY(Box box) { return (box.top() + box.bottom()) / 2; }
    private record Word(String value, float size, int room, boolean rtl, Layout line) { }
}
