package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.BeforeClass;
import org.junit.Test;

/** Local onCreate paths and their local helpers; registered lifecycle observers are separate. */
public class LocalActivityCreationOrderTest {
    private static final Path SOURCE = Paths.get("../bench/ActivityCreationOrder.java");
    private static final Path CLASSES = Paths.get(System.getProperty("user.dir"))
            .resolve("build/activity-order-guard");

    @BeforeClass public static void compileGuardWithTheHostJdk() throws Exception {
        Files.createDirectories(CLASSES);
        Process compile = new ProcessBuilder(System.getProperty("java.home") + "/bin/javac",
                "-d", CLASSES.toString(), SOURCE.toString())
                .redirectErrorStream(true).start();
        String output = output(compile);
        assertEquals(output, 0, compile.waitFor());
    }

    private static String output(Process process) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = process.getInputStream().read(buffer)) != -1) bytes.write(buffer, 0, count);
        return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
    }

    private static List<String> violations(String source) throws Exception {
        Process guard = new ProcessBuilder(System.getProperty("java.home") + "/bin/java",
                "-cp", CLASSES.toString(), "ActivityCreationOrder")
                .redirectErrorStream(true).start();
        guard.getOutputStream().write(source.getBytes(StandardCharsets.UTF_8));
        guard.getOutputStream().close();
        String output = output(guard).trim();
        assertEquals(output, 0, guard.waitFor());
        return output.isEmpty() ? List.of() : Arrays.asList(output.split("\\R"));
    }

    @Test public void localActivityCreationPathsInstallContentBeforeUsingTheirDecor() throws Exception {
        List<String> failures = new ArrayList<>();
        try (var files = Files.walk(Paths.get("src/main/java"))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> !p.toString().contains("OpenPhairPlay")).collect(Collectors.toList())) {
                String source = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                if (!source.contains("onCreate")) continue;
                for (String problem : violations(source)) {
                    failures.add(file.getFileName() + ": " + problem + " before setContentView");
                }
            }
        }
        assertTrue(failures.toString(), failures.isEmpty());
    }

    @Test public void eachDecorEntryPointIsRejectedBeforeContent() throws Exception {
        for (String name : List.of("getInsetsController", "getDecorView", "peekDecorView",
                "getRootWindowInsets", "getWindowInsetsController")) {
            assertEquals(List.of(name), check("getWindow()." + name + "(); setContentView(1);"));
            assertEquals(List.of(), check("setContentView(1); getWindow()." + name + "();"));
        }
    }

    @Test public void helperCannotHideEarlyAccessButMayInstallContent() throws Exception {
        assertEquals(List.of("getInsetsController"), violations(
                "class Screen { void onCreate() { fullscreen(); setContentView(1); }"
                + " void fullscreen() { getWindow().getInsetsController(); } }"));
        assertEquals(List.of(), violations(
                "class Screen { void onCreate() { content(); getWindow().getDecorView(); }"
                + " void content() { setContentView(1); } }"));
    }

    @Test public void conditionalContentDoesNotGuaranteeADecor() throws Exception {
        assertEquals(List.of("getDecorView"), check(
                "if (ready) setContentView(1); getWindow().getDecorView();"));
        assertEquals(List.of(), check("if (ready) setContentView(1); else setContentView(2);"
                + " getWindow().getDecorView();"));
        assertEquals(List.of("getDecorView"), check(
                "while (ready) setContentView(1); getWindow().getDecorView();"));
    }

    @Test public void commentsAndDeferredCallbacksDoNotPretendToRunDuringCreation()
            throws Exception {
        assertEquals(List.of("getDecorView"), check(
                "// setContentView(1);\n getWindow().getDecorView();"));
        assertEquals(List.of(), check(
                "later(() -> getWindow().getDecorView()); setContentView(1);"));
        assertEquals(List.of("getDecorView"), check(
                "setContentView(getWindow().getDecorView());"));
    }

    @Test public void aSwitchArmCannotInstallTheDecorForAnotherPath() throws Exception {
        assertEquals(List.of("getInsetsController"), check(
                "switch(mode) { case 1: setContentView(1); break; default: break; }"
                + " getWindow().getInsetsController();"));
        assertEquals(List.of("getDecorView"), check(
                "switch(mode) { case 1: setContentView(1); break;"
                + " default: getWindow().getDecorView(); }"));
        assertEquals(List.of("getDecorView"), violations(
                "class Screen { void onCreate() { int value = switch(mode) {"
                + " case 1 -> install(); default -> 0; }; getWindow().getDecorView(); }"
                + " int install() { setContentView(1); return 1; } }"));
        assertEquals(List.of(), check("setContentView(1); switch(mode) {"
                + " case 1: getWindow().getInsetsController(); break; default: break; }"));
    }

    @Test public void shortCircuitInstallationDoesNotCoverTheSkippedPath() throws Exception {
        for (String operator : List.of("&&", "||")) {
            assertEquals(List.of("getInsetsController"), violations(
                    "class Screen { void onCreate() { boolean done = ready " + operator
                    + " content(); getWindow().getInsetsController(); }"
                    + " boolean content() { setContentView(1); return true; } }"));
            assertEquals(List.of(), violations(
                    "class Screen { void onCreate() { boolean done = content() " + operator
                    + " ready; getWindow().getInsetsController(); }"
                    + " boolean content() { setContentView(1); return true; } }"));
        }
    }

    @Test public void helpersAreMatchedByArityInsteadOfDeclarationOrder() throws Exception {
        assertEquals(List.of("getInsetsController"), violations(
                "class Screen { void onCreate() { fullscreen(); setContentView(1); }"
                + " void fullscreen() { getWindow().getInsetsController(); }"
                + " void fullscreen(int ignored) { } }"));
        assertEquals(List.of(), violations(
                "class Screen { void onCreate() { content(1); getWindow().getDecorView(); }"
                + " void content(int layout) { setContentView(layout); }"
                + " void content() { } }"));
    }

    @Test public void varargsHelpersAreCheckedWithZeroOrSeveralArguments() throws Exception {
        for (String arguments : List.of("", "1", "1, 2")) {
            assertEquals(List.of("getInsetsController"), violations(
                    "class Screen { void onCreate() { fullscreen(" + arguments
                    + "); setContentView(1); } void fullscreen(int... ignored) {"
                    + " getWindow().getInsetsController(); } }"));
        }
        assertEquals(List.of(), violations(
                "class Screen { void onCreate() { content(1, 2); getWindow().getDecorView(); }"
                + " void content(int layout, int... ignored) { setContentView(layout); } }"));
    }

    @Test public void everyPossibleSameArityOverloadMustInstallContent() throws Exception {
        assertEquals(List.of("getDecorView"), violations(
                "class Screen { void onCreate() { content(value); getWindow().getDecorView(); }"
                + " void content(int layout) { setContentView(layout); }"
                + " void content(String ignored) { } }"));
    }

    @Test public void aHelpersEarlyReturnCannotClaimThatItInstalledTheDecor() throws Exception {
        assertEquals(List.of("getInsetsController"), violations(
                "class Screen { void onCreate() { content(); getWindow().getInsetsController(); }"
                + " void content() { if(skip) return; setContentView(1); } }"));
        assertEquals(List.of(), violations(
                "class Screen { void onCreate() { content(); getWindow().getInsetsController(); }"
                + " void content() { if(other) { setContentView(1); return; }"
                + " setContentView(2); } }"));
        assertEquals(List.of(), check(
                "if(skip) return; setContentView(1); getWindow().getInsetsController();"));
    }

    @Test public void eachCreationOverloadIsCheckedAndSuperMayInstallContent() throws Exception {
        assertEquals(List.of("getDecorView"), violations(
                "class Screen { void onCreate(Bundle state) { getWindow().getDecorView(); }"
                + " void onCreate(Bundle state, PersistableBundle extra) { setContentView(1); } }"));
        assertEquals(List.of(), check("super.setContentView(1); getWindow().getDecorView();"));
    }

    private static List<String> check(String body) throws Exception {
        return violations("class Screen { void onCreate() {"
                + body + "} }");
    }
}
