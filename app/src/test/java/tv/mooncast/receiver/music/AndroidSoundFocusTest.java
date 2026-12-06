package tv.mooncast.receiver.music;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.media.AudioAttributes;
import android.media.AudioManager;
import android.os.Handler;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.media.HandRunThread;

/** Exercises Android's ducking policy through the request and callback. */
public final class AndroidSoundFocusTest {
    private static final class Focus {
        final Object audio;
        final SharedFocus shared;

        Focus() throws Exception {
            AndroidBoundaries platform = new AndroidBoundaries(
                    AndroidSoundFocus.class.getName()::equals)
                    .replace("android.media.AudioAttributes$Builder", AttributesBuilder.class)
                    .replace("android.media.AudioFocusRequest$Builder", RequestBuilder.class)
                    .replace("android.media.AudioFocusRequest", Request.class)
                    .replace("android.media.AudioManager", Manager.class);
            Class<?> manager = platform.loadClass("android.media.AudioManager");
            Class<?> source = platform.loadClass(AndroidSoundFocus.class.getName());
            audio = manager.getConstructor().newInstance();
            SoundFocus.Platform adapter = (SoundFocus.Platform) source
                    .getConstructor(manager, Handler.class, ReceiverLog.class)
                    .newInstance(audio, null, ReceiverLog.NONE);
            shared = new SharedFocus(adapter, new HandRunThread());
            source.getMethod("tell", SharedFocus.class).invoke(adapter, shared);
        }

        Object request() throws Exception { return audio.getClass().getField("last").get(audio); }

        static void deliver(Object request, int change) throws Exception {
            request.getClass().getMethod("deliver", int.class).invoke(request, change);
        }

        static boolean flag(Object request, String name) throws Exception {
            return request.getClass().getField(name).getBoolean(request);
        }
    }

    @Test public void androidCanDuckTheReceiverAutomatically() throws Exception {
        Focus f = new Focus();
        assertTrue(f.shared.part().request());
        assertFalse(Focus.flag(f.request(), "pausesWhenDucked"));
    }

    @Test public void aDuckingNoticeDoesNotTriggerAFullTransientLoss() throws Exception {
        Focus f = new Focus();
        SharedFocus.Part part = f.shared.part();
        assertTrue(part.request());
        Focus.deliver(f.request(), AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK);
        assertTrue(part.canPlaySound());
        Focus.deliver(f.request(), AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
        assertFalse(part.canPlaySound());
    }

    public static final class Manager {
        public Request last;
        public int requestAudioFocus(Request wanted) {
            last = wanted;
            return AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        }

        public int abandonAudioFocusRequest(Request abandoned) {
            return AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        }
    }

    public static final class Request {
        public boolean pausesWhenDucked;
        public AudioManager.OnAudioFocusChangeListener listener;

        public void deliver(int change) { listener.onAudioFocusChange(change); }
    }

    public static final class RequestBuilder {
        private final Request request = new Request();

        public RequestBuilder(int gain) {}
        public RequestBuilder setAudioAttributes(AudioAttributes attributes) { return this; }
        public RequestBuilder setWillPauseWhenDucked(boolean value) {
            request.pausesWhenDucked = value;
            return this;
        }
        public RequestBuilder setOnAudioFocusChangeListener(
                AudioManager.OnAudioFocusChangeListener listener, Handler handler) {
            request.listener = listener;
            return this;
        }
        public Request build() { return request; }
    }

    public static final class AttributesBuilder {
        public AttributesBuilder setUsage(int usage) { return this; }
        public AttributesBuilder setContentType(int contentType) { return this; }
        public AudioAttributes build() { return null; }
    }
}
