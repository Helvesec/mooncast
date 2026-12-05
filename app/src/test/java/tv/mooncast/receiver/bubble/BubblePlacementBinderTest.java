package tv.mooncast.receiver.bubble;

import static org.junit.Assert.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;

/** Android stubs cannot execute Binder; these hold its bounded Parcel and UID ordering. */
public class BubblePlacementBinderTest {
    @Test public void parcelBoundsAndFileDescriptorsAreCheckedBeforeDecoding() throws Exception {
        String source = source();
        int size = source.indexOf("data.dataSize() <= BubblePlacementWire.MAX_BYTES");
        int descriptors = source.indexOf("!data.hasFileDescriptors()");
        int decode = source.indexOf("data.enforceInterface(");
        assertTrue(size >= 0 && size < decode);
        assertTrue(descriptors > size && descriptors < decode);
        assertFalse(source.contains("readBundle("));
        assertFalse(source.contains("readParcelable("));
    }

    @Test public void binderUidAndPackageOwnershipAreEstablishedBeforeTheQueuedDecision()
            throws Exception {
        String source = source();
        int uid = source.indexOf("int uid = Binder.getCallingUid()");
        int owns = source.indexOf("appOps.checkPackage(uid, message.packageName)");
        int request = source.indexOf("requests.request(uid, message.packageName");
        int clear = source.indexOf("requests.clear(uid, message.packageName");
        assertTrue(uid >= 0 && owns > uid && request > owns && clear > owns);
        assertEquals(1, source.split("getCallingUid\\(", -1).length - 1);
    }

    @Test public void unknownTransactionsNeverReachTheDefaultBinderHandlers() throws Exception {
        String source = source();
        int unknown = source.indexOf("code != BubblePlacementWire.REQUEST");
        int rejected = source.indexOf("return false;", unknown);
        int uid = source.indexOf("Binder.getCallingUid()");
        assertTrue(unknown >= 0 && rejected > unknown && rejected < uid);
        assertFalse(source.contains("super.onTransact("));
        assertTrue(source.contains("code != BubblePlacementWire.CLEAR"));
    }

    private static String source() throws Exception {
        return new String(Files.readAllBytes(Path.of("src/main/java/tv/mooncast/receiver/bubble/"
                + "BubblePlacementBinder.java")), StandardCharsets.UTF_8);
    }
}
