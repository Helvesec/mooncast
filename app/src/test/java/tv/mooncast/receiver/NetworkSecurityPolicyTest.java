package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

public final class NetworkSecurityPolicyTest {
    private static final String TOOLS = "http://schemas.android.com/tools";

    @Test public void senderHostedHttpMediaIsAnExplicitAndBoundedException() throws Exception {
        File policy = new File("src/main/res/xml/network_security_config.xml");
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Document document = factory.newDocumentBuilder().parse(policy);
        Element base = (Element) document.getElementsByTagName("base-config").item(0);

        assertEquals("true", base.getAttribute("cleartextTrafficPermitted"));
        assertEquals("InsecureBaseConfiguration", base.getAttributeNS(TOOLS, "ignore"));

        String source = new String(Files.readAllBytes(policy.toPath()), StandardCharsets.UTF_8);
        assertTrue(source, source.contains("a sender's address is not known in advance"));
        assertTrue(source, source.contains("MediaAddress in the receiver core"));
    }
}
