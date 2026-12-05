package tv.mooncast.receiver.media;

import tv.mooncast.receiver.airplay.ReceiverLog;

/** The chosen speed of one video and the speed its engine last accepted. Main thread only. */
final class PlayerSpeed {
    private float speed = 1;
    /** Zero before the viewer makes an explicit choice. */
    private float chosen;
    private float appliedChoice;

    float current() { return speed; }

    float selection() { return chosen == 0 ? 1 : chosen; }

    void choose(float rate) { chosen = rate; }

    void apply(PlatformPlayer player, double senderRate, boolean canChoose, ReceiverLog log) {
        if (chosen == 0 || !canChoose) {
            apply(player, senderRate, log);
        } else if (apply(player, chosen, log)) {
            appliedChoice = chosen;
        } else {
            chosen = appliedChoice;
        }
    }

    /** Gives the engine the requested speed, unless it already plays at that speed. */
    boolean apply(PlatformPlayer player, double wantedRate, ReceiverLog log) {
        float wanted = (float) wantedRate;
        if (wanted == speed) return true;
        try {
            player.setSpeed(wanted);
            speed = wanted;
            return true;
        } catch (RuntimeException unsupported) {
            log.info("Player: speed " + wanted + " is not supported; playing at " + speed);
            return false;
        }
    }
}
