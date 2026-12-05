package tv.mooncast.receiver;

/**
 * Who may send to the receiver. The app has no setting for it, by decision: it has one
 * rule, that a device the receiver does not know is shown a code on screen when it comes,
 * enters it, and is remembered from then on. The receiver core serves that rule when asked
 * to ({@link tv.mooncast.receiver.airplay.ReceiverConfig.Builder#requirePairingCode}).
 */
final class AccessRule {
    /**
     * Whether the app asks the core to require the code of every device it does not know.
     *
     * <p>It does. Seen on 16 November 2026 with an iPhone under iOS 27, on the JVM receiver
     * of a bench and then on the app in an emulator: the iPhone read flags {@code 0x204},
     * asked for the code before any other request, and paired by it (the three requests of
     * the code, in the variant the log names: counted key, generator unpadded, key sealed as
     * message 1); a video handed over by its address, music and the mirror of its screen
     * were then served with the code required; and it came back without a code after the
     * JVM receiver and the process of the app were started again.
     *
     * <p>Not seen: a Mac as the sender; a real sender answered 470 (the iPhone asked for
     * the code before it was refused anything); an iPhone that had used this same receiver
     * without a code before; a television. A device that came without a code before this
     * rule is not known to the receiver, whatever it was let do then, and is shown the code
     * once.
     *
     * <p>A bench imposes the one or the other for a trial ({@code bench/emulator/install.sh
     * --require-code} or {@code --no-require-code}). What it imposes is remembered nowhere,
     * the app having no setting, and falls with the process of the app: started again by
     * the system, the receiver follows this rule.
     */
    static final boolean CODE_REQUIRED = true;

    /**
     * What a start of the receiver core asks for: the rule, unless a bench imposes the one
     * or the other for a trial ({@code imposed} is null when it imposes neither).
     */
    static boolean codeRequired(Boolean imposed) {
        return imposed == null ? CODE_REQUIRED : imposed;
    }

    /**
     * What the journal says each time a receiver core is started, of what that core
     * requires and of who decided it; {@code imposed} as for {@link #codeRequired}.
     */
    static String told(Boolean imposed) {
        return "Access: " + (codeRequired(imposed)
                ? "the code is required of every device not known"
                : "no code is required of any device")
                + (imposed == null ? " (the rule of the app)" : " (imposed by a bench)");
    }

    private AccessRule() {}
}
