package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/** Each displayed photograph has one source and one applicable licence throughout the package. */
public class CardLandscapeLicensesTest {
    private static final File CREDITS = new File("src/main/assets/licenses");
    private record Photo(CardLandscape scene, String author, String source,
            String licence, String creditFile) {}
    private static final List<Photo> PHOTOS = List.of(
            new Photo(CardLandscape.LAKE, "Luca Bravo", "zAjdgNXsMeg", "CC0 1.0",
                    "LakeLandscape-CREDIT.txt"),
            new Photo(CardLandscape.COAST, "Marcreation", "fV_qtB_sTV8", "Unsplash License",
                    "OtherLandscapes-CREDITS.txt"),
            new Photo(CardLandscape.WATERFALL, "Jeffrey Workman", "YvkH8R1zoQM", "CC0 1.0",
                    "WaterfallLandscape-CREDIT.txt"),
            new Photo(CardLandscape.AURORA, "Francesco Ungaro", "BYcr3ER_Q3k", "Unsplash License",
                    "OtherLandscapes-CREDITS.txt"));
    private static final Pattern ASSET = Pattern.compile("(?m)^assets/(landscapes/[^\\s]+)$");

    @Test public void eachPhotoHasOneCreditWithItsSourceAndDisplayedLicence() throws Exception {
        Set<CardLandscape> scenes = new TreeSet<>();
        Set<String> assets = new TreeSet<>();
        List<File> files = Arrays.asList(CREDITS.listFiles((dir, name) -> name.contains("-CREDIT")));
        for (Photo photo : PHOTOS) {
            scenes.add(photo.scene);
            assets.add(photo.scene.asset);
            assertEquals(photo.author + " · " + photo.licence, photo.scene.credit);
            List<String> namedBy = new ArrayList<>();
            for (File file : files) {
                String text = text(file);
                Matcher named = ASSET.matcher(text);
                while (named.find()) {
                    if (!named.group(1).equals(photo.scene.asset)) continue;
                    namedBy.add(file.getName());
                    int start = named.end();
                    Matcher following = ASSET.matcher(text);
                    int end = following.find(start) ? following.start() : text.length();
                    String entry = text.substring(start, end);
                    assertTrue(photo.scene.asset + " photographer", entry.contains(photo.author));
                    assertTrue(photo.scene.asset + " source", Pattern.compile("(?m)^Source: "
                            + Pattern.quote("https://unsplash.com/photos/" + photo.source) + "$")
                            .matcher(entry).find());
                    assertTrue(photo.scene.asset + " licence", text.contains("Licence: " + photo.licence));
                }
            }
            assertEquals(photo.scene.asset + " has exactly one credit", List.of(photo.creditFile), namedBy);
        }
        assertEquals(Set.of(CardLandscape.values()), scenes);
        Set<String> credited = new TreeSet<>();
        for (File file : files) {
            Matcher named = ASSET.matcher(text(file));
            while (named.find()) credited.add(named.group(1));
        }
        assertEquals("all credited assets are displayed", assets, credited);
    }

    @Test public void bothNoticesBindEachPhotographerAndLicenceToTheCorrectAsset() throws Exception {
        for (File file : List.of(new File("../THIRD_PARTY_NOTICES"),
                new File(CREDITS, "THIRD_PARTY_NOTICES.txt"))) {
            List<String> entries = Arrays.stream(text(file).split("(?m)^- "))
                    .map(s -> s.replaceAll("\\s+", " "))
                    .filter(s -> s.contains("Packaged as assets/landscapes/")).toList();
            Set<String> mentioned = new TreeSet<>();
            for (String entry : entries) mentioned.addAll(assetsIn(entry));
            assertEquals(Set.of("assets/landscapes/lake.webp", "assets/landscapes/coast.webp",
                    "assets/landscapes/waterfall.webp", "assets/landscapes/aurora.webp"), mentioned);
            for (Photo photo : PHOTOS) {
                List<String> byAuthor = entries.stream().filter(s -> s.contains(photo.author)).toList();
                List<String> byAsset = entries.stream()
                        .filter(s -> assetsIn(s).contains("assets/" + photo.scene.asset)).toList();
                assertEquals(photo.author + " has one notice entry", 1, byAuthor.size());
                assertEquals(photo.scene.asset + " has one notice entry", byAuthor, byAsset);
                assertTrue(photo.author + " licence", byAuthor.get(0).contains(": " + photo.licence));
            }
        }
    }

    private static String text(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static Set<String> assetsIn(String entry) {
        int start = entry.indexOf("Packaged as ") + "Packaged as ".length();
        String names = entry.substring(start, entry.indexOf(". ", start));
        Set<String> assets = new TreeSet<>();
        for (String name : names.split(" and ")) {
            assets.add(name.startsWith("assets/") ? name : "assets/landscapes/" + name);
        }
        return assets;
    }
}
