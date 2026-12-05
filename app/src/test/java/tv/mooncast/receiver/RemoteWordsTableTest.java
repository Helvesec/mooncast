package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * The approved words of the card and its service are copied from this test resource to the
 * application resources. The only transformation is the typographic apostrophe used by the app.
 */
public class RemoteWordsTableTest {
    private static final String TABLE =
            "src/test/resources/words/MOTS-fenetre-telecommande-20261120.json";
    /**
     * The texts of the card not in the table yet, each with the key of the table whose words
     * it carries to the letter until its own are posed from a new copy of the table; none since
     * the words of the page of the setting itself were posed (20 November 2026, evening). Once
     * in the table, a text is out of this list.
     */
    private static final Map<String, String> PROVISIONAL =
            Map.of();

    /**
     * Each text of the table, French and English, posed as the table writes it; none missing,
     * the three of the card of the music held among them. Each text not in it yet carries the words of the text of
     * the table it stands in for, to the letter.
     */
    @Test public void everyTextIsPosedToTheLetter() throws Exception {
        Map<String, String> english = resources("values");
        Map<String, String> french = resources("values-fr");
        Map<String, String[]> table = table();
        assertEquals(35, table.size());
        for (Map.Entry<String, String[]> entry : table.entrySet()) {
            String key = entry.getKey();
            assertEquals(key, posed(entry.getValue()[0]), french.get(key));
            assertEquals(key, posed(entry.getValue()[1]), english.get(key));
        }
        for (Map.Entry<String, String> provisional : PROVISIONAL.entrySet()) {
            String key = provisional.getKey();
            assertFalse(key + " is in the table now: out of PROVISIONAL",
                    table.containsKey(key));
            String[] standIn = table.get(provisional.getValue());
            assertEquals(key, posed(standIn[0]), french.get(key));
            assertEquals(key, posed(standIn[1]), english.get(key));
        }
    }

    /**
     * Every text the card says, and the name and the words of the service, come from the
     * table, but those it does not have yet ({@link #PROVISIONAL}), which are texts of the
     * card; the line "Répondez à la question" is gone with its key, the screen of
     * Accessibility having two lines.
     */
    @Test public void noTextOfTheCardIsLeftOutOfTheTable() throws Exception {
        Set<String> said = new HashSet<>(Arrays.asList("card_remote_name",
                "card_remote_description", "home_open_settings"));
        for (Field field : R.string.class.getFields()) {
            int id = field.getInt(null);
            for (int text : RemoteWords.TEXTS) {
                if (text == id) said.add(field.getName());
            }
        }
        assertEquals(RemoteWords.TEXTS.length + 3, said.size());
        assertTrue(said.toString(), said.containsAll(PROVISIONAL.keySet()));
        said.removeAll(PROVISIONAL.keySet());
        assertTrue(said.toString(), table().keySet().containsAll(said));
        for (String folder : new String[] {"values", "values-fr"}) {
            assertFalse(folder, resources(folder).containsKey("home_remote_step_warning"));
        }
    }

    /** {@code text} of the table as the resources carry it: the apostrophe of the repo. */
    private static String posed(String text) {
        return text.replace('\'', '’');
    }

    /** The texts of {@code src/main/res/<folder>/strings.xml} by their names. */
    private static Map<String, String> resources(String folder) throws Exception {
        NodeList declared = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new File("src/main/res/" + folder + "/strings.xml"))
                .getElementsByTagName("string");
        Map<String, String> texts = new HashMap<>();
        for (int i = 0; i < declared.getLength(); i++) {
            Element text = (Element) declared.item(i);
            texts.put(text.getAttribute("name"), text.getTextContent());
        }
        return texts;
    }

    /**
     * The table: for each key, its French and its English. The file is a list of objects
     * whose every value is a string ({@code cle}, {@code fr}, {@code en}), read here without a
     * library of JSON, which the tests of the app do not have.
     */
    private static Map<String, String[]> table() throws Exception {
        List<String> strings = strings(new String(Files.readAllBytes(new File(TABLE).toPath()),
                StandardCharsets.UTF_8));
        Map<String, String[]> table = new LinkedHashMap<>();
        String[] entry = null;
        for (int i = 0; i + 1 < strings.size(); i += 2) {
            String name = strings.get(i);
            String value = strings.get(i + 1);
            switch (name) {
                case "cle":
                    entry = new String[2];
                    assertEquals(value, null, table.put(value, entry));
                    break;
                case "fr":
                    entry[0] = value;
                    break;
                case "en":
                    entry[1] = value;
                    break;
                default:
                    throw new AssertionError("unknown field " + name);
            }
        }
        assertEquals(0, strings.size() % 2);
        for (Map.Entry<String, String[]> each : table.entrySet()) {
            assertTrue(each.getKey(), each.getValue()[0] != null && each.getValue()[1] != null);
        }
        return table;
    }

    /** The strings of {@code json}, in their order, their escapes undone. */
    private static List<String> strings(String json) {
        List<String> strings = new ArrayList<>();
        for (int at = json.indexOf('"'); at >= 0; at = json.indexOf('"', at + 1)) {
            StringBuilder text = new StringBuilder();
            for (at++; json.charAt(at) != '"'; at++) {
                char c = json.charAt(at);
                if (c != '\\') {
                    text.append(c);
                    continue;
                }
                char escaped = json.charAt(++at);
                switch (escaped) {
                    case 'n': text.append('\n'); break;
                    case 't': text.append('\t'); break;
                    case 'r': text.append('\r'); break;
                    case 'b': text.append('\b'); break;
                    case 'f': text.append('\f'); break;
                    case 'u':
                        text.append((char) Integer.parseInt(json.substring(at + 1, at + 5), 16));
                        at += 4;
                        break;
                    default: text.append(escaped);
                }
            }
            strings.add(text.toString());
        }
        return strings;
    }
}
