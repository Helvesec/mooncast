package tv.mooncast.receiver;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/** The source distribution and the Android package carry their legal notices together. */
public class PublicationLicensesTest {
    private static final File ROOT = new File(System.getProperty("user.dir")).getParentFile();
    private static final File PACKAGED = new File("src/main/assets/licenses");
    /** SHA-256 of https://www.gnu.org/licenses/gpl-3.0.txt. */
    private static final String GPL_3_0_SHA_256 =
            "3972dc9744f6499f0f9b2dbf76696f2ae7ad8af9b23dde66d6af86c9dfb36986";
    /** SHA-256 of https://www.apache.org/licenses/LICENSE-2.0.txt. */
    private static final String APACHE_2_0_SHA_256 =
            "cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30";
    /** SHA-256 of https://www.mozilla.org/media/MPL/2.0/index.txt. */
    private static final String MPL_2_0_SHA_256 =
            "3f3d9e0024b1921b067d6f7f88deb4a60cbe7a78e76c64e3f1d7fc3b779b9d04";
    /** SHA-256 of https://creativecommons.org/publicdomain/zero/1.0/legalcode.txt. */
    private static final String CC0_1_0_SHA_256 =
            "a2010f343487d3f7618affe54f789f5487602331c0a8d03f49e9a7c547cf0499";

    /**
     * MoonCast is licensed under the GNU General Public License, version 3 or later: LICENSE is
     * that licence as the Free Software Foundation publishes it, not one word changed, and no
     * other licence file of MoonCast, at the root or in the app, offers it under other terms.
     * app/build.gradle makes a licence file of the root an input of the test in its usual
     * spellings (LICENSE, License, license, COPYING…); the test reads every spelling.
     */
    @Test public void moonCastIsLicensedUnderTheGplVersionThree() throws Exception {
        assertEquals(GPL_3_0_SHA_256, sha256(new File(ROOT, "LICENSE")));
        Pattern licence = Pattern.compile("(?i)(un)?licen[cs]e.*|copying.*");
        for (String name : ROOT.list()) {
            assertTrue(name + " beside LICENSE",
                    name.equals("LICENSE") || !licence.matcher(name).matches());
        }
        for (String name : PACKAGED.list()) {
            assertTrue(name + " beside MoonCast-LICENSE.txt", name.equals("MoonCast-LICENSE.txt")
                    || !name.toLowerCase(Locale.ROOT).startsWith("mooncast-"));
        }
    }

    /**
     * The Apache License 2.0 is shipped as the Apache Software Foundation publishes it
     * (https://www.apache.org/licenses/LICENSE-2.0.txt), not one word changed: the libraries
     * of the app under that licence rely on this copy.
     */
    @Test public void theApacheLicenceIsTheFoundationsTextWordForWord() throws Exception {
        assertEquals(APACHE_2_0_SHA_256, sha256(new File(PACKAGED, "Apache-2.0.txt")));
    }

    /**
     * The Public Suffix List comes under the Mozilla Public License 2.0 and the photos of the
     * lake and of the waterfall under CC0 1.0: their texts travel with the app too, as published.
     */
    @Test public void theTextsOfTheMplAndOfCc0TravelWordForWord() throws Exception {
        assertEquals(MPL_2_0_SHA_256, sha256(new File(PACKAGED, "MPL-2.0.txt")));
        assertEquals(CC0_1_0_SHA_256, sha256(new File(PACKAGED, "CC0-1.0.txt")));
    }

    @Test public void moonCastLicenceTravelsWithTheAndroidApp() throws Exception {
        assertSame("LICENSE", "MoonCast-LICENSE.txt");
        assertSame("THIRD_PARTY_NOTICES", "THIRD_PARTY_NOTICES.txt");
    }

    /** The notice the app carries says whose MoonCast is and under which licence, read as words. */
    @Test public void theNoticeSaysWhoseMoonCastIsAndUnderWhichLicence() throws Exception {
        String notice = text(new File(ROOT, "THIRD_PARTY_NOTICES")).replaceAll("\\s+", " ");
        assertTrue(notice.contains("MoonCast itself is Copyright (C) 2026 Sidney Sissaoui,"
                + " licensed under the GNU General Public License, version 3 or any later version"));
    }

    /** Read as words: the notice wraps its lines where it likes. */
    @Test public void thirdPartyNoticeNamesEveryBundledFamily() throws Exception {
        String notice = text(new File(ROOT, "THIRD_PARTY_NOTICES")).replaceAll("\\s+", " ");
        for (String component : new String[] {"AndroidX", "Arch Core", "Concurrent Futures",
                "Bouncy Castle", "Guava", "JSpecify", "Kotlin", "OkHttp", "Okio",
                "Public Suffix List", "publicsuffixes.gz", "PublicSuffixPatterns",
                "Mozilla Public License 2.0", "Bebas Neue",
                "Instrument Sans", "Luca Bravo", "Marcreation", "Jeffrey Workman",
                "Francesco Ungaro", "Unsplash License", "Gradle Wrapper"}) {
            assertTrue(component, notice.contains(component));
        }
    }

    @Test public void thePhotoNoticesDistinguishCc0FromTheNonfreeUnsplashLicence() throws Exception {
        String notice = text(new File(ROOT, "THIRD_PARTY_NOTICES")).replaceAll("\\s+", " ");
        assertTrue(notice.contains("Luca Bravo: CC0 1.0"));
        assertTrue(notice.contains("Jeffrey Workman: CC0 1.0"));
        assertTrue(notice.contains("It is not a free licence"));
        assertTrue(notice.contains("selling an image without significant modification"));
        assertTrue(notice.contains("replicate a similar or competing service"));
        String unsplash = text(new File(PACKAGED, "Unsplash-NOTICE.txt"));
        assertTrue(unsplash.contains("https://unsplash.com/license"));
        assertTrue(unsplash.contains("It is not a free licence"));
        assertTrue(unsplash.contains("The coast and aurora photographs carry this licence."));
        String others = text(new File(PACKAGED, "OtherLandscapes-CREDITS.txt"));
        for (String source : new String[] {"fV_qtB_sTV8", "BYcr3ER_Q3k"}) {
            assertTrue(others.contains("https://unsplash.com/photos/" + source));
        }
    }

    @Test public void thePhotoTermsAreNotReplacedByTheGplInEitherNotice() throws Exception {
        for (File file : new File[] {new File(ROOT, "THIRD_PARTY_NOTICES"),
                new File(PACKAGED, "THIRD_PARTY_NOTICES.txt")}) {
            String notice = text(file).replaceAll("\\s+", " ");
            assertTrue(file.getName(), notice.contains("These photographs keep their own terms;"
                    + " the GPL does not cover them."));
        }
    }

    @Test public void theUnsplashNoticeIsADatedSummaryOfItsCopyrightPermission() throws Exception {
        String notice = text(new File(PACKAGED, "Unsplash-NOTICE.txt")).replaceAll("\\s+", " ");
        for (String essential : new String[] {"https://unsplash.com/license",
                "As read on 2026-11-25.", "This is a summary, not the licence text.",
                "copyright permission is worldwide, irrevocable and nonexclusive",
                "downloading, copying, modifying, distributing, performing and using images from Unsplash",
                "without charge, including commercially",
                "Neither permission nor attribution to the photographer or Unsplash is required.",
                "The lake and waterfall are under CC0 1.0"}) {
            assertTrue(essential, notice.contains(essential));
        }
    }

    @Test public void theUnsplashSummaryKeepsItsSaleAndCompilationRestrictions() throws Exception {
        String notice = text(new File(PACKAGED, "Unsplash-NOTICE.txt")).replaceAll("\\s+", " ");
        assertTrue(notice.contains("forbids selling an image without significant modification"));
        assertTrue(notice.contains("compiling images to reproduce a similar or competing service"));
        assertTrue(notice.contains("For the separate service conditions, see https://unsplash.com/terms"));
    }

    /** The waterfall's CC0 dedication is tied to the bundled image and dated source records. */
    @Test public void theWaterfallCreditCarriesItsCc0PublicationEvidence() throws Exception {
        String credit = text(new File(PACKAGED, "WaterfallLandscape-CREDIT.txt"));
        for (String evidence : new String[] {"assets/landscapes/waterfall.webp",
                "Jeffrey Workman", "Licence: CC0 1.0 Universal",
                "Source: https://unsplash.com/photos/YvkH8R1zoQM", "3600 by 2400", "cropped",
                "checked on 2026-11-25",
                "https://commons.wikimedia.org/wiki/File:Peaceful_waterfall_(Unsplash).jpg",
                "https://web.archive.org/web/20170503232520/https://unsplash.com/photos/YvkH8R1zoQM",
                "https://web.archive.org/web/20170403233634/https://unsplash.com/license"}) {
            assertTrue(evidence, credit.contains(evidence));
        }
        String words = credit.replaceAll("\\s+", " ");
        assertTrue(words.contains("published on Unsplash on 23 May 2015 under the CC0"
                + " licence then used by Unsplash."));
        assertTrue(words.contains("Its archived page of 3 May 2017 and the archived licence"
                + " of 3 April 2017 document that dedication."));
        assertTrue(credit.contains("SHA-256 "
                + sha256(new File("src/main/assets/landscapes/waterfall.webp")) + "."));
    }

    /**
     * The notice travels in the app among the licence files, so it names each by its bare name,
     * which holds in the source and in the app alike; and the files it names are exactly the
     * ones the app carries there, none missing and none more.
     */
    @Test public void theNoticeNamesExactlyTheLicenceFilesTheAppCarries() throws Exception {
        // A path cut at the end of a line, after one of its slashes, is read whole.
        Matcher named = Pattern.compile("[\\w./:-]+\\.txt").matcher(
                text(new File(ROOT, "THIRD_PARTY_NOTICES")).replaceAll("/[ \\t]*\\R[ \\t]*", "/"));
        Set<String> names = new TreeSet<>();
        while (named.find()) {
            String name = named.group();
            assertTrue(name + " is a path, not a name", name.indexOf('/') < 0);
            names.add(name);
        }
        Set<String> packaged = new TreeSet<>();
        for (String name : PACKAGED.list()) {
            if (!name.startsWith(".")) packaged.add(name);
        }
        assertEquals(packaged, names);
    }

    private static void assertSame(String rootName, String packagedName) throws Exception {
        assertArrayEquals(rootName + " differs from " + packagedName,
                Files.readAllBytes(new File(ROOT, rootName).toPath()),
                Files.readAllBytes(new File(PACKAGED, packagedName).toPath()));
    }

    private static String text(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static String sha256(File file) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file.toPath()));
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) hex.append(String.format("%02x", b & 0xff));
        return hex.toString();
    }
}
