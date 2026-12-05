package tv.mooncast.receiver.protocol;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import tv.mooncast.receiver.MirrorMediaKeyExchange;

/** One connection's four-mode SAP exchange and authenticated key unwrap. */
public final class OpenPhairPlayMediaKeyExchange implements MirrorMediaKeyExchange {
    private static final byte[] M1 = hex("46504c590301010000000004020000bb");
    private static final byte[] M2_HEADER = hex("46504c5903010200000000820200");
    private static final byte[] M3_HEADER = hex("46504c590301030000000098008f1a9c");
    private static final byte[] M4_HEADER = hex("46504c590301040000000014");

    // The pinned APK emitted this SAP in two fresh helper processes.
    private static final byte[] RECEIVER_SAP = hex(
            "0001cc342a5e5b1a6773c20e21b8224df862481864ef810aae2e3703c8819c"
            + "23539de5f5d749bc5b7a266c496283ce7f03937ae1f616de0c15ff338cca"
            + "ffb09eaabbe40f5d5f558fb97f1731f8f7da60a0ec6579c33ea98312c3b6"
            + "7135a6694ff82305d9ba5c615fa254d2b1834583cee42d4426c835a7a5f6c"
            + "8421c0da3f1c7");

    private enum Stage { INITIAL, AWAITING_SENDER, AWAITING_KEY, FINISHED, CLOSED }

    private Stage stage = Stage.INITIAL;
    private int selectedMode = -1;
    private OpenPhairPlaySessionKeys.Result keys;
    private byte[] acceptedSenderRecord;
    private byte[] confirmationReply;

    @Override public byte[] acceptFpSetup(byte[] request) throws GeneralSecurityException {
        if (request == null) return fail("Missing FPLY request");
        if (stage == Stage.INITIAL) {
            selectedMode = modeForStart(request);
            if (selectedMode < 0) return fail("Invalid FairPlay start");
            stage = Stage.AWAITING_SENDER;
            return replyToStart();
        }
        if (stage == Stage.AWAITING_SENDER && isSelectedStart(request)) {
            return replyToStart();
        }
        if (stage == Stage.AWAITING_KEY && acceptedSenderRecord != null
                && MessageDigest.isEqual(acceptedSenderRecord, request)) {
            return confirmationReply.clone();
        }
        if (stage != Stage.AWAITING_SENDER || request.length != 164
                || !equalPrefixWithMode(M3_HEADER, request, 12, selectedMode)) {
            return fail("Invalid FairPlay sender record");
        }

        byte[] encrypted = Arrays.copyOfRange(request, 16, 144);
        byte[] sender = null;
        byte[] descriptor = null;
        byte[] expected = null;
        try {
            sender = OpenPhairPlayBlockTransform.decryptSap(encrypted, selectedMode);
            keys = OpenPhairPlaySessionKeys.derive(sender, RECEIVER_SAP, OpenPhairPlaySapHash::hash);
            descriptor = keys.descriptorKey();
            expected = OpenPhairPlayConfirmation.compute(descriptor);
            byte[] claimed = Arrays.copyOfRange(request, 144, 164);
            boolean accepted = MessageDigest.isEqual(expected, claimed);
            Arrays.fill(claimed, (byte) 0);
            if (!accepted) return fail("FairPlay confirmation failed");
            byte[] response = new byte[32];
            System.arraycopy(M4_HEADER, 0, response, 0, M4_HEADER.length);
            System.arraycopy(expected, 0, response, M4_HEADER.length, expected.length);
            acceptedSenderRecord = request.clone();
            confirmationReply = response.clone();
            stage = Stage.AWAITING_KEY;
            return response;
        } catch (RuntimeException invalid) {
            close();
            throw new GeneralSecurityException("FairPlay sender record failed", invalid);
        } finally {
            Arrays.fill(encrypted, (byte) 0);
            if (sender != null) Arrays.fill(sender, (byte) 0);
            if (descriptor != null) Arrays.fill(descriptor, (byte) 0);
            if (expected != null) Arrays.fill(expected, (byte) 0);
        }
    }

    private byte[] replyToStart() {
        byte[] encrypted = OpenPhairPlayBlockTransform.encryptSap(RECEIVER_SAP, selectedMode);
        byte[] response = new byte[M2_HEADER.length + encrypted.length];
        System.arraycopy(M2_HEADER, 0, response, 0, M2_HEADER.length);
        response[13] = (byte) selectedMode;
        System.arraycopy(encrypted, 0, response, M2_HEADER.length, encrypted.length);
        Arrays.fill(encrypted, (byte) 0);
        return response;
    }

    private static int modeForStart(byte[] request) {
        if (request.length != M1.length) return -1;
        int mode = request[14] & 0xff;
        return mode <= 3 && equalPrefixWithMode(M1, request, 14, mode) ? mode : -1;
    }

    private boolean isSelectedStart(byte[] request) {
        return request.length == M1.length
                && equalPrefixWithMode(M1, request, 14, selectedMode);
    }

    @Override public byte[] unwrapMediaKey(byte[] ekey) throws GeneralSecurityException {
        if (stage != Stage.AWAITING_KEY || keys == null) {
            return fail("FairPlay exchange is incomplete");
        }
        byte[] wrapping = keys.wrappingKey();
        byte[] descriptor = keys.descriptorKey();
        try {
            byte[] mediaKey = OpenPhairPlayEnvelope.unwrap(ekey, wrapping, descriptor);
            keys.close();
            keys = null;
            wipeConfirmationRetryState();
            stage = Stage.FINISHED;
            return mediaKey;
        } catch (GeneralSecurityException | RuntimeException invalid) {
            close();
            throw invalid;
        } finally {
            Arrays.fill(wrapping, (byte) 0);
            Arrays.fill(descriptor, (byte) 0);
        }
    }

    @Override public void close() {
        if (keys != null) keys.close();
        keys = null;
        wipeConfirmationRetryState();
        selectedMode = -1;
        stage = Stage.CLOSED;
    }

    private void wipeConfirmationRetryState() {
        if (acceptedSenderRecord != null) Arrays.fill(acceptedSenderRecord, (byte) 0);
        if (confirmationReply != null) Arrays.fill(confirmationReply, (byte) 0);
        acceptedSenderRecord = null;
        confirmationReply = null;
    }

    private byte[] fail(String reason) throws GeneralSecurityException {
        close();
        throw new GeneralSecurityException(reason);
    }

    private static boolean equalPrefixWithMode(byte[] prefix, byte[] buffer,
            int modeOffset, int mode) {
        int difference = 0;
        for (int i = 0; i < prefix.length; i++) {
            int expected = i == modeOffset ? mode : prefix[i] & 0xff;
            difference |= expected ^ (buffer[i] & 0xff);
        }
        return difference == 0;
    }

    private static byte[] hex(String encoded) {
        byte[] decoded = new byte[encoded.length() / 2];
        for (int i = 0; i < decoded.length; i++) {
            decoded[i] = (byte) ((Character.digit(encoded.charAt(2 * i), 16) << 4)
                    | Character.digit(encoded.charAt(2 * i + 1), 16));
        }
        return decoded;
    }
}
