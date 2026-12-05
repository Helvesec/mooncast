package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public final class XmlPlistTest {
    // Written by Python's standard-library plistlib (FMT_XML), not by this codec.
    private static final String PYTHON_FIXTURE =
            "PD94bWwgdmVyc2lvbj0iMS4wIiBlbmNvZGluZz0iVVRGLTgiPz4KPCFET0NUWVBFIHBsaXN0IFBVQkxJQyAiLS8vQXBwbGUvL0RURCBQTElTVCAxLjAvL0VOIiAiaHR0cDovL3d3dy5hcHBsZS5jb20vRFREcy9Qcm9wZXJ0eUxpc3QtMS4wLmR0ZCI+CjxwbGlzdCB2ZXJzaW9uPSIxLjAiPgo8ZGljdD4KCTxrZXk+Q29udGVudC1Mb2NhdGlvbjwva2V5PgoJPHN0cmluZz5odHRwOi8vZXhhbXBsZS5jb20vYSBiLm0zdTg/eD0xJmFtcDt5PSZsdDsyJmd0Ozwvc3RyaW5nPgoJPGtleT5TdGFydC1Qb3NpdGlvbjwva2V5PgoJPHJlYWw+MC4yNTwvcmVhbD4KCTxrZXk+YmlnPC9rZXk+Cgk8aW50ZWdlcj4xMDk5NTExNjI3Nzc2PC9pbnRlZ2VyPgoJPGtleT5jb3VudDwva2V5PgoJPGludGVnZXI+LTM8L2ludGVnZXI+Cgk8a2V5PmRhdGE8L2tleT4KCTxkYXRhPgoJQUFFQ0F3UUZCZ2NJQ1FvTERBME9EeEFSRWhNVUZSWVhHQmthR3h3ZEhoOGdJU0lqSkNVbUp3PT0KCTwvZGF0YT4KCTxrZXk+ZW1wdHk8L2tleT4KCTxkaWN0Lz4KCTxrZXk+ZW1wdHlMaXN0PC9rZXk+Cgk8YXJyYXkvPgoJPGtleT5mbGFnPC9rZXk+Cgk8dHJ1ZS8+Cgk8a2V5Pmxpc3Q8L2tleT4KCTxhcnJheT4KCQk8aW50ZWdlcj4xPC9pbnRlZ2VyPgoJCTxzdHJpbmc+ZGV1eDwvc3RyaW5nPgoJCTxkaWN0PgoJCQk8a2V5Pms8L2tleT4KCQkJPHN0cmluZz52IMOpIPCfk7o8L3N0cmluZz4KCQk8L2RpY3Q+Cgk8L2FycmF5PgoJPGtleT5vZmY8L2tleT4KCTxmYWxzZS8+Cgk8a2V5PnRleHQ8L2tleT4KCTxzdHJpbmc+ICBzcGFjZWQgJmFtcDsgJmx0O3RhZ2dlZCZndDsgInF1b3RlZCIKPC9zdHJpbmc+Cgk8a2V5PndoZW48L2tleT4KCTxkYXRlPjIwMjYtMTEtMTRUMTI6MzA6NDVaPC9kYXRlPgo8L2RpY3Q+CjwvcGxpc3Q+Cg==";
    // The same writer's output for the values of writesByteForByteWhatAnIndependentWriterWrites.
    private static final String PYTHON_PLAYBACK_INFO =
            "PD94bWwgdmVyc2lvbj0iMS4wIiBlbmNvZGluZz0iVVRGLTgiPz4KPCFET0NUWVBFIHBsaXN0IFBVQkxJQyAiLS8vQXBwbGUvL0RURCBQTElTVCAxLjAvL0VOIiAiaHR0cDovL3d3dy5hcHBsZS5jb20vRFREcy9Qcm9wZXJ0eUxpc3QtMS4wLmR0ZCI+CjxwbGlzdCB2ZXJzaW9uPSIxLjAiPgo8ZGljdD4KCTxrZXk+Y291bnQ8L2tleT4KCTxpbnRlZ2VyPi0zPC9pbnRlZ2VyPgoJPGtleT5kdXJhdGlvbjwva2V5PgoJPHJlYWw+ODMuMTI0Nzk0PC9yZWFsPgoJPGtleT5pbmZvPC9rZXk+Cgk8ZGljdC8+Cgk8a2V5PmxvYWRlZFRpbWVSYW5nZXM8L2tleT4KCTxhcnJheT4KCQk8ZGljdD4KCQkJPGtleT5kdXJhdGlvbjwva2V5PgoJCQk8cmVhbD41MS41PC9yZWFsPgoJCQk8a2V5PnN0YXJ0PC9rZXk+CgkJCTxyZWFsPjAuMDwvcmVhbD4KCQk8L2RpY3Q+Cgk8L2FycmF5PgoJPGtleT5uYW1lPC9rZXk+Cgk8c3RyaW5nPmEgJmFtcDsgYiAmbHQ7YyZndDsgw6kg8J+Tujwvc3RyaW5nPgoJPGtleT5wbGF5YmFja0J1ZmZlckVtcHR5PC9rZXk+Cgk8ZmFsc2UvPgoJPGtleT5wb3NpdGlvbjwva2V5PgoJPHJlYWw+MC4wPC9yZWFsPgoJPGtleT5yYXRlPC9rZXk+Cgk8cmVhbD4xLjA8L3JlYWw+Cgk8a2V5PnJlYWR5VG9QbGF5PC9rZXk+Cgk8dHJ1ZS8+Cgk8a2V5PnNlZWthYmxlVGltZVJhbmdlczwva2V5PgoJPGFycmF5Lz4KCTxrZXk+d2hlbjwva2V5PgoJPGRhdGU+MjAyNi0xMS0xNFQxMjozMDo0NVo8L2RhdGU+CjwvZGljdD4KPC9wbGlzdD4K";

    @Test
    public void readsEveryValueKindOfAnIndependentDocument() throws Exception {
        byte[] document = Base64.getDecoder().decode(PYTHON_FIXTURE);
        assertTrue(XmlPlist.looksLikeXml(document));
        Map<String, Object> decoded = XmlPlist.readDictionary(document);
        assertEquals("http://example.com/a b.m3u8?x=1&y=<2>", decoded.get("Content-Location"));
        assertEquals(0.25, decoded.get("Start-Position"));
        assertEquals(1L << 40, decoded.get("big"));
        assertEquals(-3L, decoded.get("count"));
        byte[] data = new byte[40];
        for (int i = 0; i < data.length; i++) data[i] = (byte) i;
        assertArrayEquals(data, (byte[]) decoded.get("data"));
        assertEquals(Map.of(), decoded.get("empty"));
        assertEquals(List.of(), decoded.get("emptyList"));
        assertEquals(true, decoded.get("flag"));
        assertEquals(false, decoded.get("off"));
        assertEquals(List.of(1L, "deux", Map.of("k", "v é 📺")), decoded.get("list"));
        assertEquals("  spaced & <tagged> \"quoted\"\n", decoded.get("text"));
        assertEquals(Instant.parse("2026-11-14T12:30:45Z"),
                ((Date) decoded.get("when")).toInstant());
        assertEquals(12, decoded.size());
        assertThrows(UnsupportedOperationException.class, () -> decoded.put("new", "value"));
    }

    @Test
    public void writesByteForByteWhatAnIndependentWriterWrites() throws Exception {
        Map<String, Object> range = new LinkedHashMap<>();
        range.put("duration", 51.5);
        range.put("start", 0.0);
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("count", -3L);
        info.put("duration", 83.124794);
        info.put("info", Map.of());
        info.put("loadedTimeRanges", List.of(range));
        info.put("name", "a & b <c> é 📺");
        info.put("playbackBufferEmpty", false);
        info.put("position", 0.0);
        info.put("rate", 1.0);
        info.put("readyToPlay", true);
        info.put("seekableTimeRanges", List.of());
        info.put("when", Date.from(Instant.parse("2026-11-14T12:30:45.900Z")));
        assertEquals(new String(Base64.getDecoder().decode(PYTHON_PLAYBACK_INFO),
                StandardCharsets.UTF_8), new String(XmlPlist.write(info), StandardCharsets.UTF_8));
    }

    @Test
    public void whatItWritesReadsBackEqual() throws Exception {
        Map<String, Object> expected = new LinkedHashMap<>();
        expected.put("text", "line\r\nnext\ttab ]]> &amp; 'single' \"double\"");
        expected.put("", "empty key");
        expected.put("blank", "");
        expected.put("small", 0.00001);
        expected.put("large", 1.5e20);
        expected.put("negative", -0.75);
        expected.put("min", Long.MIN_VALUE);
        expected.put("data", new byte[] {0, 1, (byte) 0xff, 0x7f});
        expected.put("noData", new byte[0]);
        expected.put("nested", List.of(List.of(Map.of("deep", List.of(true, false)))));
        Map<String, Object> actual = XmlPlist.readDictionary(XmlPlist.write(expected));
        assertEquals(expected.keySet(), actual.keySet());
        for (String key : expected.keySet()) {
            if (expected.get(key) instanceof byte[]) {
                assertArrayEquals((byte[]) expected.get(key), (byte[]) actual.get(key));
            } else if (key.equals("text")) {
                // XML has one line end: the pair written as a reference and a line feed.
                assertEquals(expected.get(key), actual.get(key));
            } else {
                assertEquals(key, expected.get(key), actual.get(key));
            }
        }
        assertFalse(new String(XmlPlist.write(expected), StandardCharsets.UTF_8).contains("E20"));
    }

    @Test
    public void aUidIsWrittenAsTheDictionaryTheFormatHasForIt() throws Exception {
        assertEquals(Map.of("CF$UID", 7L),
                XmlPlist.read(XmlPlist.write(new PlistUid(7))));
    }

    @Test
    public void readsTheLooserFormsADocumentMayTake() throws Exception {
        String document = "﻿<?xml version=\"1.0\"?>\r\n<!-- note -->\r\n"
                + "<!DOCTYPE plist [ <!ENTITY x \"y\"> ]>\r\n<plist version='1.0'>"
                + "<dict><key>a</key><string><![CDATA[<raw> & ]]>t&#233;&#x1F4FA;</string>"
                + "<!-- inside --><key>b</key><true></true><key>c</key><integer> 0x10 </integer>"
                + "<key>d</key><string/><key>e</key><real>1e-05</real>"
                + "<key>f</key><string>one\r\ntwo\rthree</string></dict></plist>\r\n";
        Map<String, Object> decoded = XmlPlist.readDictionary(
                document.getBytes(StandardCharsets.UTF_8));
        assertEquals("<raw> & té📺", decoded.get("a"));
        assertEquals(true, decoded.get("b"));
        assertEquals(16L, decoded.get("c"));
        assertEquals("", decoded.get("d"));
        assertEquals(0.00001, decoded.get("e"));
        assertEquals("one\ntwo\nthree", decoded.get("f"));
    }

    @Test
    public void refusesWhatIsNoPropertyList() {
        expect("<plist><dict><key>a</key></dict></plist>", BplistException.Reason.MALFORMED);
        expect("<plist><dict><string>a</string></dict></plist>", BplistException.Reason.MALFORMED);
        expect("<plist><dict><key>a</key><true/><key>a</key><true/></dict></plist>",
                BplistException.Reason.MALFORMED);
        expect("<plist><array><true/></dict></plist>", BplistException.Reason.MALFORMED);
        expect("<plist><string>open</plist>", BplistException.Reason.MALFORMED);
        expect("<plist><string>a</string>", BplistException.Reason.MALFORMED);
        expect("<plist><string>a</string></plist><plist/>", BplistException.Reason.MALFORMED);
        expect("<plist/>", BplistException.Reason.MALFORMED);
        expect("<html><body/></html>", BplistException.Reason.MALFORMED);
        expect("<plist><integer>twelve</integer></plist>", BplistException.Reason.MALFORMED);
        expect("<plist><integer>99999999999999999999</integer></plist>",
                BplistException.Reason.MALFORMED);
        expect("<plist><real>NaN</real></plist>", BplistException.Reason.MALFORMED);
        expect("<plist><date>yesterday</date></plist>", BplistException.Reason.MALFORMED);
        expect("<plist><data>!!!!</data></plist>", BplistException.Reason.MALFORMED);
        expect("<plist><string>&unknown;</string></plist>", BplistException.Reason.MALFORMED);
        expect("<plist><string>&#0;</string></plist>", BplistException.Reason.MALFORMED);
        expect("<plist><set><true/></set></plist>", BplistException.Reason.UNSUPPORTED_TYPE);
        expect("", BplistException.Reason.MALFORMED);
        assertEquals(BplistException.Reason.MALFORMED, assertThrows(BplistException.class,
                () -> XmlPlist.read(new byte[] {'<', 'p', (byte) 0xff})).reason());
        assertEquals(BplistException.Reason.UNSUPPORTED_TYPE, assertThrows(BplistException.class,
                () -> XmlPlist.readDictionary("<plist><array/></plist>"
                        .getBytes(StandardCharsets.UTF_8))).reason());
    }

    @Test
    public void anEntityDeclaredByTheDocumentIsNeverExpanded() {
        // The declaration is skipped, so the reference names nothing: no expansion, no fetch.
        expect("<!DOCTYPE plist [ <!ENTITY big \"aaaaaaaaaa\"> ]><plist><string>&big;</string>"
                + "</plist>", BplistException.Reason.MALFORMED);
    }

    @Test
    public void keepsTheLimitsOfTheBinaryForm() throws Exception {
        StringBuilder deep = new StringBuilder("<plist>");
        for (int i = 0; i < BplistCodec.MAX_DEPTH; i++) deep.append("<array>");
        deep.append("<true/>");
        for (int i = 0; i < BplistCodec.MAX_DEPTH; i++) deep.append("</array>");
        expect(deep + "</plist>", BplistException.Reason.LIMIT_EXCEEDED);

        StringBuilder wide = new StringBuilder("<plist><array>");
        for (int i = 0; i <= BplistCodec.MAX_CONTAINER_ITEMS; i++) wide.append("<true/>");
        expect(wide + "</array></plist>", BplistException.Reason.LIMIT_EXCEEDED);

        assertEquals(BplistException.Reason.LIMIT_EXCEEDED, assertThrows(BplistException.class,
                () -> XmlPlist.read(new byte[BplistCodec.MAX_BYTES + 1])).reason());

        Object nested = "leaf";
        for (int i = 0; i < BplistCodec.MAX_DEPTH; i++) nested = List.of(nested);
        Object overDepth = nested;
        assertEquals(BplistException.Reason.LIMIT_EXCEEDED, assertThrows(BplistException.class,
                () -> XmlPlist.write(overDepth)).reason());
        List<Object> cycle = new ArrayList<>();
        cycle.add(cycle);
        assertEquals(BplistException.Reason.MALFORMED, assertThrows(BplistException.class,
                () -> XmlPlist.write(cycle)).reason());
        assertEquals(BplistException.Reason.UNSUPPORTED_TYPE, assertThrows(BplistException.class,
                () -> XmlPlist.write("bell \u0007")).reason());
        assertEquals(BplistException.Reason.UNSUPPORTED_TYPE, assertThrows(BplistException.class,
                () -> XmlPlist.write(Double.POSITIVE_INFINITY)).reason());
    }

    @Test
    public void tellsTheTwoFormsApart() throws Exception {
        assertFalse(XmlPlist.looksLikeXml(BplistCodec.write(Map.of("a", 1L))));
        assertFalse(XmlPlist.looksLikeXml(new byte[0]));
        assertTrue(XmlPlist.looksLikeXml(" \r\n<plist/>".getBytes(StandardCharsets.UTF_8)));
    }

    private static void expect(String document, BplistException.Reason reason) {
        assertEquals(document, reason, assertThrows(BplistException.class,
                () -> XmlPlist.read(document.getBytes(StandardCharsets.UTF_8))).reason());
    }
}
