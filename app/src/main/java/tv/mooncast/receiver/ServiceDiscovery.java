package tv.mooncast.receiver;

import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Handler;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tv.mooncast.receiver.airplay.ReceiverInfo;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * Announces the receiver on the local network: the two DNS-SD records senders browse for, both
 * pointing at the control port. It keeps what the system answered for them in an
 * {@link Announcement}, asks again for an announcement the system refused or never answered,
 * and tells its owner each time what is known has changed. Used from the main thread only;
 * the system answers on a thread of its own, and each answer is passed to the main thread.
 */
final class ServiceDiscovery {
    private final NsdManager nsd;
    private final Handler main;
    private final ReceiverLog log;
    private final Runnable changed;
    private final Announcement announcement = new Announcement();
    private final List<NsdManager.RegistrationListener> announced = new ArrayList<>();
    private final Runnable askAgain = this::askAgain;
    private final Runnable answerLimit = this::onAnswerLimit;
    /** What is announced, to ask for it again; null when nothing is. */
    private ReceiverInfo info;
    private int port;
    private int attempt;

    /** @param changed run on the main thread when an answer changed the announcement */
    ServiceDiscovery(NsdManager nsd, Handler main, ReceiverLog log, Runnable changed) {
        this.nsd = nsd;
        this.main = main;
        this.log = log;
        this.changed = changed;
    }

    /** What became of the records; read on the main thread. */
    Announcement announcement() {
        return announcement;
    }

    /** Announces the records, after withdrawing the ones announced before. */
    void publish(ReceiverInfo info, int port) {
        unregister();
        this.info = info;
        this.port = port;
        attempt = announcement.begin(port);
        register(Announcement.Record.SCREEN, info.airPlayInstanceName(), info.airPlayTxt());
        register(Announcement.Record.SOUND, info.raopInstanceName(), info.raopTxt());
        main.postDelayed(answerLimit, Announcement.ANSWER_LIMIT_MS);
    }

    void withdraw() {
        unregister();
        info = null;
        announcement.withdraw();
    }

    private void unregister() {
        main.removeCallbacks(askAgain);
        main.removeCallbacks(answerLimit);
        for (NsdManager.RegistrationListener listener : announced) {
            try {
                nsd.unregisterService(listener);
            } catch (IllegalArgumentException neverRegistered) {
                // Its registration had failed; there is nothing to withdraw.
            }
        }
        announced.clear();
    }

    private void register(Announcement.Record record, String name, Map<String, String> txt) {
        int asked = attempt;
        int onPort = port;
        String type = record.serviceType;
        // A listener stands for one registration and cannot be used for another.
        NsdManager.RegistrationListener listener = new NsdManager.RegistrationListener() {
            @Override public void onServiceRegistered(NsdServiceInfo registered) {
                String registeredName = registered.getServiceName();
                main.post(() -> onRegistered(asked, record, onPort, name, registeredName));
            }

            @Override public void onRegistrationFailed(NsdServiceInfo failed, int errorCode) {
                main.post(() -> {
                    log.warn("Could not announce " + type + " (error " + errorCode + ")", null);
                    after(announcement.onRefused(asked, record, errorCode));
                });
            }

            @Override public void onServiceUnregistered(NsdServiceInfo withdrawn) {}

            @Override public void onUnregistrationFailed(NsdServiceInfo failed, int errorCode) {
                log.warn("Could not withdraw " + type + " (error " + errorCode + ")", null);
            }
        };
        try {
            NsdServiceInfo service = new NsdServiceInfo();
            service.setServiceName(name);
            service.setServiceType(type);
            service.setPort(port);
            for (Map.Entry<String, String> entry : txt.entrySet()) {
                service.setAttribute(entry.getKey(), entry.getValue());
            }
            nsd.registerService(service, NsdManager.PROTOCOL_DNS_SD, listener);
            announced.add(listener);
        } catch (RuntimeException notTaken) {
            log.warn("Could not announce " + type, null);
            // Told as an answer would be, after the caller has finished asking.
            main.post(() -> after(
                    announcement.onRefused(asked, record, Announcement.NOT_TAKEN)));
        }
    }

    /** Applies a registration callback on the main thread. */
    void onRegistered(int asked, Announcement.Record record, int onPort, String requestedName,
            String registeredName) {
        log.info("Announced " + record.serviceType + " on port " + onPort
                + (registeredName.equals(requestedName) ? "" : " (renamed by the system)"));
        after(announcement.onRegistered(asked, record, registeredName));
    }

    private void onAnswerLimit() {
        long retry = announcement.onAnswerLimit(attempt);
        if (retry == Announcement.NO_RETRY) return;
        log.warn("The system did not answer for " + announcement.refusedRecord().serviceType
                + " within " + Announcement.ANSWER_LIMIT_MS / 1000 + " s", null);
        after(retry);
    }

    /**
     * An answer was taken: asks again later if it calls for it, or no longer when the system
     * answered late for records it had been given up on, and tells the owner.
     */
    private void after(long retryMs) {
        if (retryMs == Announcement.CALL_OFF) {
            log.info("The system answered late: the receiver is announced, and is not asked"
                    + " for again");
            main.removeCallbacks(askAgain);
        } else if (retryMs != Announcement.NO_RETRY) {
            log.info("The receiver is announced again in " + retryMs / 1000 + " s");
            main.removeCallbacks(askAgain);
            main.postDelayed(askAgain, retryMs);
        }
        changed.run();
    }

    private void askAgain() {
        if (info == null) return;
        publish(info, port);
        changed.run();
    }
}
