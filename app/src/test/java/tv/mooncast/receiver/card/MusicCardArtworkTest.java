package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.view.View;
import android.widget.ImageView;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import tv.mooncast.receiver.R;

/** The card's actual cover renderer, with recording ImageViews and no Android window. */
public class MusicCardArtworkTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    @Test public void unidentifiedSoundHidesTheCoverAndCanRestoreTheVerySameBitmap()
            throws Exception {
        Rig rig = new Rig();
        Bitmap cover = allocate(Bitmap.class);
        rig.show(cover, false);
        assertSame(cover, rig.artwork.bitmap);
        assertEquals(View.VISIBLE, rig.artwork.visibility);
        assertEquals(View.GONE, rig.note.visibility);

        rig.show(cover, true);
        assertNull(rig.artwork.bitmap);
        assertEquals(View.GONE, rig.artwork.visibility);
        assertEquals(View.VISIBLE, rig.note.visibility);
        assertEquals(R.drawable.card_question, rig.note.resource);

        rig.show(cover, false);
        assertSame(cover, rig.artwork.bitmap);
        assertEquals(View.VISIBLE, rig.artwork.visibility);
        assertEquals(View.GONE, rig.note.visibility);
    }

    @Test public void anUnidentifiedFirstCoverCannotReplaceTheQuestion() throws Exception {
        Rig rig = new Rig();
        rig.show(allocate(Bitmap.class), true);
        assertNull(rig.artwork.bitmap);
        assertEquals(View.GONE, rig.artwork.visibility);
        assertEquals(View.VISIBLE, rig.note.visibility);
        assertEquals(R.drawable.card_question, rig.note.resource);
        rig.show(allocate(Bitmap.class), true);
        assertNull(rig.artwork.bitmap);
        assertEquals(R.drawable.card_question, rig.note.resource);
    }

    @Test public void aKnownTrackWithoutArtworkReturnsToTheNote() throws Exception {
        Rig rig = new Rig();
        rig.show(null, true);
        assertEquals(R.drawable.card_question, rig.note.resource);
        rig.show(null, false);
        assertEquals(R.drawable.card_music, rig.note.resource);
        assertEquals(View.VISIBLE, rig.note.visibility);
        assertEquals(View.GONE, rig.artwork.visibility);
    }

    @Test public void theQuestionUsesTheNotesSizeStrokeTintAndDecorativePlace() throws Exception {
        Document note = xml("src/main/res/drawable/card_music.xml");
        Document question = xml("src/main/res/drawable/card_question.xml");
        for (String name : new String[] {"width", "height", "viewportWidth", "viewportHeight"}) {
            assertEquals(name, attribute(note.getDocumentElement(), name),
                    attribute(question.getDocumentElement(), name));
        }
        Element notePath = (Element) note.getElementsByTagName("path").item(0);
        NodeList paths = question.getElementsByTagName("path");
        assertTrue(paths.getLength() > 0);
        for (int i = 0; i < paths.getLength(); i++) {
            for (String name : new String[] {"strokeColor", "strokeWidth", "strokeLineCap",
                    "strokeLineJoin"}) {
                assertEquals(name, attribute(notePath, name), attribute((Element) paths.item(i), name));
            }
        }
        Document layout = xml("src/main/res/layout/music_card.xml");
        NodeList images = layout.getElementsByTagName("ImageView");
        Element placeholder = null;
        for (int i = 0; i < images.getLength(); i++) {
            Element image = (Element) images.item(i);
            if (attribute(image, "id").equals("@+id/music_note")) placeholder = image;
        }
        assertTrue("the note and question use the existing cover placeholder", placeholder != null);
        assertEquals("@dimen/card_artwork_note_size", attribute(placeholder, "layout_width"));
        assertEquals("@dimen/card_artwork_note_size", attribute(placeholder, "layout_height"));
        assertEquals("@color/card_artwork_note", attribute(placeholder, "tint"));
        assertEquals("no", attribute(placeholder, "importantForAccessibility"));
        assertEquals("", attribute(placeholder, "contentDescription"));
    }

    private static Document xml(String file) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(new File(file));
    }

    private static String attribute(Element element, String name) {
        return element.getAttributeNS(ANDROID, name);
    }

    private static final class Rig {
        final MusicCard card = allocate(MusicCard.class);
        final Image note = allocate(Image.class);
        final Image artwork = allocate(Image.class);
        final Method renderer = MusicCard.class.getDeclaredMethod("showCover", Bitmap.class,
                boolean.class);

        Rig() throws Exception {
            field("noteView", note);
            field("artworkView", artwork);
            renderer.setAccessible(true);
        }

        void field(String name, Object value) throws Exception {
            Field field = MusicCard.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(card, value);
        }

        void show(Bitmap bitmap, boolean unknown) throws Exception {
            renderer.invoke(card, bitmap, unknown);
        }
    }

    private static final class Image extends ImageView {
        Bitmap bitmap;
        int visibility;
        int resource;

        private Image() { super(null); }
        @Override public boolean isAttachedToWindow() { return false; }
        @Override public void setImageBitmap(Bitmap value) { bitmap = value; }
        @Override public void setImageResource(int value) { resource = value; }
        @Override public void setVisibility(int value) { visibility = value; }
    }

    /** Skip only Android construction; the renderer above executes unchanged. */
    private static <T> T allocate(Class<T> type) throws Exception {
        Class<?> memory = Class.forName("sun.misc.Unsafe");
        Field singleton = memory.getDeclaredField("theUnsafe");
        singleton.setAccessible(true);
        return type.cast(memory.getMethod("allocateInstance", Class.class)
                .invoke(singleton.get(null), type));
    }
}
