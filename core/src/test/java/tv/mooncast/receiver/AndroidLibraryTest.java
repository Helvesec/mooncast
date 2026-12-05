package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.Test;
import tv.mooncast.receiver.net.HttpRequestReader;

/**
 * The core is compiled against the JDK and runs, inside the app, on Android 11 and later.
 * The Java library of an Android is older than the JDK's: a method the compiler accepts may
 * not exist there, and the app then dies with NoSuchMethodError the first time the call is
 * reached. Nothing in the compilation says so; this test reads the compiled classes instead.
 *
 * <p>It knows the methods of the streams only, the family the app died of, and needs no
 * Android SDK: it runs with the tests of the core alone. The whole rule, nothing called
 * that Android 11 lacks, in the core and in the app, is held by bench/api-level.py, which
 * the build runs on the APK (task :app:checkDebugApiLevel, before the app's unit tests).
 */
public final class AndroidLibraryTest {
    /**
     * Methods of the streams that Android has from version 13 (API 33) only, skipNBytes from
     * 14, and that the app's build leaves as they are; by the class that declares them, as
     * the SDK's table of versions (api-versions.xml) lists them. The first two of
     * InputStream's and ByteArrayOutputStream's toString were in the app's code: found by a
     * crash on an emulator of Android 11.
     */
    private static final Map<Class<?>, List<String>> MISSING_ON_ANDROID_11 = Map.of(
            InputStream.class, List.of(
                    "readNBytes(I)[B",
                    "readNBytes([BII)I",
                    "readAllBytes()[B",
                    "skipNBytes(J)V",
                    "transferTo(Ljava/io/OutputStream;)J"),
            ByteArrayOutputStream.class, List.of(
                    "toString(Ljava/nio/charset/Charset;)Ljava/lang/String;",
                    "writeBytes([B)V"),
            Reader.class, List.of(
                    "transferTo(Ljava/io/Writer;)J"));

    @Test public void noClassOfTheCoreCallsAStreamMethodThatAndroid11DoesNotHave()
            throws Exception {
        Path classes = Paths.get(HttpRequestReader.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI());
        assertTrue("The classes of the core are read from a directory: " + classes,
                Files.isDirectory(classes));
        List<Path> files;
        try (Stream<Path> walk = Files.walk(classes)) {
            files = walk.filter(file -> file.toString().endsWith(".class"))
                    .collect(Collectors.toList());
        }
        assertTrue("Only " + files.size() + " classes found under " + classes, files.size() > 50);
        List<String> calls = new ArrayList<>();
        for (Path file : files) {
            for (String called : missingOnAndroid11(file)) {
                calls.add(classes.relativize(file) + " calls " + called);
            }
        }
        assertEquals(List.of(), calls);
    }

    /** What the class below calls, each through another class than the one that declares it. */
    static final class ThroughOtherClasses {
        /** A stream of the core's own kind: it defines one of the methods itself. */
        static final class Counting extends FilterInputStream {
            Counting(InputStream in) {
                super(in);
            }

            @Override public byte[] readNBytes(int length) {
                return new byte[length];
            }
        }

        static Object callAll(Counting own, BufferedInputStream buffered,
                ByteArrayInputStream array, ByteArrayOutputStream out, StringReader reader)
                throws IOException {
            own.readNBytes(4);                      // the core's own method: nothing of Android's
            own.readAllBytes();                     // InputStream's, through the core's class
            buffered.readNBytes(4);                 // InputStream's, through a class of the JDK
            array.readNBytes(new byte[4], 0, 4);    // which the JDK's class defines again
            out.toString(StandardCharsets.UTF_8);
            out.toString("UTF-8");                  // an older method of the same name
            return reader.transferTo(new StringWriter());
        }
    }

    @Test public void aCallThroughAClassThatInheritsTheMethodIsFound() throws Exception {
        // The compiler writes the class the call was made on, not the one that declares the
        // method: a readNBytes called on a BufferedInputStream is not "InputStream.readNBytes"
        // in the class file, and went unseen.
        Path file = Paths.get(ThroughOtherClasses.class.getProtectionDomain().getCodeSource()
                .getLocation().toURI()).resolve(
                ThroughOtherClasses.class.getName().replace('.', '/') + ".class");
        assertEquals(List.of(
                        "tv/mooncast/receiver/AndroidLibraryTest$ThroughOtherClasses$Counting"
                                + ".readAllBytes()[B",
                        "java/io/BufferedInputStream.readNBytes(I)[B",
                        "java/io/ByteArrayInputStream.readNBytes([BII)I",
                        "java/io/ByteArrayOutputStream"
                                + ".toString(Ljava/nio/charset/Charset;)Ljava/lang/String;",
                        "java/io/StringReader.transferTo(Ljava/io/Writer;)J"),
                missingOnAndroid11(file));
    }

    /** The methods a class file calls that Android 11 does not have, as it names them. */
    private static List<String> missingOnAndroid11(Path file) throws IOException {
        List<String> missing = new ArrayList<>();
        for (String[] called : calledMethods(file)) {
            if (declaredByAStreamOfAndroid13(called[0], called[1])) {
                missing.add(called[0] + "." + called[1]);
            }
        }
        return missing;
    }

    /**
     * True when the method, called on the class `owner`, is one of the list: the owner is
     * the class that declares it or one that inherits it, without a class of the core in
     * between that defines a method of that name and signature itself. A class of the JDK
     * that defines it again does not count: Android's class of that name is another.
     */
    private static boolean declaredByAStreamOfAndroid13(String owner, String method) {
        for (Map.Entry<Class<?>, List<String>> entry : MISSING_ON_ANDROID_11.entrySet()) {
            if (!entry.getValue().contains(method)) continue;
            Class<?> called;
            try {
                called = Class.forName(owner.replace('/', '.'), false,
                        AndroidLibraryTest.class.getClassLoader());
            } catch (ClassNotFoundException | LinkageError notAClass) {
                continue; // an array, or a class the tests do not have
            }
            if (!entry.getKey().isAssignableFrom(called)) continue;
            boolean redefined = false;
            for (Class<?> c = called; c != entry.getKey() && !redefined; c = c.getSuperclass()) {
                if (c.getClassLoader() == null) continue; // a class of the JDK
                for (Method declared : c.getDeclaredMethods()) {
                    redefined |= method.equals(declared.getName() + MethodType.methodType(
                            declared.getReturnType(), declared.getParameterTypes())
                            .toMethodDescriptorString());
                }
            }
            if (!redefined) return true;
        }
        return false;
    }

    /** Every method a class file names in its constant pool: its owner, "name(descriptor)". */
    private static List<String[]> calledMethods(Path file) throws IOException {
        try (InputStream bytes = Files.newInputStream(file);
                DataInputStream in = new DataInputStream(bytes)) {
            in.readInt();
            in.readUnsignedShort();
            in.readUnsignedShort();
            int count = in.readUnsignedShort();
            String[] text = new String[count];
            int[] first = new int[count];
            int[] second = new int[count];
            List<Integer> methods = new ArrayList<>();
            for (int i = 1; i < count; i++) {
                int tag = in.readUnsignedByte();
                switch (tag) {
                    case 1: text[i] = in.readUTF(); break;
                    case 3: case 4: in.readInt(); break;
                    // A long or a double takes two entries.
                    case 5: case 6: in.readLong(); i++; break;
                    case 7: case 8: case 16: case 19: case 20: first[i] = in.readUnsignedShort(); break;
                    case 10: case 11: methods.add(i); // then as a field or a name and type
                    case 9: case 12: case 17: case 18:
                        first[i] = in.readUnsignedShort();
                        second[i] = in.readUnsignedShort();
                        break;
                    case 15: in.readUnsignedByte(); in.readUnsignedShort(); break;
                    default: throw new IOException("Constant of kind " + tag + " in " + file);
                }
            }
            List<String[]> called = new ArrayList<>();
            for (int method : methods) {
                int nameAndType = second[method];
                called.add(new String[] {text[first[first[method]]],
                        text[first[nameAndType]] + text[second[nameAndType]]});
            }
            return called;
        }
    }
}
