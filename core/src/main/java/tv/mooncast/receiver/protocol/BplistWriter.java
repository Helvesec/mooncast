package tv.mooncast.receiver.protocol;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Date;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

final class BplistWriter {
    private static final byte[] HEADER = "bplist00".getBytes(StandardCharsets.US_ASCII);

    private final List<Node> nodes = new ArrayList<>();
    private final IdentityHashMap<Object, Boolean> active = new IdentityHashMap<>();
    private final int maxBytes;

    BplistWriter(int maxBytes) {
        this.maxBytes = maxBytes;
    }

    byte[] write(Object root) throws BplistException {
        index(root, 1);
        int referenceBytes = widthFor(nodes.size() - 1L);
        BoundedOutput output = new BoundedOutput(maxBytes);
        output.write(HEADER);
        int[] offsets = new int[nodes.size()];
        for (int i = 0; i < nodes.size(); i++) {
            offsets[i] = output.size();
            writeNode(output, nodes.get(i), referenceBytes);
        }
        int tableStart = output.size();
        int offsetBytes = widthFor(tableStart);
        for (int offset : offsets) {
            output.fixed(offset, offsetBytes);
        }
        for (int i = 0; i < 6; i++) {
            output.one(0);
        }
        output.one(offsetBytes);
        output.one(referenceBytes);
        output.fixed(nodes.size(), 8);
        output.fixed(0, 8);
        output.fixed(tableStart, 8);
        return output.result();
    }

    private int index(Object value, int depth) throws BplistException {
        if (depth > BplistCodec.MAX_DEPTH) {
            throw limit("Property list nesting exceeds limit");
        }
        if (nodes.size() >= BplistCodec.MAX_OBJECTS) {
            throw limit("Property list object count exceeds limit");
        }
        int reference = nodes.size();
        Node node = new Node();
        nodes.add(node);
        if (value instanceof Boolean || value instanceof String || value instanceof PlistUid) {
            node.value = value;
            if (value instanceof String) {
                validateString((String) value);
            }
        } else if (value instanceof Byte || value instanceof Short || value instanceof Integer
                || value instanceof Long) {
            node.value = ((Number) value).longValue();
        } else if (value instanceof Float || value instanceof Double) {
            double real = ((Number) value).doubleValue();
            if (!Double.isFinite(real)) {
                throw unsupported("Non-finite real number");
            }
            node.value = real;
        } else if (value instanceof Date) {
            // A copy: the caller may change its date before the list is written.
            node.value = new Date(((Date) value).getTime());
        } else if (value instanceof byte[]) {
            byte[] data = (byte[]) value;
            if (data.length > maxBytes) {
                throw limit("Data value exceeds byte limit");
            }
            node.value = data.clone();
        } else if (value instanceof List<?>) {
            List<?> list = (List<?>) value;
            if (list.size() > BplistCodec.MAX_CONTAINER_ITEMS) {
                throw limit("Array has too many items");
            }
            enter(value);
            try {
                node.kind = Node.ARRAY;
                node.children = new int[list.size()];
                for (int i = 0; i < list.size(); i++) {
                    node.children[i] = index(list.get(i), depth + 1);
                }
            } finally {
                active.remove(value);
            }
        } else if (value instanceof Map<?, ?>) {
            Map<?, ?> map = (Map<?, ?>) value;
            if (map.size() > BplistCodec.MAX_CONTAINER_ITEMS) {
                throw limit("Dictionary has too many items");
            }
            enter(value);
            try {
                node.kind = Node.DICTIONARY;
                List<? extends Map.Entry<?, ?>> entries = new ArrayList<>(map.entrySet());
                node.children = new int[entries.size() * 2];
                for (int i = 0; i < entries.size(); i++) {
                    Object key = entries.get(i).getKey();
                    if (!(key instanceof String)) {
                        throw unsupported("Dictionary key is not a string");
                    }
                    node.children[i] = index(key, depth + 1);
                }
                for (int i = 0; i < entries.size(); i++) {
                    node.children[entries.size() + i] = index(
                            entries.get(i).getValue(), depth + 1);
                }
            } finally {
                active.remove(value);
            }
        } else {
            throw unsupported("Unsupported property list value type");
        }
        return reference;
    }

    private void enter(Object value) throws BplistException {
        if (active.put(value, Boolean.TRUE) != null) {
            throw new BplistException(BplistException.Reason.MALFORMED,
                    "Cyclic property list input");
        }
    }

    private void validateString(String value) throws BplistException {
        if (value.length() > BplistCodec.MAX_STRING_CODE_UNITS) {
            throw limit("String exceeds code unit limit");
        }
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 >= value.length()
                        || !Character.isLowSurrogate(value.charAt(i + 1))) {
                    throw unsupported("String contains unpaired surrogate");
                }
                i++;
            } else if (Character.isLowSurrogate(ch)) {
                throw unsupported("String contains unpaired surrogate");
            }
        }
    }

    private void writeNode(BoundedOutput output, Node node, int referenceBytes)
            throws BplistException {
        if (node.kind == Node.ARRAY) {
            output.markerAndLength(0xa0, node.children.length);
            for (int child : node.children) {
                output.fixed(child, referenceBytes);
            }
        } else if (node.kind == Node.DICTIONARY) {
            output.markerAndLength(0xd0, node.children.length / 2);
            for (int child : node.children) {
                output.fixed(child, referenceBytes);
            }
        } else if (node.value instanceof Boolean) {
            output.one((Boolean) node.value ? 0x09 : 0x08);
        } else if (node.value instanceof Long) {
            long number = (Long) node.value;
            int width = number < 0 ? 8 : widthFor(number);
            output.one(0x10 | widthExponent(width));
            output.fixed(number, width);
        } else if (node.value instanceof Double) {
            output.one(0x23);
            output.fixed(Double.doubleToRawLongBits((Double) node.value), 8);
        } else if (node.value instanceof Date) {
            output.one(0x33);
            output.fixed(Double.doubleToRawLongBits(
                    PlistDates.toReferenceSeconds((Date) node.value)), 8);
        } else if (node.value instanceof PlistUid) {
            long number = ((PlistUid) node.value).value();
            int width = widthFor(number);
            output.one(0x80 | (width - 1));
            output.fixed(number, width);
        } else if (node.value instanceof byte[]) {
            byte[] data = (byte[]) node.value;
            output.markerAndLength(0x40, data.length);
            output.write(data);
        } else if (node.value instanceof String) {
            String value = (String) node.value;
            boolean ascii = true;
            for (int i = 0; i < value.length(); i++) {
                if (value.charAt(i) > 0x7f) {
                    ascii = false;
                    break;
                }
            }
            output.markerAndLength(ascii ? 0x50 : 0x60, value.length());
            output.write(value.getBytes(ascii
                    ? StandardCharsets.US_ASCII : StandardCharsets.UTF_16BE));
        } else {
            throw unsupported("Unsupported property list writer node");
        }
    }

    private static int widthFor(long value) {
        if (value <= 0xffL) {
            return 1;
        }
        if (value <= 0xffffL) {
            return 2;
        }
        if (value <= 0xffffffffL) {
            return 4;
        }
        return 8;
    }

    private static int widthExponent(int width) {
        switch (width) {
            case 1: return 0;
            case 2: return 1;
            case 4: return 2;
            default: return 3;
        }
    }

    private static BplistException limit(String message) {
        return new BplistException(BplistException.Reason.LIMIT_EXCEEDED, message);
    }

    private static BplistException unsupported(String message) {
        return new BplistException(BplistException.Reason.UNSUPPORTED_TYPE, message);
    }

    private static final class Node {
        static final int LEAF = 0;
        static final int ARRAY = 1;
        static final int DICTIONARY = 2;
        int kind = LEAF;
        Object value;
        int[] children;
    }

    private static final class BoundedOutput {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private final int maxBytes;

        BoundedOutput(int maxBytes) {
            this.maxBytes = maxBytes;
        }

        int size() {
            return bytes.size();
        }

        void one(int value) throws BplistException {
            require(1);
            bytes.write(value);
        }

        void write(byte[] data) throws BplistException {
            require(data.length);
            bytes.write(data, 0, data.length);
        }

        void fixed(long value, int width) throws BplistException {
            require(width);
            for (int i = width - 1; i >= 0; i--) {
                bytes.write((int) (value >>> (i * 8)) & 0xff);
            }
        }

        void markerAndLength(int kind, int length) throws BplistException {
            if (length < 15) {
                one(kind | length);
            } else {
                one(kind | 0x0f);
                int width = widthFor(length);
                one(0x10 | widthExponent(width));
                fixed(length, width);
            }
        }

        byte[] result() {
            return bytes.toByteArray();
        }

        private void require(int count) throws BplistException {
            if (count < 0 || count > maxBytes - bytes.size()) {
                throw limit("Encoded property list exceeds byte limit");
            }
        }
    }
}
