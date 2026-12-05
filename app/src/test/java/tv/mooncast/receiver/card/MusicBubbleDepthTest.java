package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;
import tv.mooncast.receiver.music.MusicBubbleGlassRecipe;

/** Real draw commands retain the measured edge light without an extra surface or bitmap. */
public final class MusicBubbleDepthTest {
    @Test public void theTwoSideReflectionsAndInnerLightsStayInsideTheRoundedGlass() {
        for (boolean blurred : new boolean[] {false, true}) {
            List<Call> calls = new ArrayList<>();
            MusicScreenDrawing.Pen pen = (MusicScreenDrawing.Pen) Proxy.newProxyInstance(
                    MusicScreenDrawing.Pen.class.getClassLoader(),
                    new Class<?>[] {MusicScreenDrawing.Pen.class}, (proxy, method, arguments) -> {
                        if (method.getName().equals("strokeInset")) {
                            ((MusicScreenDrawing.Pen) proxy).stroke(
                                    ((Box) arguments[0]).inset((float) arguments[1]),
                                    (int) arguments[2], (int) arguments[3],
                                    (float) arguments[4], (float) arguments[5]);
                            return null;
                        }
                        calls.add(new Call(method.getName(), arguments));
                        return null;
                    });
            Box box = new Box(0, 0, 810, 232);
            MusicCardGlassDrawable.drawGlass(pen, box, 22, 1, blurred);
            Call tint = calls.get(0);
            assertEquals("gradient", tint.name);
            assertEquals(blurred ? MusicBubbleGlassRecipe.BLURRED_TOP
                    : MusicBubbleGlassRecipe.TINT_TOP, tint.arguments[1]);
            List<Call> reflections = new ArrayList<>();
            List<Call> strokes = new ArrayList<>();
            for (Call call : calls) {
                if (call.name.equals("radial")) reflections.add(call);
                if (call.name.equals("stroke")) strokes.add(call);
                assertTrue("glass owns no cover or hidden opaque floor",
                        !call.name.equals("image") && !call.name.equals("fill"));
            }
            assertEquals("both sides carry a soft neutral reflection", 2, reflections.size());
            Call left = reflections.get(0), right = reflections.get(1);
            assertEquals(MusicBubbleGlassRecipe.LEFT_LIGHT, left.arguments[1]);
            assertEquals(MusicBubbleGlassRecipe.RIGHT_LIGHT, right.arguments[1]);
            assertEquals(0f, (float) left.arguments[2], .01f);
            assertEquals(116f, (float) left.arguments[3], .01f);
            assertEquals(270f, (float) left.arguments[4], .01f);
            assertEquals(810f, (float) right.arguments[2], .01f);
            assertEquals(69.6f, (float) right.arguments[3], .01f);
            assertEquals(160f, (float) right.arguments[4], .01f);
            assertEquals(22f, (float) left.arguments[5], .01f);
            assertEquals(22f, (float) right.arguments[5], .01f);
            assertTrue("inner light is additional to the final one-pixel rim", strokes.size() > 1);
            Call inner = strokes.get(0);
            assertEquals(1.5f, ((Box) inner.arguments[0]).left(), .01f);
            assertTrue((int) inner.arguments[1] >>> 24 > 0);
            assertTrue((int) inner.arguments[2] >>> 24 > 0);
            for (int i = 1; i < strokes.size() - 1; i++) {
                assertTrue("inner light remains within the box",
                        ((Box) strokes.get(i).arguments[0]).left() > 1);
                assertTrue("the light softens as it moves inward",
                        (int) strokes.get(i).arguments[1] >>> 24
                        <= (int) strokes.get(i - 1).arguments[1] >>> 24);
            }
            Call rim = strokes.get(strokes.size() - 1);
            assertEquals(.5f, ((Box) rim.arguments[0]).left(), .01f);
            assertEquals(MusicBubbleGlassRecipe.RIM_TOP, rim.arguments[1]);
            assertEquals(MusicBubbleGlassRecipe.RIM_BOTTOM, rim.arguments[2]);
        }
    }

    private record Call(String name, Object[] arguments) { }
}
