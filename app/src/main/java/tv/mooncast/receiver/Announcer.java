package tv.mooncast.receiver;

import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.nsd.NsdManager;
import android.os.Handler;
import android.os.SystemClock;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import tv.mooncast.receiver.airplay.AirPlayReceiver;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * Announces the receiver core that listens, and announces it again when the network of the
 * device changed or the device woke up. Used from the main thread only; the system tells of
 * the network on the main thread as well.
 */
final class Announcer {
    private final ConnectivityManager connectivity;
    private final Handler main;
    private final ReceiverLog log;
    private final Runnable changed;
    private final Supplier<AirPlayReceiver> announced;
    private final BooleanSupplier servesASender;
    private final ServiceDiscovery discovery;
    private final RepublishGate republish = new RepublishGate();
    private final WakeGate wake = new WakeGate();
    private ConnectivityManager.NetworkCallback networkCallback;
    /** The service went away: what the system still tells is no longer heard. */
    private boolean closed;

    /**
     * @param changed run on the main thread when something the home screen and the
     *        notification say has changed
     * @param announced the receiver core that is announced, or null when none is
     * @param servesASender whether closing the receiver core now would cut a sender off
     */
    Announcer(NsdManager nsd, ConnectivityManager connectivity, Handler main, ReceiverLog log,
            Runnable changed, Supplier<AirPlayReceiver> announced,
            BooleanSupplier servesASender) {
        this.connectivity = connectivity;
        this.main = main;
        this.log = log;
        this.changed = changed;
        this.announced = announced;
        this.servesASender = servesASender;
        discovery = new ServiceDiscovery(nsd, main, log, changed);
    }

    /** Starts watching the network of the device. */
    void open() {
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override public void onLinkPropertiesChanged(Network network,
                    LinkProperties properties) {
                onNetwork(network + " " + properties.getInterfaceName() + " "
                        + properties.getLinkAddresses());
            }

            @Override public void onLost(Network network) {
                onNetwork(null);
            }
        };
        try {
            connectivity.registerDefaultNetworkCallback(networkCallback, main);
        } catch (RuntimeException refused) {
            // Nothing will tell when a network comes or goes: none is held to be missing.
            log.warn("Network changes cannot be watched", refused);
            networkCallback = null;
            return;
        }
        if (connectivity.getActiveNetwork() == null) onNetwork(null);
    }

    /** The service goes away: the network is no longer watched. */
    void close() {
        closed = true;
        if (networkCallback != null) connectivity.unregisterNetworkCallback(networkCallback);
    }

    /**
     * The network of the device changed, or went ({@code description} is then null). The home
     * screen and the notification follow in both cases: a receiver announced on a network
     * that is gone is not one a sender can find.
     */
    private void onNetwork(String description) {
        RepublishGate.Change change = republish.onNetwork(description);
        if (closed || change == RepublishGate.Change.NONE) return;
        if (change == RepublishGate.Change.LOST) {
            log.info("The device has no network: senders cannot find the receiver until one"
                    + " is back");
        } else {
            AirPlayReceiver current = announced.get();
            if (current != null) {
                log.info("The network changed: announcing the receiver again");
                announce(current);
            }
        }
        changed.run();
    }

    /** The display starts being watched, and is on or off; see {@link WakeGate#onWatched}. */
    void onWatched(boolean displayOn) {
        wake.onWatched(displayOn);
    }

    /** The display of the device went off. */
    void onSleep() {
        wake.onSleep();
    }

    /**
     * The display came back on. A device that slept is announced afresh, so that senders
     * find it again without waiting; see {@link WakeGate} for when it is not.
     */
    void onWake() {
        boolean afresh = wake.onWake(SystemClock.elapsedRealtime(), republish.connected(),
                servesASender.getAsBoolean());
        AirPlayReceiver current = announced.get();
        if (closed || !afresh || current == null) return;
        log.info("The device woke up: announcing the receiver again");
        announce(current);
        changed.run();
    }

    /** Announces {@code listening}, after withdrawing what was announced before. */
    void announce(AirPlayReceiver listening) {
        wake.onAnnounced(SystemClock.elapsedRealtime());
        discovery.publish(listening.info(), listening.port());
    }

    /** Withdraws what is announced. */
    void withdraw() {
        discovery.withdraw();
    }

    /** What became of the records; see {@link ServiceDiscovery#announcement}. */
    Announcement announcement() {
        return discovery.announcement();
    }

    /** Whether the device has a network, as last told. */
    boolean connected() {
        return republish.connected();
    }
}
