package tv.mooncast.receiver.airplay;

import java.util.Locale;

/**
 * The name a sender gives its device, which is what ties the session it mirrors with to the
 * video it hands over on other connections. An iPhone writes it twice, and differently: in
 * the {@code deviceID} of the SETUP that opens its session, as six bytes in hexadecimal
 * with colons between them, and in the {@code X-Apple-Device-ID} header of every media
 * request, as {@code 0x} and the same six bytes without the colons (measured on
 * 16 November 2026). Nothing else the two carry is the same: the session name of the media
 * requests is not that of the session, and the address the connections come from is that of
 * a relay as often as that of the sender.
 *
 * <p>It is what the sender says of itself, and proves nothing. It is used to
 * leave a session that mirrors a screen open under what its own sender shows over it, where
 * anybody else's would close it; and to give the volume a sender sets on its session to the
 * video that same sender hands over. The host also uses it, with the client bundle and a
 * short window, to recognize successive music clips. Whoever claims another's identity can
 * set the volume of that other's video: less than taking its screen away, which anybody can.
 */
final class SenderDevice {
    private static final int HEX_DIGITS = 12;

    private SenderDevice() {}

    /**
     * The six bytes {@code written} names, as twelve lowercase hexadecimal digits; null when
     * it names none: nothing then says who the sender is.
     */
    static String of(Object written) {
        if (!(written instanceof String)) return null;
        String text = ((String) written).trim().toLowerCase(Locale.ROOT);
        boolean number = text.startsWith("0x");
        if (number) text = text.substring(2);
        StringBuilder digits = new StringBuilder(HEX_DIGITS);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ':' && !number) continue;
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!hex || digits.length() == HEX_DIGITS) return null;
            digits.append(c);
        }
        // A number may be written without the zeros it starts with. Not seen: the one
        // device measured starts with another digit.
        while (number && digits.length() > 0 && digits.length() < HEX_DIGITS) {
            digits.insert(0, '0');
        }
        if (digits.length() != HEX_DIGITS) return null;
        String device = digits.toString();
        // Six zeros are what a sender writes that has no name to give.
        return device.equals("000000000000") ? null : device;
    }

    /** True when both name a device, and the same one. */
    static boolean same(String one, String other) {
        return one != null && one.equals(other);
    }
}
