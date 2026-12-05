package tv.mooncast.receiver.harness;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import tv.mooncast.receiver.media.AlacDecoder;
import tv.mooncast.receiver.media.AlacException;

/**
 * Decodes the ALAC frames of a recorded session ({@code audio.frames}) to a WAV file, so the
 * sound a real sender delivered can be listened to and measured.
 */
public final class AlacToWav {
    private AlacToWav() {}

    public static void main(String[] args) throws Exception {
        File session = new File(args[0]);
        int samplesPerFrame = args.length > 1 ? Integer.parseInt(args[1]) : 352;
        int sampleRate = args.length > 2 ? Integer.parseInt(args[2]) : 44100;
        AlacDecoder decoder = new AlacDecoder(
                AlacDecoder.standard(samplesPerFrame, 2, sampleRate));
        short[] pcm = new short[samplesPerFrame * 2];
        ByteArrayOutputStream sound = new ByteArrayOutputStream();
        int decoded = 0;
        int refused = 0;
        int lost = 0;
        try (DataInputStream in = new DataInputStream(
                new FileInputStream(new File(session, "audio.frames")))) {
            while (true) {
                int length;
                try {
                    length = in.readInt();
                } catch (EOFException end) {
                    break;
                }
                int frames = samplesPerFrame;
                if (length < 0) {
                    lost++;
                    java.util.Arrays.fill(pcm, (short) 0);
                } else {
                    byte[] packet = new byte[length];
                    try {
                        in.readFully(packet);
                    } catch (EOFException cutShort) {
                        // A recording still being written ends inside its last frame.
                        break;
                    }
                    try {
                        frames = decoder.decode(packet, 0, length, pcm);
                        decoded++;
                    } catch (AlacException refusedPacket) {
                        refused++;
                        java.util.Arrays.fill(pcm, (short) 0);
                    }
                }
                ByteBuffer bytes = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN);
                for (int i = 0; i < frames * 2; i++) bytes.putShort(pcm[i]);
                sound.write(bytes.array());
            }
        }
        byte[] data = sound.toByteArray();
        ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        header.put("RIFF".getBytes()).putInt(36 + data.length).put("WAVEfmt ".getBytes())
                .putInt(16).putShort((short) 1).putShort((short) 2).putInt(sampleRate)
                .putInt(sampleRate * 4).putShort((short) 4).putShort((short) 16)
                .put("data".getBytes()).putInt(data.length);
        try (FileOutputStream out = new FileOutputStream(new File(session, "audio.wav"))) {
            out.write(header.array());
            out.write(data);
        }
        System.out.println(decoded + " packets decoded, " + refused + " refused, " + lost
                + " lost, " + data.length / 4 / (double) sampleRate + " s");
    }
}
