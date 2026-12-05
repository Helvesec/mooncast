package tv.mooncast.receiver;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * The styles of the app, read from its resources as Android reads them: a style of a folder
 * such as values-v31 takes the place of the one of res/values, and a style takes what it does
 * not say from its parent. For the tests that hold what a theme gives a screen.
 */
public final class StyleSheet {
    private StyleSheet() {}

    /**
     * The items {@code name} says itself, in {@code folder} where it is said there, else in
     * res/values, with its parent under the key "parent"; null where no folder says it.
     */
    public static Map<String, String> said(String folder, String name) throws Exception {
        Map<String, String> items = read(folder, name);
        return items != null || folder.equals("values") ? items : read("values", name);
    }

    /**
     * What {@code name} gives the item {@code item}, said by itself or by one of its
     * parents of the app; null when none of them says it.
     */
    public static String resolved(String folder, String name, String item) throws Exception {
        for (Map<String, String> style = said(folder, name); style != null;
                style = said(folder, style.get("parent"))) {
            if (style.containsKey(item)) return style.get(item);
            if (style.get("parent").startsWith("@android:")) return null;
        }
        return null;
    }

    private static Map<String, String> read(String folder, String name) throws Exception {
        File file = new File("src/main/res/" + folder + "/styles.xml");
        if (!file.exists()) return null;
        NodeList styles = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
                .getElementsByTagName("style");
        for (int i = 0; i < styles.getLength(); i++) {
            Element style = (Element) styles.item(i);
            if (!style.getAttribute("name").equals(name)) continue;
            Map<String, String> items = new HashMap<>();
            items.put("parent", style.getAttribute("parent"));
            NodeList found = style.getElementsByTagName("item");
            for (int j = 0; j < found.getLength(); j++) {
                Element item = (Element) found.item(j);
                items.put(item.getAttribute("name"), item.getTextContent().trim());
            }
            return items;
        }
        return null;
    }
}
