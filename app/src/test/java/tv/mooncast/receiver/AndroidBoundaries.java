package tv.mooncast.receiver;

import android.content.Context;
import android.content.res.Resources;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Executes unchanged application classes with a few recording Android boundaries. These
 * fixtures exercise calls into the framework, not Android's lifecycle or drawing runtime.
 * Each loader is private to one test; the regular Android stubs remain unchanged elsewhere.
 */
public final class AndroidBoundaries extends ClassLoader {
    private final Map<String, Class<?>> boundaries = new LinkedHashMap<>();
    private final Predicate<String> applicationClass;

    public AndroidBoundaries(Predicate<String> applicationClass) {
        super(AndroidBoundaries.class.getClassLoader());
        this.applicationClass = applicationClass;
    }

    public AndroidBoundaries replace(String name, Class<?> recording) {
        boundaries.put(name, recording);
        return this;
    }

    @Override protected Class<?> loadClass(String name, boolean resolve)
            throws ClassNotFoundException {
        synchronized (this) {
            Class<?> found = findLoadedClass(name);
            if (found == null && (boundaries.containsKey(name) || applicationClass.test(name))) {
                Class<?> boundary = boundaries.get(name);
                String source = boundary == null ? name : boundary.getName();
                try (InputStream input = getParent().getResourceAsStream(
                        source.replace('.', '/') + ".class")) {
                    if (input == null) throw new ClassNotFoundException(source);
                    byte[] bytes = input.readAllBytes();
                    if (boundary != null) bytes = renameBoundary(bytes);
                    found = defineClass(name, bytes, 0, bytes.length);
                } catch (IOException failed) {
                    throw new ClassNotFoundException(name, failed);
                }
            }
            if (found == null) found = super.loadClass(name, false);
            if (resolve) resolveClass(found);
            return found;
        }
    }

    /** Only recording fixtures are renamed; application bytecode is copied verbatim. */
    private byte[] renameBoundary(byte[] original) throws IOException {
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(original));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(bytes);
        output.write(input.readNBytes(8));
        int count = input.readUnsignedShort();
        output.writeShort(count);
        for (int index = 1; index < count; index++) {
            int tag = input.readUnsignedByte();
            output.writeByte(tag);
            if (tag == 1) {
                String value = input.readUTF();
                for (Map.Entry<String, Class<?>> entry : boundaries.entrySet()) {
                    value = value.replace(entry.getValue().getName().replace('.', '/'),
                            entry.getKey().replace('.', '/'));
                }
                output.writeUTF(value);
            } else {
                int length;
                switch (tag) {
                    case 3: case 4: case 9: case 10: case 11: case 12: case 17: case 18:
                        length = 4; break;
                    case 5: case 6: length = 8; index++; break;
                    case 7: case 8: case 16: case 19: case 20: length = 2; break;
                    case 15: length = 3; break;
                    default: throw new IOException("Unknown constant pool tag: " + tag);
                }
                output.write(input.readNBytes(length));
            }
        }
        input.transferTo(output);
        return bytes.toByteArray();
    }

    /** Bypasses only constructors whose Android superclass is unavailable on the JVM. */
    public static <T> T allocate(Class<T> type) throws Exception {
        Class<?> memory = Class.forName("sun.misc.Unsafe");
        Field singleton = memory.getDeclaredField("theUnsafe");
        singleton.setAccessible(true);
        return type.cast(memory.getMethod("allocateInstance", Class.class)
                .invoke(singleton.get(null), type));
    }

    public static void field(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    public static class Application extends android.content.ContextWrapper {
        public final List<android.app.Application.ActivityLifecycleCallbacks> registered
                = new ArrayList<>();
        public Application() { super(null); }
        public void onCreate() {}
        public void registerActivityLifecycleCallbacks(
                android.app.Application.ActivityLifecycleCallbacks callbacks) {
            registered.add(callbacks);
        }
    }

    public static final class Handler {
        public Handler(android.os.Looper looper) {}
        public boolean post(Runnable task) { return true; }
    }

    public static final class Looper {
        public static Looper getMainLooper() { return null; }
    }

    public static class LinearLayout extends ViewGroup {
        public static Resources resources;
        public LinearLayout(Context context, AttributeSet attributes) { super(context, attributes); }
        @Override public Resources getResources() { return resources; }
        @Override public boolean removeCallbacks(Runnable task) { return false; }
        @Override public void setKeepScreenOn(boolean keep) {}
        @Override public boolean isAttachedToWindow() { return false; }
        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {}
    }

    public static class TextView extends View {
        public CharSequence text;
        public int visibility;
        public int minLines;
        public TextView(Context context) { super(context); }
        public void setMinLines(int lines) { minLines = lines; }
        public void setText(CharSequence value) { text = value; }
        @Override public void setVisibility(int value) { visibility = value; }
        public android.text.TextPaint getPaint() {
            try {
                return allocate(Ruler.class);
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
        }
    }

    /** The paint of a recording text: each character is {@link #CHARACTER} pixels wide. */
    public static final class Ruler extends android.text.TextPaint {
        public static final float CHARACTER = 10;
        private Ruler() {}
        @Override public float measureText(String text) { return text.length() * CHARACTER; }
    }
}
