package tv.mooncast.receiver.card;

import static org.junit.Assert.*;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import org.junit.Test;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;

/** Contrast on prepared covers, including large type, with the same bounded halo as Android. */
public class HeaderHaloContrastTest {
    @Test public void theCoverPaletteAndWhiteAndYellowKeepBothMarksReadable() throws Exception {
        String[] names = {"bleue", "violette", "rose", "grise", "jaune", "orange", "peau",
                "blanche", "jaune-vif"};
        int[] colours = {0xff4260b5, 0xff9856b7, 0xffcf638f, 0xffaaaaaa, 0xffd0a843,
                0xffff8c00, 0xffc68642, 0xffffffff, 0xffffff00};
        var report = new ArrayList<String>();
        report.add("cover,width,fontScale,logoMinimum,clockMinimum");
        for (int i = 0; i < names.length; i++) {
            check(names[i], MusicBackdropColoursRenderingTest.cover(colours[i]), report);
        }
        String fixture = System.getenv("MOONCAST_COLOUR_FIXTURE");
        if (fixture != null) check("maquette", AwtMusicPen.read(new File(fixture)), report);
        String output = System.getenv("MOONCAST_HEADER_OUTPUT");
        if (output != null) Files.write(new File(output, "contrast.csv").toPath(), report);
    }

    private static void check(String name, AwtMusicPen.Picture cover, ArrayList<String> report)
            throws Exception {
        AwtMusicPen.Picture blurred = MusicScreenRenderingTest.blurred(cover);
        for (int width : new int[] {1920, 3840}) for (float fontScale : new float[] {1, 2}) {
            int height = width * 9 / 16;
            AwtMusicPen.Picture marks = HeaderShadowRender.marks(width, height, fontScale);
            try (AwtMusicPen pen = new AwtMusicPen(width, height)) {
                Box screen = new Box(0, 0, width, height);
                MusicScreenDrawing.drawBackdrop(pen, screen, blurred, 1);
                pen.fill(screen, MusicScreenDrawing.BACKDROP_VEIL, 0);
                int middle = pen.pixel(width / 2, height / 20);
                HeaderShadowRender.shadows(pen, width, height, fontScale);
                assertEquals("no band", middle, pen.pixel(width / 2, height / 20));
                double[] minimum = {100, 100};
                int[] samples = {0, 0};
                for (int y = 0; y < height / 4; y++) for (int x = 0; x < width; x++) {
                    int ink = marks.pixels()[y * width + x];
                    if (ink >>> 24 < 240) continue;
                    int side = x < width / 2 ? 0 : 1;
                    double ratio = HeaderShadowRender.contrast(ink,
                            pen.pixel(x, y));
                    minimum[side] = Math.min(minimum[side], ratio);
                    samples[side]++;
                }
                assertTrue(samples[0] > 200 && samples[1] > 200);
                assertTrue(name + " logo " + minimum[0], minimum[0] >= 3);
                assertTrue(name + " clock " + minimum[1], minimum[1] >= 4.5);
                report.add(name + "," + width + "," + fontScale + ","
                        + minimum[0] + "," + minimum[1]);
                String output = System.getenv("MOONCAST_HEADER_OUTPUT");
                if (output != null && width == 1920 && fontScale == 1) {
                    pen.image(marks, screen, 0, 1);
                    pen.write(new File(output, name + ".png"));
                }
            }
        }
    }
}
