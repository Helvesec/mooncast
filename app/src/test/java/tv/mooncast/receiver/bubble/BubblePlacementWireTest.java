package tv.mooncast.receiver.bubble;

import static org.junit.Assert.*;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import org.junit.Test;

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
        assertSame(token, message.token);
    }

    @Test public void clearCarriesNoRegionAndCannotHaveTrailingFields() {
        assertNotNull(read(2, 100, 1, "tv.example.launcher", token));
        assertNull(read(2, 100, 1, "tv.example.launcher", token, 0));
    }

    @Test public void versionsPackagesTypesAndMissingFieldsAreRejected() {
        assertNull(read(1, 200, 2, "tv.example.launcher", token, 0, 0, 10000, 10000));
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
            @Override public int remaining() { return queue.size(); }
        });
    }
}
