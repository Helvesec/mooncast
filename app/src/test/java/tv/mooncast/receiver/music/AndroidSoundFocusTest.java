package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.media.AudioAttributes;
import android.media.AudioManager;
import android.os.Handler;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.media.HandRunThread;

/** Exercises the Android request and the callbacks bound to that particular request. */
public final class AndroidSoundFocusTest {
    private static final class Focus {
        final Object audio;
        final Object handler;
        final HandRunThread main = new HandRunThread();
        final SharedFocus shared;

        Focus(int answer) throws Exception {
            String adapterName = AndroidSoundFocus.class.getName();
            AndroidBoundaries platform = new AndroidBoundaries(
                    name -> name.equals(adapterName) || name.startsWith(adapterName + "$"))
                    .replace("android.media.AudioAttributes$Builder", AttributesBuilder.class)
                    .replace("android.media.AudioFocusRequest$Builder", RequestBuilder.class)
                    .replace("android.media.AudioFocusRequest", Request.class)
                    .replace("android.media.AudioManager", Manager.class)
                    .replace("android.os.Handler", Callbacks.class);
            Class<?> manager = platform.loadClass("android.media.AudioManager");
            Class<?> handlerType = platform.loadClass(Handler.class.getName());
            Class<?> source = platform.loadClass(adapterName);
            audio = manager.getConstructor(int.class).newInstance(answer);
            handler = handlerType.getConstructor(HandRunThread.class).newInstance(main);
            SoundFocus.Platform adapter = (SoundFocus.Platform) source
                    .getConstructor(manager, handlerType, ReceiverLog.class)
                    .newInstance(audio, handler, ReceiverLog.NONE);
            shared = new SharedFocus(adapter, main);
            source.getMethod("tell", SharedFocus.class).invoke(adapter, shared);
        }

        Object request() throws Exception { return audio.getClass().getField("last").get(audio); }

        Runnable dequeuedRetry() throws Exception {
            return (Runnable) handler.getClass().getField("lastPosted").get(handler);
        }

        int count(String name) throws Exception { return audio.getClass().getField(name).getInt(audio); }

        void answer(int code) throws Exception { audio.getClass().getField("answer").setInt(audio, code); }

        static void deliver(Object request, int change) throws Exception {
            request.getClass().getMethod("deliver", int.class).invoke(request, change);
        }

        static boolean flag(Object request, String name) throws Exception {
            return request.getClass().getField(name).getBoolean(request);
        }
    }

    @Test public void androidCanDuckTheReceiverAutomatically() throws Exception {
        Focus f = new Focus(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        assertTrue(f.shared.part().request());
        assertFalse(Focus.flag(f.request(), "pausesWhenDucked"));
    }

    @Test public void aDuckingNoticeDoesNotTriggerAFullTransientLoss() throws Exception {
        Focus f = new Focus(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        SharedFocus.Part part = f.shared.part();
        assertTrue(part.request());
        Focus.deliver(f.request(), AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK);
        assertTrue(part.canPlaySound());
        Focus.deliver(f.request(), AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
        assertFalse(part.canPlaySound());
    }

    @Test public void aDelayedGrantMakesEveryWaitingShareAudibleOnGain() throws Exception {
        Focus f = new Focus(AudioManager.AUDIOFOCUS_REQUEST_DELAYED);
        SharedFocus.Part music = f.shared.part();
        SharedFocus.Part address = f.shared.part();
        assertTrue(music.request());
        assertTrue(Focus.flag(f.request(), "acceptsDelay"));
        assertTrue(address.request());
        assertEquals(1, f.count("requests"));
        assertFalse(music.canPlaySound());
        assertFalse(address.canPlaySound());
        Focus.deliver(f.request(), AudioManager.AUDIOFOCUS_GAIN);
        assertTrue(music.canPlaySound());
        assertTrue(address.canPlaySound());
        music.abandon();
        assertEquals(0, f.count("abandons"));
        address.abandon();
        assertEquals(1, f.count("abandons"));
    }

    @Test public void aCancelledRequestCannotUnmuteItsSuccessorWithALateGain() throws Exception {
        Focus f = new Focus(AudioManager.AUDIOFOCUS_REQUEST_DELAYED);
        SharedFocus.Part music = f.shared.part();
        music.request();
        Object cancelled = f.request();
        music.abandon();
        assertEquals(1, f.count("abandons"));
        music.request();
        Object successor = f.request();
        assertNotSame(cancelled, successor);
        Focus.deliver(cancelled, AudioManager.AUDIOFOCUS_GAIN);
        assertFalse(music.canPlaySound());
        Focus.deliver(successor, AudioManager.AUDIOFOCUS_GAIN);
        assertTrue(music.canPlaySound());
    }

    @Test public void aPermanentLossUnregistersTheAndroidListenerBeforeAnArrivalCanReclaim()
            throws Exception {
        Focus f = new Focus(AudioManager.AUDIOFOCUS_REQUEST_DELAYED);
        SharedFocus.Part music = f.shared.part();
        music.beginArrival();
        assertTrue(music.request());
        Object before = f.request();
        Focus.deliver(before, AudioManager.AUDIOFOCUS_GAIN);
        assertTrue(music.canPlaySound());
        Focus.deliver(before, AudioManager.AUDIOFOCUS_LOSS);
        assertEquals(1, f.count("abandons"));
        f.shared.screenInFront(true);
        assertEquals(2, f.count("requests"));
        assertNotSame(before, f.request());
        Focus.deliver(before, AudioManager.AUDIOFOCUS_GAIN);
        assertFalse(music.canPlaySound());
        Focus.deliver(f.request(), AudioManager.AUDIOFOCUS_GAIN);
        assertTrue(music.canPlaySound());
    }

    @Test public void aHardRefusalUnregistersTheRejectedAndroidListener() throws Exception {
        Focus f = new Focus(AudioManager.AUDIOFOCUS_REQUEST_FAILED);
        SharedFocus.Part music = f.shared.part();
        music.request();
        assertEquals(1, f.count("abandons"));
        Focus.deliver(f.request(), AudioManager.AUDIOFOCUS_GAIN);
        assertFalse(music.canPlaySound());
    }

    @Test public void aHardRefusalIsRetriedForAnOpenStreamWithoutANewPlayRequest() throws Exception {
        Focus f = new Focus(AudioManager.AUDIOFOCUS_REQUEST_FAILED);
        SharedFocus.Part part = f.shared.part();
        List<Boolean> silence = new ArrayList<>();
        SoundFocus sound = new SoundFocus(part, new SoundFocus.Sound() {
            @Override public void silence(boolean silenced) { silence.add(silenced); }
            @Override public void end() { throw new AssertionError("no granted focus was lost"); }
        });
        part.tell(sound);
        sound.onSoundOpened();
        assertEquals(List.of(true), silence);
        f.main.pass(10_000);
        assertTrue(f.count("requests") > 1);
        assertFalse(sound.canPlaySound());
        f.answer(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        f.main.pass(10_000);
        assertTrue(sound.canPlaySound());
        assertEquals(List.of(true, false), silence);
        assertEquals(0, f.main.pendingTasks());
    }

    @Test public void aDelayedRequestPromotedWithoutACallbackCanBeConfirmedWithItsSameIdentity()
            throws Exception {
        Focus f = new Focus(AudioManager.AUDIOFOCUS_REQUEST_DELAYED);
        SharedFocus.Part part = f.shared.part();
        assertTrue(part.request());
        Object delayed = f.request();
        Focus.deliver(delayed, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK);
        assertFalse(part.canPlaySound());
        f.answer(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        f.main.pass(10_000);
        assertTrue("the retry received a synchronous grant", part.canPlaySound());
        assertSame(delayed, f.request());
        assertEquals(0, f.count("abandons"));

        int before = f.count("requests");
        Focus.deliver(delayed, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
        f.main.pass(10_000);
        assertFalse("a real interruption still has to wait for gain", part.canPlaySound());
        assertEquals(before, f.count("requests"));
        Focus.deliver(delayed, AudioManager.AUDIOFOCUS_GAIN);
        assertTrue(part.canPlaySound());
    }

    @Test public void theLastWaitingPartCancelsItsRetryEvenIfTheCallbackWasDequeued()
            throws Exception {
        Focus f = new Focus(AudioManager.AUDIOFOCUS_REQUEST_FAILED);
        SharedFocus.Part first = f.shared.part();
        SharedFocus.Part second = f.shared.part();
        first.request();
        Runnable old = f.dequeuedRetry();
        assertTrue(old != null);
        second.request();
        first.abandon();
        assertEquals(1, f.main.pendingTasks());
        second.abandon();
        assertEquals(0, f.main.pendingTasks());

        first.request();
        int before = f.count("requests");
        old.run();
        assertEquals(before, f.count("requests"));
        f.answer(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        f.main.pass(10_000);
        assertTrue(first.canPlaySound());
        assertFalse(second.canPlaySound());
    }

    public static final class Callbacks {
        private final HandRunThread main;
        public Runnable lastPosted;

        public Callbacks(HandRunThread main) { this.main = main; }

        public boolean postDelayed(Runnable task, long delay) {
            lastPosted = task;
            main.postDelayed(task, delay);
            return true;
        }

        public void removeCallbacks(Runnable task) { main.removeCallbacks(task); }
    }

    public static final class Manager {
        public Request last;
        public int requests;
        public int abandons;
        public int answer;

        public Manager(int answer) { this.answer = answer; }

        public int requestAudioFocus(Request wanted) {
            last = wanted;
            requests++;
            if (answer == AudioManager.AUDIOFOCUS_REQUEST_DELAYED && !wanted.acceptsDelay) {
                return AudioManager.AUDIOFOCUS_REQUEST_FAILED;
            }
            return answer;
        }

        public int abandonAudioFocusRequest(Request abandoned) {
            assertTrue(last == abandoned);
            abandons++;
            return AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        }
    }

    public static final class Request {
        public boolean pausesWhenDucked;
        public boolean acceptsDelay;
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
        public RequestBuilder setAcceptsDelayedFocusGain(boolean value) {
            request.acceptsDelay = value;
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
