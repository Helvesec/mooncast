package tv.mooncast.receiver.bubble;

import static org.junit.Assert.*;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import org.junit.Test;
import tv.mooncast.receiver.card.BubbleRegion;

public class BubblePlacementWireTest {
    private final BubblePlacementRequests.Token token = new BubblePlacementRequestsTest.Token();

    @Test public void theVersionOneRequestUsesOnlyFourFixedPointEdges() {
        BubblePlacementWire.Message message = read(1, 200,
                1, "tv.example.launcher", token, 100, 200, 8000, 5000);
        assertNotNull(message);
        assertEquals(.01f, message.region.left, 0);
        assertEquals(.02f, message.region.top, 0);
        assertEquals(.8f, message.region.right, 0);
        assertEquals(.5f, message.region.bottom, 0);
        assertEquals(BubbleRegion.Shape.BUBBLE, message.region.shape);
        assertSame(token, message.token);
    }

    @Test public void clearCarriesNoRegionAndCannotHaveTrailingFields() {
        assertNotNull(read(2, 100, 1, "tv.example.launcher", token));
        assertNull(read(2, 100, 1, "tv.example.launcher", token, 0));
        assertNotNull(read(2, 100, 2, "tv.example.launcher", token));
        assertNull(read(2, 100, 2, "tv.example.launcher", token, 1));
    }

    @Test public void versionTwoTakesExactlyOneKnownShapeAfterTheEdges() {
        for (int shape : new int[] {0, 1}) {
            BubblePlacementWire.Message message = read(1, 200,
                    2, "tv.example.launcher", token, 100, 200, 8000, 5000, shape);
            assertNotNull(message);
            assertSame(token, message.token);
            assertEquals(.01f, message.region.left, 0);
            assertEquals(.5f, message.region.bottom, 0);
            assertEquals(shape == 0 ? BubbleRegion.Shape.BUBBLE : BubbleRegion.Shape.CARD,
                    message.region.shape);
        }
        assertNull(read(1, 200, 1, "tv.example.launcher", token, 0, 0, 8000, 5000, 1));
        assertNull(read(1, 200, 2, "tv.example.launcher", token, 0, 0, 8000, 5000));
        assertNull(read(1, 200, 2, "tv.example.launcher", token, 0, 0, 8000, 5000, -1));
        assertNull(read(1, 200, 2, "tv.example.launcher", token, 0, 0, 8000, 5000, 2));
        assertNull(read(1, 200, 2, "tv.example.launcher", token, 0, 0, 8000, 5000, 1, 0));
    }

    @Test public void aCardFrameProjectsTheExactFixedPointEdgesInward() {
        BubbleRegion card = read(1, 200, 2, "tv.example.launcher", token,
                2500, 1500, 5250, 6000, 1).region;
        assertEquals(528, card.widthAt(1920));
        assertEquals(324, card.heightAt(720));

        BubbleRegion betweenPixels = read(1, 200, 2, "tv.example.launcher", token,
                2501, 1501, 5250, 6000, 1).region;
        assertEquals(527, betweenPixels.widthAt(1920));
        assertEquals(323, betweenPixels.heightAt(720));

        BubbleRegion subpixel = read(1, 200, 2, "tv.example.launcher", token,
                2501, 1501, 2502, 1502, 1).region;
        assertEquals(0, subpixel.widthAt(1920));
        assertEquals(0, subpixel.heightAt(720));
    }

    @Test public void versionThreeLetsTheLauncherSupplyAndWithdrawTheCardFrame() throws Exception {
        BubbleRegion onLauncherFrame = read(1, 200,
                3, "tv.example.launcher", token, 2500, 1500, 5250, 6000, 1, 1).region;
        BubbleRegion ownFrame = read(1, 200,
                3, "tv.example.launcher", token, 2500, 1500, 5250, 6000, 1, 0).region;
        BubbleRegion versionTwo = read(1, 200,
                2, "tv.example.launcher", token, 2500, 1500, 5250, 6000, 1).region;
        var owner = BubbleRegion.class.getField("launcherFrame");
        assertTrue(owner.getBoolean(onLauncherFrame));
        assertFalse(owner.getBoolean(ownFrame));
        assertFalse(owner.getBoolean(versionTwo));
        assertEquals(BubbleRegion.Shape.CARD, onLauncherFrame.shape);
        assertEquals(versionTwo.widthAt(1920), onLauncherFrame.widthAt(1920));
        assertEquals(versionTwo.heightAt(1080), onLauncherFrame.heightAt(1080));
        BubblePlacementWire.Message clear = read(2, 100, 3, "tv.example.launcher", token);
        assertNotNull(clear);
        assertSame(token, clear.token);
        assertNull(clear.region);
    }

    @Test public void versionThreeKeepsTheCardLimitsAndRequiresAnExactFrameOwner() {
        assertNotNull(read(1, 200, 3, "tv.example.launcher", token, 0, 0, 10000, 10000, 0, 0));
        assertNotNull(read(1, 200, 3, "tv.example.launcher", token, 500, 500, 8500, 6750, 1, 1));
        assertNull(read(1, 200, 3, "tv.example.launcher", token, 500, 500, 8500, 6751, 1, 1));
        assertNull(read(1, 200, 3, "tv.example.launcher", token, 500, 500, 8501, 6000, 1, 1));
        assertNull(read(1, 200, 3, "tv.example.launcher", token, 0, 0, 5000, 5000, 0, 1));
        assertNull(read(1, 200, 3, "tv.example.launcher", token, 0, 0, 5000, 5000, 1, 2));
        assertNull(read(1, 200, 3, "tv.example.launcher", token, 0, 0, 5000, 5000, 1));
        assertNull(read(1, 200, 3, "tv.example.launcher", token, 0, 0, 5000, 5000, 1, 1, 0));
        assertNull(read(2, 100, 3, "tv.example.launcher", token, 1));
    }

    @Test public void aLauncherCannotRequestAFullScreenOrOversizedCard() {
        int[][] denied = {
                {0, 0, 10000, 10000}, {0, 4000, 10000, 6000}, {4000, 0, 6000, 10000},
                {500, 500, 8501, 6000}, {500, 500, 6000, 8501},
                {500, 500, 8500, 8500}, {500, 500, 8500, 6751}
        };
        for (int[] r : denied) {
            assertNull(Arrays.toString(r), read(1, 200,
                    2, "tv.example.launcher", token, r[0], r[1], r[2], r[3], 1));
        }
    }

    @Test public void boundedCardsAndFullScreenAreasForAnIntrinsicBubbleRemainValid() {
        assertNotNull(read(1, 200, 2, "tv.example.launcher", token, 500, 500, 8500, 6750, 1));
        assertNotNull(read(1, 200, 2, "tv.example.launcher", token, 500, 500, 6750, 8500, 1));
        assertNotNull(read(1, 200, 2, "tv.example.launcher", token, 5800, 1500, 9600, 6300, 1));
        assertNotNull(read(1, 200, 1, "tv.example.launcher", token, 0, 0, 10000, 10000));
        assertNotNull(read(1, 200, 2, "tv.example.launcher", token, 0, 0, 10000, 10000, 0));
    }

    @Test public void versionsPackagesTypesAndMissingFieldsAreRejected() {
        assertNull(read(1, 200, 3, "tv.example.launcher", token, 0, 0, 10000, 10000, 1));
        assertNull(read(3, 200, 1, "tv.example.launcher", token, 0, 0, 10000, 10000));
        assertNull(read(1, 200, "wrong type"));
        assertNull(read(1, 200, 1, "tv.example.launcher", token, 0, 0, 10000));
        for (String name : new String[] {"", "a..b", ".app", "app.", "1app", "app/other",
                "a".repeat(201)}) {
            assertNull(read(2, 100, 1, name, token));
        }
    }

    @Test public void oversizedPacketsAreNotReadAtAll() {
        BubblePlacementWire.Input untouched = new BubblePlacementWire.Input() {
            @Override public int integer() { throw new AssertionError("read oversized packet"); }
            @Override public String string() { throw new AssertionError("read oversized packet"); }
            @Override public BubblePlacementRequests.Token token() {
                throw new AssertionError("read oversized packet");
            }
            @Override public int remaining() { throw new AssertionError("read oversized packet"); }
        };
        assertNull(BubblePlacementWire.read(1, 1025, untouched));
        assertNull(BubblePlacementWire.read(1, -1, untouched));
    }

    @Test public void outsideEmptyOrReversedRegionsAreRejectedRatherThanClipped() {
        int[][] regions = {{-1, 0, 10000, 10000}, {0, -1, 10000, 10000},
                {0, 0, 10001, 10000}, {0, 0, 10000, 10001}, {1, 0, 1, 2},
                {0, 2, 1, 1}, {Integer.MIN_VALUE, 0, Integer.MAX_VALUE, 1}};
        for (int[] r : regions) {
            assertNull(read(1, 200, 1, "tv.example.launcher", token, r[0], r[1], r[2], r[3]));
        }
        assertNull(read(1, 200, 1, "tv.example.launcher", token, 0, 0, 10000, 10000, 3));
    }

    private BubblePlacementWire.Message read(int code, int bytes, Object... fields) {
        Deque<Object> queue = new ArrayDeque<>(Arrays.asList(fields));
        return BubblePlacementWire.read(code, bytes, new BubblePlacementWire.Input() {
            @Override public int integer() { return (Integer) queue.remove(); }
            @Override public String string() { return (String) queue.remove(); }
            @Override public BubblePlacementRequests.Token token() {
                return (BubblePlacementRequests.Token) queue.remove();
            }
            @Override public int remaining() { return queue.size() * Integer.BYTES; }
        });
    }
}
