package tv.mooncast.receiver.bubble;

import static org.junit.Assert.*;

import android.os.RemoteException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;
import tv.mooncast.receiver.card.BubbleRegion;

/** Executes the unchanged Binder adapter with recording Android transport boundaries. */
public class BubblePlacementBinderBoundaryTest {
    private static final String OWNER = "tv.example.launcher";

    @Test public void theCapturedBinderUidOwnsBothReceptionAndDelayedApplication() throws Exception {
        Fixture f = new Fixture();
        Object input = f.request();
        Object reply = f.parcel();
        assertTrue(f.transact(1, input, reply));
        assertEquals(1, f.answer(reply));
        assertEquals(7, f.appOpsType.getField("lastUid").getInt(f.appOps));
        f.binderType.getField("uid").setInt(null, 99);
        f.deliver();
        assertNotNull(f.shown);
        assertTrue(f.queriedUids.stream().allMatch(uid -> uid == 7));
        assertEquals(1, f.binderType.getField("links").getInt(f.token));
        f.requests.close();
        assertEquals(0, f.binderType.getField("links").getInt(f.token));
    }

    @Test public void oversizeAndFileDescriptorsAreRefusedBeforeReadingFields() throws Exception {
        for (boolean fd : new boolean[] {false, true}) {
            Fixture f = new Fixture();
            Object input = f.request();
            if (fd) f.parcelType.getField("hasFd").setBoolean(input, true);
            else f.parcelType.getField("bytes").setInt(input, 1025);
            Object reply = f.parcel();
            assertTrue(f.transact(1, input, reply));
            assertEquals(0, f.answer(reply));
            assertEquals(0, f.parcelType.getField("reads").getInt(input));
            assertEquals(0, f.appOpsType.getField("calls").getInt(f.appOps));
            assertTrue(f.queue.isEmpty());
        }
    }

    @Test public void appOpsRejectionAndMalformedParcelsCannotScheduleWork() throws Exception {
        for (int condition = 0; condition < 4; condition++) {
            Fixture f = new Fixture();
            Object input = f.request();
            if (condition == 0) f.appOpsType.getField("allowed").setBoolean(f.appOps, false);
            if (condition == 1) f.parcelType.getField("malformed").setBoolean(input, true);
            if (condition == 2) f.fields(input).add(55);
            if (condition == 3) f.fields(input).set(0, "another.interface");
            Object reply = f.parcel();
            assertTrue(f.transact(1, input, reply));
            assertEquals(0, f.answer(reply));
            assertTrue(f.queue.isEmpty());
            assertNull(f.shown);
        }
    }

    @Test public void unknownTransactionsNeverDecodeOrCallDefaultBinderHandlers() throws Exception {
        Fixture f = new Fixture();
        Object input = f.request();
        assertFalse(f.transact(99, input, f.parcel()));
        assertEquals(0, f.parcelType.getField("reads").getInt(input));
        assertEquals(0, f.appOpsType.getField("calls").getInt(f.appOps));
        assertTrue(f.queue.isEmpty());
    }

    @Test public void theSameRemoteTokenCanWithdrawAfterPauseAndUnlinksItsRecipient()
            throws Exception {
        Fixture f = new Fixture();
        assertTrue(f.transact(1, f.request(), f.parcel()));
        f.deliver();
        assertNotNull(f.shown);
        f.home = false;
        Object reply = f.parcel();
        assertTrue(f.transact(2, f.parcel(BubblePlacementWire.DESCRIPTOR, 1, OWNER, f.token),
                reply));
        assertEquals(1, f.answer(reply));
        f.deliver();
        assertNull(f.shown);
        assertEquals(0, f.binderType.getField("links").getInt(f.token));
        assertNull(f.binderType.getField("recipient").get(f.token));
    }

    @Test public void aVersionTwoRequestUsesTheSameAuthorityAndTokenAsVersionOne()
            throws Exception {
        Fixture f = new Fixture();
        Object truncated = f.parcel(BubblePlacementWire.DESCRIPTOR, 2, OWNER, f.token,
                0, 0, 8000, 5000);
        Object ignored = f.parcel();
        assertTrue(f.transact(1, truncated, ignored));
        assertEquals(0, f.answer(ignored));
        assertTrue(f.queue.isEmpty());

        Object request = f.parcel(BubblePlacementWire.DESCRIPTOR, 2, OWNER, f.token,
                0, 0, 8000, 5000, 1);
        Object queued = f.parcel();
        assertTrue(f.transact(1, request, queued));
        assertEquals(1, f.answer(queued));
        f.deliver();
        assertNotNull(f.shown);
        assertEquals(BubbleRegion.Shape.CARD, f.shown.shape);
        assertTrue(f.queriedUids.stream().allMatch(uid -> uid == 7));

        Object withdrawn = f.parcel();
        assertTrue(f.transact(2, f.parcel(BubblePlacementWire.DESCRIPTOR, 1, OWNER, f.token),
                withdrawn));
        assertEquals(1, f.answer(withdrawn));
        f.deliver();
        assertNull(f.shown);
    }

    public interface RemoteToken {
        boolean isBinderAlive();
        void linkToDeath(Death died, int flags) throws RemoteException;
        boolean unlinkToDeath(Death died, int flags);
    }
    public interface Death { void binderDied(); }

    public static class RecordingBinder implements RemoteToken {
        public static int uid;
        public int links;
        public Death recipient;
        public static int getCallingUid() { return uid; }
        @Override public boolean isBinderAlive() { return true; }
        @Override public void linkToDeath(Death died, int flags) { recipient = died; links++; }
        @Override public boolean unlinkToDeath(Death died, int flags) {
            assertSame(recipient, died);
            recipient = null;
            links--;
            return true;
        }
    }

    public static class RecordingAppOps {
        public boolean allowed = true;
        public int calls, lastUid;
        public void checkPackage(int uid, String name) {
            calls++;
            lastUid = uid;
            if (!allowed || uid != 7 || !OWNER.equals(name)) throw new SecurityException();
        }
    }

    public static class RecordingParcel {
        public List<Object> fields = new ArrayList<>();
        public List<Object> output = new ArrayList<>();
        public int cursor, reads, bytes = 200;
        public boolean hasFd, malformed;
        public int dataSize() { return bytes; }
        public boolean hasFileDescriptors() { return hasFd; }
        public void enforceInterface(String descriptor) {
            if (!descriptor.equals(readString())) throw new SecurityException();
        }
        private Object read() {
            reads++;
            if (malformed) throw new IllegalStateException();
            return fields.get(cursor++);
        }
        public String readString() { return (String) read(); }
        public int readInt() { return dataAvail() == 0 ? 0 : (Integer) read(); }
        public RemoteToken readStrongBinder() { return (RemoteToken) read(); }
        public int dataAvail() { return (fields.size() - cursor) * 4; }
        public void writeString(String value) { output.add(value); }
        public void writeNoException() { output.add("no exception"); }
        public void writeInt(int value) { output.add(value); }
    }

    private static final class Fixture {
        final AndroidBoundaries loader = new AndroidBoundaries(name ->
                name.equals(BubblePlacementBinder.class.getName())
                        || name.startsWith(BubblePlacementBinder.class.getName() + "$"))
                .replace("android.os.Binder", RecordingBinder.class)
                .replace("android.os.Parcel", RecordingParcel.class)
                .replace("android.app.AppOpsManager", RecordingAppOps.class)
                .replace("android.os.IBinder", RemoteToken.class)
                .replace("android.os.IBinder$DeathRecipient", Death.class);
        final Class<?> binderType = loader.loadClass("android.os.Binder");
        final Class<?> parcelType = loader.loadClass("android.os.Parcel");
        final Class<?> appOpsType = loader.loadClass("android.app.AppOpsManager");
        final List<Runnable> queue = new ArrayList<>();
        final List<Integer> queriedUids = new ArrayList<>();
        boolean home = true;
        BubbleRegion shown;
        final BubblePlacementRequests requests = new BubblePlacementRequests(
                new BubblePlacementRequests.Authority() {
                    @Override public boolean owns(int uid, String name) {
                        queriedUids.add(uid);
                        return uid == 7 && OWNER.equals(name);
                    }
                    @Override public boolean isCurrentHome(int uid, String name) {
                        queriedUids.add(uid);
                        return home;
                    }
                }, new BubblePlacementRequests.Queue() {
                    @Override public void postDelayed(Runnable task, long delay) { queue.add(task); }
                    @Override public void remove(Runnable task) { queue.remove(task); }
                }, () -> 0, region -> shown = region);
        final Object appOps = appOpsType.getConstructor().newInstance();
        final Object token = binderType.getConstructor().newInstance();
        final Object adapter;
        final Method transact;

        Fixture() throws Exception {
            binderType.getField("uid").setInt(null, 7);
            Class<?> type = loader.loadClass(BubblePlacementBinder.class.getName());
            adapter = type.getConstructor(appOpsType, BubblePlacementRequests.class)
                    .newInstance(appOps, requests);
            transact = type.getDeclaredMethod("onTransact", int.class, parcelType, parcelType,
                    int.class);
            transact.setAccessible(true);
        }
        Object request() throws Exception {
            return parcel(BubblePlacementWire.DESCRIPTOR, 1, OWNER, token, 0, 0, 8000, 5000);
        }
        Object parcel(Object... values) throws Exception {
            Object result = parcelType.getConstructor().newInstance();
            fields(result).addAll(Arrays.asList(values));
            return result;
        }
        @SuppressWarnings("unchecked") List<Object> fields(Object parcel) throws Exception {
            return (List<Object>) parcelType.getField("fields").get(parcel);
        }
        @SuppressWarnings("unchecked") int answer(Object reply) throws Exception {
            List<Object> out = (List<Object>) parcelType.getField("output").get(reply);
            assertEquals("no exception", out.get(0));
            return (Integer) out.get(1);
        }
        boolean transact(int code, Object data, Object reply) throws Exception {
            return (Boolean) transact.invoke(adapter, code, data, reply, 0);
        }
        void deliver() { while (!queue.isEmpty()) queue.remove(0).run(); }
    }
}
