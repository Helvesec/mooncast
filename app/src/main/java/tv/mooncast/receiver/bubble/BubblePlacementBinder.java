package tv.mooncast.receiver.bubble;

import android.app.AppOpsManager;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

/** Fixed-field Binder boundary: bounds and identity are checked on the calling Binder thread. */
public final class BubblePlacementBinder extends Binder {
    private final AppOpsManager appOps;
    private final BubblePlacementRequests requests;

    public BubblePlacementBinder(AppOpsManager appOps, BubblePlacementRequests requests) {
        this.appOps = appOps;
        this.requests = requests;
    }

    @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
            throws RemoteException {
        if (code == INTERFACE_TRANSACTION) {
            if (reply != null) reply.writeString(BubblePlacementWire.DESCRIPTOR);
            return true;
        }
        if (code != BubblePlacementWire.REQUEST && code != BubblePlacementWire.CLEAR) {
            return false;
        }
        int uid = Binder.getCallingUid();
        boolean accepted = false;
        // Check the whole parcel before even reading its interface token or any string.
        if (data.dataSize() <= BubblePlacementWire.MAX_BYTES && !data.hasFileDescriptors()) {
            try {
                data.enforceInterface(BubblePlacementWire.DESCRIPTOR);
                BubblePlacementWire.Message message = BubblePlacementWire.read(code,
                        data.dataSize(), new ParcelFields(data));
                if (message != null) {
                    appOps.checkPackage(uid, message.packageName);
                    accepted = code == BubblePlacementWire.REQUEST
                            ? requests.request(uid, message.packageName, message.token, message.region)
                            : requests.clear(uid, message.packageName, message.token);
                }
            } catch (RuntimeException malformedOrUnowned) {
                accepted = false;
            }
        }
        if (reply != null) {
            reply.writeNoException();
            reply.writeInt(accepted ? 1 : 0);
        }
        return true;
    }

    private static final class ParcelFields implements BubblePlacementWire.Input {
        private final Parcel parcel;
        ParcelFields(Parcel parcel) { this.parcel = parcel; }
        @Override public int integer() { return parcel.readInt(); }
        @Override public String string() { return parcel.readString(); }
        @Override public BubblePlacementRequests.Token token() {
            IBinder token = parcel.readStrongBinder();
            return token == null ? null : new ClientToken(token);
        }
        @Override public int remaining() { return parcel.dataAvail(); }
    }

    private static final class ClientToken implements BubblePlacementRequests.Token {
        private final IBinder binder;
        private IBinder.DeathRecipient recipient;
        ClientToken(IBinder binder) { this.binder = binder; }
        @Override public Object key() { return binder; }
        @Override public boolean isAlive() { return binder.isBinderAlive(); }
        @Override public boolean link(Runnable died) {
            recipient = died::run;
            try {
                binder.linkToDeath(recipient, 0);
                return true;
            } catch (RemoteException alreadyGone) {
                recipient = null;
                return false;
            }
        }
        @Override public void unlink(Runnable died) {
            if (recipient != null) {
                binder.unlinkToDeath(recipient, 0);
                recipient = null;
            }
        }
    }
}
