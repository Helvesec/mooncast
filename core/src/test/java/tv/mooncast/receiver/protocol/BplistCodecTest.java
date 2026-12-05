package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public final class BplistCodecTest {
    // Written by Python's standard-library plistlib (FMT_BINARY), not by this codec.
    private static final String PYTHON_FIXTURE =
            "YnBsaXN0MDDXAQIDBAUGBwgJCgsMDg9TZWl2V2VuYWJsZWRUbmFtZVhuZWdhdGl2ZVlxdWFsaWZpZXJadGltaW5nUG9ydFR3aWRlQwD/EAltAE0AbwBvAG4AQwBhAHMAdAAgAOkAINg93PoT//////////mhDVp0eHRBaXJQbGF5ERd6EwAAAQAAAAAACBcbIygxO0ZLT1BrdHaBhAAAAAAAAAEBAAAAAAAAABAAAAAAAAAAAAAAAAAAAACN";
    private static final String PYTHON_OVER_DEPTH =
            "YnBsaXN0MDChAaECoQOhBKEFoQahB6EIoQmhCqELoQyhDaEOoQ+hEKERoRKhE6EUoRWhFqEXoRihGaEaoRuhHKEdoR6hH6EgVGxlYWYICgwOEBIUFhgaHB4gIiQmKCosLjAyNDY4Ojw+QEJERkgAAAAAAAABAQAAAAAAAAAhAAAAAAAAAAAAAAAAAAAATQ==";
    // Independent Python plistlib output with two IEEE-754 real numbers.
    private static final String PYTHON_REAL_FIXTURE =
            "YnBsaXN0MDDSAQIDBFtyZWZyZXNoUmF0ZVZhc3BlY3QjQE4AAAAAAAAjP/gAAAAAAAAIDRkgKQAAAAAAAAEBAAAAAAAAAAUAAAAAAAAAAAAAAAAAAAAy";

    @Test
    public void readsIndependentBinaryFixtureIncludingSignedAndWideIntegers() throws Exception {
        Map<String, Object> decoded = BplistCodec.readDictionary(
                Base64.getDecoder().decode(PYTHON_FIXTURE));
        assertEquals(List.of("txtAirPlay"), decoded.get("qualifier"));
        assertEquals(6010L, decoded.get("timingPort"));
        assertArrayEquals(new byte[] {0, (byte) 0xff, 0x10}, (byte[]) decoded.get("eiv"));
        assertEquals(true, decoded.get("enabled"));
        assertEquals(-7L, decoded.get("negative"));
        assertEquals(1L << 40, decoded.get("wide"));
        assertEquals("MoonCast é 📺", decoded.get("name"));
        assertThrows(UnsupportedOperationException.class,
                () -> decoded.put("new", "value"));
    }

    @Test
    public void writesAndReadsNestedControlValuesAcrossExtendedLengthBoundary()
            throws Exception {
        Map<String, Object> expected = new LinkedHashMap<>();
        expected.put("name", "Écran 📺");
        expected.put("active", false);
        expected.put("timingPort", 65536L);
        expected.put("negative", -1L);
        expected.put("eiv", new byte[] {0, 1, (byte) 0xff});
        List<Object> many = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            many.add((long) i);
        }
        expected.put("displays", many);
        expected.put("nested", Map.of("qualifier", List.of("txtAirPlay")));

        byte[] encoded = BplistCodec.write(expected);
        assertTrue(encoded.length < 1024);
        Map<String, Object> actual = BplistCodec.readDictionary(encoded);
        assertEquals(expected.get("name"), actual.get("name"));
        assertEquals(expected.get("active"), actual.get("active"));
        assertEquals(expected.get("timingPort"), actual.get("timingPort"));
        assertEquals(expected.get("negative"), actual.get("negative"));
        assertArrayEquals((byte[]) expected.get("eiv"), (byte[]) actual.get("eiv"));
        assertEquals(many, actual.get("displays"));
        assertEquals(expected.get("nested"), actual.get("nested"));
        assertThrows(UnsupportedOperationException.class,
                () -> ((List<?>) actual.get("displays")).clear());
    }

    @Test
    public void rejectsCyclesAndDuplicateDictionaryKeysInWireReferences() throws Exception {
        byte[] cyclic = BplistCodec.write(List.of("child"));
        cyclic[9] = 0; // root array now references its own object index
        expectReason(cyclic, BplistException.Reason.MALFORMED);

        Map<String, Object> values = new LinkedHashMap<>();
        values.put("a", 1L);
        values.put("b", 2L);
        byte[] duplicateKey = BplistCodec.write(values);
        duplicateKey[10] = duplicateKey[9]; // second key ref now names the first key
        expectReason(duplicateKey, BplistException.Reason.MALFORMED);
    }

    @Test
    public void rejectsInvalidOffsetsAndOversizedTrailerBeforeObjectAllocation()
            throws Exception {
        byte[] invalidOffset = BplistCodec.write(Map.of("k", 1L));
        int trailer = invalidOffset.length - 32;
        int tableStart = (int) readEight(invalidOffset, trailer + 24);
        invalidOffset[tableStart] = (byte) tableStart;
        expectReason(invalidOffset, BplistException.Reason.MALFORMED);

        byte[] tooManyObjects = BplistCodec.write(true);
        trailer = tooManyObjects.length - 32;
        tooManyObjects[trailer + 14] = 0x10;
        tooManyObjects[trailer + 15] = 0x01; // 4097 objects
        expectReason(tooManyObjects, BplistException.Reason.LIMIT_EXCEEDED);

        byte[] tooLarge = new byte[BplistCodec.MAX_BYTES + 1];
        expectReason(tooLarge, BplistException.Reason.LIMIT_EXCEEDED);
    }

    @Test
    public void rejectsUnsupportedMarkersAndMalformedText() throws Exception {
        byte[] real = BplistCodec.write(true);
        real[8] = 0x21; // unsupported real number width
        expectReason(real, BplistException.Reason.UNSUPPORTED_TYPE);

        byte[] invalidUnicode = BplistCodec.write("é");
        invalidUnicode[9] = (byte) 0xd8;
        invalidUnicode[10] = 0; // unmatched high surrogate
        expectReason(invalidUnicode, BplistException.Reason.MALFORMED);

        byte[] nonAscii = BplistCodec.write("ascii");
        nonAscii[9] = (byte) 0xff;
        expectReason(nonAscii, BplistException.Reason.MALFORMED);
    }

    @Test
    public void realNumbersInteroperateWithIndependentPlistlibAndRejectNonFinite()
            throws Exception {
        Map<String, Object> parsed = BplistCodec.readDictionary(
                Base64.getDecoder().decode(PYTHON_REAL_FIXTURE));
        assertEquals(60.0, parsed.get("refreshRate"));
        assertEquals(1.5, parsed.get("aspect"));

        byte[] encoded = BplistCodec.write(Map.of("refreshRate", 30.0));
        assertEquals(30.0, BplistCodec.readDictionary(encoded).get("refreshRate"));
        byte[] nonFinite = BplistCodec.write(30.0);
        nonFinite[9] = (byte) 0x7f;
        nonFinite[10] = (byte) 0xf0;
        for (int i = 11; i < 17; i++) nonFinite[i] = 0;
        expectReason(nonFinite, BplistException.Reason.MALFORMED);
        assertEquals(BplistException.Reason.UNSUPPORTED_TYPE,
                assertThrows(BplistException.class,
                        () -> BplistCodec.write(Double.NaN)).reason());
    }

    @Test
    public void writerRejectsUnsupportedValuesCyclesAndExcessiveDepth() throws Exception {
        assertEquals(BplistException.Reason.UNSUPPORTED_TYPE,
                assertThrows(BplistException.class,
                        () -> BplistCodec.write(Float.POSITIVE_INFINITY)).reason());
        assertEquals(BplistException.Reason.UNSUPPORTED_TYPE,
                assertThrows(BplistException.class,
                        () -> BplistCodec.write(Map.of(1, "value"))).reason());
        assertEquals(BplistException.Reason.UNSUPPORTED_TYPE,
                assertThrows(BplistException.class,
                        () -> BplistCodec.write("\ud800")).reason());

        List<Object> cycle = new ArrayList<>();
        cycle.add(cycle);
        assertEquals(BplistException.Reason.MALFORMED,
                assertThrows(BplistException.class, () -> BplistCodec.write(cycle)).reason());

        Object deep = "leaf";
        for (int i = 0; i < BplistCodec.MAX_DEPTH; i++) {
            deep = List.of(deep);
        }
        Object overDepth = deep;
        assertEquals(BplistException.Reason.LIMIT_EXCEEDED,
                assertThrows(BplistException.class,
                        () -> BplistCodec.write(overDepth)).reason());

        byte[] giant = new byte[BplistCodec.MAX_BYTES + 1];
        assertEquals(BplistException.Reason.LIMIT_EXCEEDED,
                assertThrows(BplistException.class, () -> BplistCodec.write(giant)).reason());
    }

    @Test
    public void readerRejectsDeepNestingFromIndependentFixture() {
        expectReason(Base64.getDecoder().decode(PYTHON_OVER_DEPTH),
                BplistException.Reason.LIMIT_EXCEEDED);
    }

    @Test
    public void readDictionaryRequiresDictionaryRootAndInputDataIsIndependent() throws Exception {
        byte[] encoded = BplistCodec.write(new byte[] {1, 2, 3});
        assertEquals(BplistException.Reason.UNSUPPORTED_TYPE,
                assertThrows(BplistException.class,
                        () -> BplistCodec.readDictionary(encoded)).reason());
        byte[] decoded = (byte[]) BplistCodec.read(encoded);
        encoded[9] = 9;
        assertArrayEquals(new byte[] {1, 2, 3}, decoded);
    }

    private static void expectReason(byte[] input, BplistException.Reason reason) {
        assertEquals(reason,
                assertThrows(BplistException.class, () -> BplistCodec.read(input)).reason());
    }

    private static long readEight(byte[] bytes, int offset) {
        long value = 0;
        for (int i = 0; i < 8; i++) {
            value = (value << 8) | (bytes[offset + i] & 0xffL);
        }
        return value;
    }

    // Python plistlib output with three dates, two UIDs and a real; not written by this codec.
    private static final String PYTHON_DATE_UID_FIXTURE =
            "YnBsaXN0MDDWAQIDBAUGBwgJCgsMVmJlZm9yZVVlcG9jaFZzaW5nbGVTdWlkVHdoZW5Xd2lkZVVpZDPBfihQEAAAADMAAAAAAAAAACM/4AAAAAAAAIAHM0HIVEX6oAAAgwABEXAIFRwiKS0yOkNMVVdgAAAAAAAAAQEAAAAAAAAADQAAAAAAAAAAAAAAAAAAAGU=";

    @Test
    public void readsDatesAndUidsWrittenByAnIndependentWriter() throws Exception {
        Map<String, Object> decoded = BplistCodec.readDictionary(
                Base64.getDecoder().decode(PYTHON_DATE_UID_FIXTURE));
        assertEquals(java.time.Instant.parse("2026-11-14T12:30:45.250Z"),
                ((java.util.Date) decoded.get("when")).toInstant());
        assertEquals(java.time.Instant.parse("2001-01-01T00:00:00Z"),
                ((java.util.Date) decoded.get("epoch")).toInstant());
        assertEquals(java.time.Instant.parse("1999-12-31T23:59:59Z"),
                ((java.util.Date) decoded.get("before")).toInstant());
        assertEquals(new PlistUid(7), decoded.get("uid"));
        assertEquals(new PlistUid(70000), decoded.get("wideUid"));
        assertEquals(0.5, decoded.get("single"));
    }

    @Test
    public void writesDatesAndUidsThatReadBackEqual() throws Exception {
        Map<String, Object> expected = new LinkedHashMap<>();
        expected.put("when", new java.util.Date(1_794_659_445_250L));
        expected.put("old", new java.util.Date(-86_400_001L));
        expected.put("uid", new PlistUid(0));
        expected.put("wide", new PlistUid(0x1_0000_0000L));
        expected.put("number", 7L);
        byte[] encoded = BplistCodec.write(expected);
        assertEquals(expected, BplistCodec.readDictionary(encoded));
        // A UID is not an integer: the two must not collapse into one another.
        assertTrue(BplistCodec.readDictionary(encoded).get("uid") instanceof PlistUid);
        assertTrue(BplistCodec.readDictionary(encoded).get("number") instanceof Long);
    }

    @Test
    public void aLargerLimitAdmitsAPhotoThatTheLimitOfControlMessagesRefuses() throws Exception {
        byte[] photo = new byte[BplistCodec.MAX_BYTES + 5_000];
        photo[photo.length - 1] = 42;
        Map<String, Object> entry = Map.of("data", photo);
        assertEquals(BplistException.Reason.LIMIT_EXCEEDED,
                assertThrows(BplistException.class, () -> BplistCodec.write(entry)).reason());
        byte[] encoded = BplistCodec.write(entry, 4 * BplistCodec.MAX_BYTES);
        expectReason(encoded, BplistException.Reason.LIMIT_EXCEEDED);
        assertEquals(BplistException.Reason.LIMIT_EXCEEDED, assertThrows(BplistException.class,
                () -> BplistCodec.readDictionary(encoded, encoded.length - 1)).reason());
        assertArrayEquals(photo, (byte[]) BplistCodec.readDictionary(encoded, encoded.length)
                .get("data"));
    }

    @Test
    public void rejectsDatesThatAreNoInstant() throws Exception {
        // A lone date: the only object, so its marker follows the eight header bytes.
        byte[] encoded = BplistCodec.write(new java.util.Date(0));
        int date = 8;
        assertEquals(0x33, encoded[date]);
        byte[] notANumber = encoded.clone();
        java.nio.ByteBuffer.wrap(notANumber).putDouble(date + 1, Double.NaN);
        expectReason(notANumber, BplistException.Reason.MALFORMED);
        byte[] tooFar = encoded.clone();
        java.nio.ByteBuffer.wrap(tooFar).putDouble(date + 1, 1e300);
        expectReason(tooFar, BplistException.Reason.MALFORMED);
        byte[] halfWidth = encoded.clone();
        halfWidth[date] = 0x32;
        expectReason(halfWidth, BplistException.Reason.UNSUPPORTED_TYPE);
    }
}
