package tv.mooncast.bench.bubble;

import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

/** Independent placement client for the emulator fixture. */
final class PlacementClient {
    static final String PACKAGE = "tv.mooncast.receiver";
    static final String SERVICE = PACKAGE + ".BubblePlacementService";
    static final String DESCRIPTOR = "tv.mooncast.receiver.bubble.IPlacementV1";
    static final int VERSION = 1;
    static final int VERSION_WITH_SHAPE = 2;
    static final int SHAPE_CARD = 1;
    static final int REQUEST = 1;
    static final int CLEAR = 2;

    private PlacementClient() { }

    static boolean send(IBinder service, String packageName, IBinder activityLifetime,
            int[] region, boolean card) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            data.writeInt(card ? VERSION_WITH_SHAPE : VERSION);
            data.writeString(packageName);
            data.writeStrongBinder(activityLifetime);
            if (region != null) {
                for (int edge : region) data.writeInt(edge);
                if (card) data.writeInt(SHAPE_CARD);
            }
            if (!service.transact(region == null ? CLEAR : REQUEST, data, reply, 0)) return false;
            reply.readException();
            return reply.readInt() == 1;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }
}
