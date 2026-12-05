package tv.mooncast.receiver.protocol;

/**
 * The UID value of a property list: a reference by number into an object table, as keyed
 * archives write them. It is kept apart from {@code Long} so that a list read and written
 * again keeps its references as references.
 */
public final class PlistUid {
    private final long value;

    /** {@code value} is unsigned on the wire; a negative number has no encoding. */
    public PlistUid(long value) {
        if (value < 0) throw new IllegalArgumentException("A UID is not negative");
        this.value = value;
    }

    public long value() { return value; }

    @Override public boolean equals(Object other) {
        return other instanceof PlistUid && ((PlistUid) other).value == value;
    }

    @Override public int hashCode() { return Long.hashCode(value); }

    @Override public String toString() { return "UID(" + value + ")"; }
}
