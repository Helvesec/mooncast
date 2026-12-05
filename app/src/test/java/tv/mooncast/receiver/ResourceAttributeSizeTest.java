package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/** aapt2 replaces oversized attribute strings, leaving vectors that cannot be inflated. */
public class ResourceAttributeSizeTest {
    private static final int MAX_STRING_LENGTH = 32_767;

    @Test public void everyXmlAttributeFitsTheCompiledStringPool() throws Exception {
        List<String> oversized = new ArrayList<>();
        int files = 0;
        try (Stream<Path> paths = Files.walk(Path.of("src/main/res"))) {
            for (Path path : paths.filter(Files::isRegularFile)
                    .filter(file -> file.toString().endsWith(".xml")).sorted().toList()) {
                files++;
                oversized.addAll(oversized(factory().newDocumentBuilder().parse(path.toFile()),
                        path.toString()));
            }
        }
        assertTrue("no resource XML was checked", files > 0);
        assertEquals(List.of(), oversized);
    }

    @Test public void theLimitIsAppliedToDecodedAttributeValues() throws Exception {
        assertEquals(List.of(), attributes("x".repeat(MAX_STRING_LENGTH)));
        assertEquals(List.of("fixture: pathData has 32768 UTF-16 units (maximum 32767)"),
                attributes("x".repeat(MAX_STRING_LENGTH + 1)));
        assertEquals(List.of(), attributes("&#65;".repeat(MAX_STRING_LENGTH)));
        assertEquals(List.of("fixture: pathData has 32768 UTF-16 units (maximum 32767)"),
                attributes("&#x1F3B5;".repeat(16_384)));
    }

    private static List<String> attributes(String value) throws Exception {
        String xml = "<vector><path pathData=\"" + value + "\"/></vector>";
        Document document = factory().newDocumentBuilder().parse(
                new InputSource(new StringReader(xml)));
        return oversized(document, "fixture");
    }

    private static List<String> oversized(Document document, String file) {
        List<String> oversized = new ArrayList<>();
        NodeList elements = document.getElementsByTagName("*");
        for (int i = 0; i < elements.getLength(); i++) {
            NamedNodeMap attributes = elements.item(i).getAttributes();
            for (int j = 0; j < attributes.getLength(); j++) {
                Node attribute = attributes.item(j);
                int length = attribute.getNodeValue().length();
                if (length > MAX_STRING_LENGTH) {
                    oversized.add(file + ": " + attribute.getNodeName() + " has " + length
                            + " UTF-16 units (maximum " + MAX_STRING_LENGTH + ")");
                }
            }
        }
        return oversized;
    }

    private static DocumentBuilderFactory factory() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory;
    }
}
