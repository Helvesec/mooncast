package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.view.View;
import android.widget.ImageView;
import java.lang.reflect.Method;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;
import tv.mooncast.receiver.R;
import tv.mooncast.receiver.SessionSoundRig;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.media.OverlayRules;
import tv.mooncast.receiver.media.SoundFace;
import tv.mooncast.receiver.music.MusicHost;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.volume.VolumeColumn;

/** The real refresh entry point changes the cover views as the sender's identity changes. */
public final class MusicCardRefreshTest {
    @Test public void refreshHidesAStaleCoverAndRestoresTheSameBitmapWhenIdentityReturns()
            throws Exception {
        Rig rig = new Rig();
        Bitmap cover = allocate(Bitmap.class);
        rig.music.onSessionOpened("Sender");
        rig.music.onTrackInfo(new TrackInfo("Track", "Artist", "Album"));
        rig.music.onArtwork(cover);
        rig.follow();
        assertSame(cover, rig.artwork.bitmap);
        assertEquals(View.VISIBLE, rig.artwork.visibility);
        assertEquals(View.GONE, rig.note.visibility);

        rig.music.onTrackInfo(new TrackInfo("", "", "Album"));
        rig.refresh();
        assertNull(rig.artwork.bitmap);
        assertEquals(View.GONE, rig.artwork.visibility);
        assertEquals("the new unknown identity first has empty glass", View.GONE,
                rig.note.visibility);
        assertEquals(R.drawable.card_question, rig.note.resource);

        rig.music.onTrackInfo(new TrackInfo("Track", "Artist", "Album"));
        rig.refresh();
        assertSame(cover, rig.artwork.bitmap);
        assertEquals(View.VISIBLE, rig.artwork.visibility);
        assertEquals(View.GONE, rig.note.visibility);

        rig.music.onSessionOpened("Sender");
        rig.music.onTrackInfo(new TrackInfo("Track without cover", "", ""));
        rig.refresh();
        assertEquals("a known new track also waits for its image", View.GONE,
                rig.note.visibility);
        assertEquals(R.drawable.card_music, rig.note.resource);
    }

    @Test public void anAddressedSoundReplacesTheUnknownMusicQuestionWithANote() throws Exception {
        Rig rig = new Rig();
        rig.music.onSessionOpened("Sender");
        rig.follow();
        assertEquals(R.drawable.card_question, rig.note.resource);

        SoundFace sound = SoundFace.of(new OverlayRules().at(0, PlaybackStatus.PLAYING,
                0, 0, "Radio", true));
        rig.type.getMethod("showSound", SoundFace.class, String.class)
                .invoke(rig.card, sound, "Sender");

        assertEquals(View.VISIBLE, rig.note.visibility);
        assertEquals(R.drawable.card_music, rig.note.resource);
        assertEquals(View.GONE, rig.artwork.visibility);
    }

    @Test public void bothMusicCardsKeepAPausedReturnAsleepUsingTheActualService()
            throws Exception {
        for (boolean album : new boolean[] {true, false}) {
            for (boolean video : new boolean[] {true, false}) {
                for (int caps : new int[] {2, 3}) {
                    try (SessionSoundRig sound = new SessionSoundRig()) {
                        Rig rig = new Rig(sound.music());
                        sound.caps(1);
                        Method tick = rig.type.getDeclaredMethod("tick");
                        tick.setAccessible(true);
                        field(rig.card, "tick", (Runnable) () -> {
                            try {
                                tick.invoke(rig.card);
                            } catch (ReflectiveOperationException failure) {
                                throw new AssertionError(failure);
                            }
                        });
                        Class<?> layout = rig.runtime.loadClass("android.widget.LinearLayout");
                        layout.getField("attached").setBoolean(rig.card, true);
                        rig.type.getMethod("follow", NowPlaying.class, BooleanSupplier.class,
                                boolean.class, String.class).invoke(rig.card, sound.music(),
                                        (BooleanSupplier) sound.service::soundPlaying, album, "TV");
                        assertTrue(layout.getField("keepsAwake").getBoolean(rig.card));

                        sound.caps(caps);
                        rig.nextTick();
                        assertFalse("a paused card lets the screen sleep",
                                layout.getField("keepsAwake").getBoolean(rig.card));
                        sound.thread.pass(7_000);
                        sound.closeSound();
                        sound.lendScreen(video);
                        sound.returnScreen();
                        rig.nextTick();
                        assertFalse("returning a photo or video does not resume paused music",
                                layout.getField("keepsAwake").getBoolean(rig.card));

                        sound.caps(1);
                        sound.openSound();
                        rig.nextTick();
                        assertTrue("resumed sound keeps the screen awake again",
                                layout.getField("keepsAwake").getBoolean(rig.card));
                        rig.type.getMethod("stopFollowing").invoke(rig.card);
                        assertFalse(layout.getField("keepsAwake").getBoolean(rig.card));
                        assertNull("a removed card has no further tick",
                                layout.getField("pending").get(rig.card));
                    }
                }
            }
        }
    }

    @Test public void theOverlayReceivesBothTimesFromTheSameMusicAsTheScreen() throws Exception {
        Rig rig = new Rig();
        rig.music.onSessionOpened("Sender");
        rig.music.onSoundOpened();
        rig.music.onTrackInfo(new TrackInfo("Track", "Artist", "Album"));
        rig.music.onProgress(new TrackProgress(144_000, 420_000, 0), 0);
        rig.type.getMethod("follow", NowPlaying.class, BooleanSupplier.class, boolean.class,
                String.class).invoke(rig.card, rig.music, (BooleanSupplier) () -> true, false, "TV");
        Class<?> text = rig.runtime.loadClass("android.widget.TextView");
        assertEquals("2:24", text.getField("text").get(rig.position));
        assertEquals("7:00", text.getField("text").get(rig.duration));
        assertEquals(144 / 420f, rig.runtime.loadClass("tv.mooncast.receiver.card.CardProgress")
                .getField("share").getFloat(rig.progress), .0001f);
    }

    static final class Rig {
        final AndroidBoundaries runtime = new AndroidBoundaries(
                name -> name.startsWith("tv.mooncast.receiver.card."))
                .replace("android.widget.LinearLayout", RecordingLayout.class)
                .replace("android.widget.TextView", AndroidBoundaries.TextView.class)
                .replace("tv.mooncast.receiver.card.CardProgress", Progress.class);
        final Class<?> type = runtime.loadClass("tv.mooncast.receiver.card.MusicCard");
        final Object card = allocate(type);
        final Image note = allocate(Image.class);
        final Image artwork = allocate(Image.class);
        final Object position = allocate(runtime.loadClass("android.widget.TextView"));
        final Object duration = allocate(runtime.loadClass("android.widget.TextView"));
        final Object progress = allocate(runtime.loadClass("tv.mooncast.receiver.card.CardProgress"));
        final Block progressBlock = allocate(Block.class);
        final NowPlaying<Bitmap> music;

        Rig() throws Exception { this(new NowPlaying<>(new Host(), () -> false)); }

        Rig(NowPlaying<Bitmap> music) throws Exception {
            this.music = music;
            runtime.loadClass("android.widget.LinearLayout").getField("resources")
                    .set(null, allocate(Words.class));
            field(card, "noteView", note);
            field(card, "artworkView", artwork);
            field(card, "waitView", allocate(Image.class));
            field(card, "signView", allocate(Image.class));
            field(card, "progressBlock", progressBlock);
            field(card, "positionView", position);
            field(card, "durationView", duration);
            field(card, "progressView", progress);
            field(card, "volume", VolumeColumn.of(null));
            for (String name : new String[] {"originView", "titleView", "artistView",
                    "albumView", "stateView"}) {
                field(card, name, allocate(runtime.loadClass("android.widget.TextView")));
            }
        }

        void follow() throws Exception {
            type.getMethod("follow", NowPlaying.class, BooleanSupplier.class, boolean.class,
                    String.class).invoke(card, music, (BooleanSupplier) () -> true, true, "TV");
        }

        void refresh() throws Exception { type.getMethod("refresh").invoke(card); }

        void nextTick() throws Exception {
            Class<?> layout = runtime.loadClass("android.widget.LinearLayout");
            Runnable next = (Runnable) layout.getField("pending").get(card);
            assertNotNull("the real card scheduled its next tick", next);
            assertEquals(500, layout.getField("delayMs").getLong(card));
            next.run();
        }
    }

    /** Records the Android calls of the unchanged card; the test advances its own timer. */
    public static class RecordingLayout extends AndroidBoundaries.LinearLayout {
        public boolean attached;
        public boolean keepsAwake;
        public Runnable pending;
        public long delayMs;
        public RecordingLayout(android.content.Context context, android.util.AttributeSet attrs) {
            super(context, attrs);
        }
        @Override public boolean isAttachedToWindow() { return attached; }
        @Override public void invalidate() {}
        @Override public void setKeepScreenOn(boolean keep) { keepsAwake = keep; }
        @Override public boolean postDelayed(Runnable task, long delay) {
            pending = task;
            delayMs = delay;
            return true;
        }
        @Override public boolean removeCallbacks(Runnable task) {
            if (pending != task) return false;
            pending = null;
            return true;
        }
    }

    public static final class Words extends Resources {
        private Words() { super(null, null, null); }
        @Override public String getString(int id) { return "word"; }
        @Override public String getString(int id, Object... arguments) { return "word"; }
    }

    public static final class Image extends ImageView {
        Bitmap bitmap;
        int visibility;
        int resource;
        private Image() { super(null); }
        @Override public boolean isAttachedToWindow() { return false; }
        @Override public void setImageBitmap(Bitmap value) { bitmap = value; }
        @Override public void setImageResource(int value) { resource = value; }
        @Override public void setVisibility(int value) { visibility = value; }
    }

    public static final class Progress extends View {
        public float share;
        private Progress() { super(null); }
        public void setShare(float share) { this.share = share; }
    }

    public static final class Block extends View {
        public int visibility;
        private Block() { super(null); }
        @Override public void setVisibility(int value) { visibility = value; }
    }

    private static final class Host implements MusicHost {
        @Override public void openMusicScreen() {}
        @Override public NowPlaying.Screen layMusicCard() { return null; }
        @Override public void later(Runnable task, long delayMs) {}
        @Override public void onViewerSilenced(boolean silenced) {}
    }
}
