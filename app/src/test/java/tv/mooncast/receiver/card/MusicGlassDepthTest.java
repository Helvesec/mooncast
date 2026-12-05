package tv.mooncast.receiver.card;

import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;
import tv.mooncast.receiver.card.MusicScreenDrawing.Controls;
import tv.mooncast.receiver.card.MusicScreenDrawing.Layout;

/** Ratios measured around the reference's neutral veil, lit inner edge and controls. */
public final class MusicGlassDepthTest {
    @Test public void theVeilIsDarkerInsideAndBothEdgesCarryTheirOwnLight() {
        try (AwtMusicPen pen = new AwtMusicPen(1672, 941)) {
            int background = 0xff4c5845;
            pen.fill(new Box(0, 0, 1672, 941), background, 0);
            Layout at = MusicScreenDrawing.layout(1672, 941, 1672 / 960f);
            MusicScreenDrawing.drawGlass(pen, at.panel(), at.corner(), 1);
            int x = 800, top = Math.round(at.panel().top());
            int bottom = Math.round(at.panel().bottom());
            double middle = luma(pen.pixel(x, top + 90)) / luma(background);
            assertTrue("central veil is ten to twenty percent darker",
                    middle >= .78 && middle <= .90);
            assertTrue("inner top light fades within about ten pixels",
                    luma(pen.pixel(x, top + 3)) > luma(pen.pixel(x, top + 15)) * 1.08);
            assertTrue("inner bottom light reaches farther into the glass",
                    luma(pen.pixel(x, bottom - 7)) > luma(pen.pixel(x, bottom - 28)) * 1.08);
            assertTrue("the upper rim remains clear", edgeContrast(pen, x, top, background) >= 1.6);
            assertTrue("the lower rim remains clear", edgeContrast(pen, x, bottom, background) >= 1.5);
        }
    }

    @Test public void railPointTimesAirplayAndRoundRemainDistinctFromTheirImmediateGlass() {
        Layout at = MusicScreenDrawing.layout(1672, 941, 1672 / 960f);
        try (AwtMusicPen base = new AwtMusicPen(1672, 941);
                AwtMusicPen drawn = new AwtMusicPen(1672, 941)) {
            for (AwtMusicPen pen : new AwtMusicPen[] {base, drawn}) {
                pen.fill(at.screen(), 0xff384b3d, 0);
            }
            MusicScreenDrawing.drawGlass(base, at.panel(), at.corner(), 1);
            MusicScreenDrawing.drawPanel(drawn, at, new Controls("", "", "0:20", "4:35",
                    .085f, true, "pause"));
            int railX = 900, railY = Math.round((at.bar().top() + at.bar().bottom()) / 2);
            assertTrue("reference rail contrast reaches about 2.6 to one",
                    contrast(drawn.pixel(railX, railY), base.pixel(railX, railY)) >= 2.55);
            int thick = 0;
            for (int y = railY - 10; y <= railY + 10; y++) {
                if (contrast(drawn.pixel(railX, y), base.pixel(railX, y)) >= 2) thick++;
            }
            assertTrue("rail spans at least eight pixels at reference size", thick >= 8);
            int point = Math.round(at.bar().left() + at.bar().width() * .085f);
            assertTrue("the point is distinct from the rail and its background",
                    contrast(drawn.pixel(point, railY + 8), base.pixel(point, railY + 8)) >= 9);
            Box leftTime = new Box(at.played().left(), at.played().top(),
                    at.played().left() + 100, at.played().bottom());
            assertTrue("times are frank white", brightest(drawn, leftTime, base) >= 9);
            int triangleX = Math.round(at.airplay().left() + at.airplay().width() / 2);
            int triangleY = Math.round(at.airplay().top() + at.airplay().height() * .75f);
            assertTrue("AirPlay includes a bright filled triangle",
                    contrast(drawn.pixel(triangleX, triangleY),
                            base.pixel(triangleX, triangleY)) >= 8);
            int cx = Math.round((at.round().left() + at.round().right()) / 2);
            int cy = Math.round((at.round().top() + at.round().bottom()) / 2);
            assertTrue("the clear round has its own visible surface",
                    contrast(drawn.pixel(cx, cy), base.pixel(cx, cy)) >= 1.4);
            assertTrue("pause bars are opaque white", brightest(drawn, at.round(), base) >= 8);
        }
    }

    private static double brightest(AwtMusicPen pen, Box box, AwtMusicPen base) {
        double maximum = 0;
        for (int y = (int) box.top(); y < box.bottom(); y++) {
            for (int x = (int) box.left(); x < box.right(); x++) {
                maximum = Math.max(maximum, contrast(pen.pixel(x, y), base.pixel(x, y)));
            }
        }
        return maximum;
    }

    private static double edgeContrast(AwtMusicPen pen, int x, int y, int background) {
        double best = 0;
        for (int dy = -2; dy <= 2; dy++) {
            best = Math.max(best, contrast(pen.pixel(x, y + dy), background));
        }
        return best;
    }

    private static double contrast(int first, int second) {
        double a = luma(first), b = luma(second);
        return (Math.max(a, b) + .05) / (Math.min(a, b) + .05);
    }

    private static double luma(int colour) {
        return .2126 * linear(colour >>> 16 & 255) + .7152 * linear(colour >>> 8 & 255)
                + .0722 * linear(colour & 255);
    }

    private static double linear(int value) {
        double v = value / 255.0;
        return v <= .04045 ? v / 12.92 : Math.pow((v + .055) / 1.055, 2.4);
    }
}
