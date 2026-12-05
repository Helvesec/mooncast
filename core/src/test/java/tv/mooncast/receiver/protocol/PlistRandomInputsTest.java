package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import tv.mooncast.receiver.RandomInputs;

/** The two readers of property lists fed at random: see {@link RandomInputs}. */
public final class PlistRandomInputsTest {
    /** Lists of the shapes senders write, with every type the readers take. */
    private static List<Object> lists() {
        Map<String, Object> session = new LinkedHashMap<>();
        session.put("timingPort", 54321L);
        session.put("name", "iPhone de l’été 📱");
        session.put("model", "iPhone18,1");
        session.put("ekey", new byte[72]);
        session.put("eiv", new byte[16]);
        session.put("isScreenMirroringSession", true);
        Map<String, Object> screen = new LinkedHashMap<>();
        screen.put("type", 110L);
        screen.put("streamConnectionID", -3_000_000_000L);
        Map<String, Object> sound = new LinkedHashMap<>();
        sound.put("type", 96L);
        sound.put("ct", 2L);
        sound.put("spf", 352L);
        sound.put("latencyMs", 12.5);
        Map<String, Object> play = new LinkedHashMap<>();
        play.put("Content-Location", "https://media.example/v/master.m3u8?t=1&u=<&>");
        play.put("Start-Position-Seconds", 0.0);
        play.put("uuid", new PlistUid(7));
        play.put("since", new Date(1_700_000_000_000L));
        play.put("streams", List.of(screen, sound, List.of(), Map.of()));
        play.put("deep", List.of(List.of(List.of(Map.of("a", List.of("b", 1L, false))))));
        return List.of(session, Map.of("streams", List.of(screen, sound)), play,
                List.of("alone", 1L), "text", 42L);
    }

    private static byte[][] binary() throws BplistException {
        List<Object> lists = lists();
        byte[][] samples = new byte[lists.size()][];
        for (int i = 0; i < samples.length; i++) samples[i] = BplistCodec.write(lists.get(i));
        return samples;
    }

    private static byte[][] xml() throws BplistException {
        List<Object> lists = lists();
        byte[][] samples = new byte[lists.size() + 2][];
        for (int i = 0; i < lists.size(); i++) samples[i] = XmlPlist.write(lists.get(i));
        samples[lists.size()] = ("<?xml version=\"1.0\"?><!DOCTYPE plist PUBLIC \"-//Apple//DTD"
                + " PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\" [<!ENTITY"
                + " a \"b\">]><plist version=\"1.0\"><!-- c --><dict><key>k&amp;&#65;&#x42;</key>"
                + "<array><true/><false/><real>1e3</real><integer>-0</integer><data>AAEC\nAw=="
                + "</data><date>2026-11-16T10:00:00Z</date><string/></array></dict></plist>")
                .getBytes(StandardCharsets.UTF_8);
        samples[lists.size() + 1] = "﻿ \n<plist><string>&lt;![CDATA[x]]&gt;</string></plist>"
                .getBytes(StandardCharsets.UTF_8);
        return samples;
    }

    @Test public void whateverItsBytesABinaryListIsReadOrRefusedAsTheReaderSays()
            throws Exception {
        RandomInputs.Fed fed = RandomInputs.feed("the reader of binary property lists", 30_000,
                RandomInputs.from(binary()), BplistException.class, input -> {
                    // As it is written, then as a tree, which is how a request is read; and
                    // what was read is written again, as what the receiver answers is.
                    BplistCodec.read(input);
                    BplistCodec.write(BplistCodec.readTree(input));
                });
        assertTrue("some are read and some refused: " + fed,
                fed.refused > 0 && fed.refused < fed.inputs);
    }

    @Test public void whateverItsTextAnXmlListIsReadOrRefusedAsTheReaderSays() throws Exception {
        RandomInputs.Fed fed = RandomInputs.feed("the reader of XML property lists", 30_000,
                RandomInputs.from(xml()), BplistException.class, input -> {
                    XmlPlist.looksLikeXml(input);
                    XmlPlist.write(XmlPlist.read(input));
                });
        assertTrue("some are read and some refused: " + fed,
                fed.refused > 0 && fed.refused < fed.inputs);
    }
}
