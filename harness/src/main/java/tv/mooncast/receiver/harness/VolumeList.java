package tv.mooncast.receiver.harness;

/** The volumes a test sender sets one after the other, as {@code --volumes} says them. */
final class VolumeList {
    private VolumeList() {}

    /** The volumes of {@code --volumes}, in decibels: a list separated by commas. */
    static double[] decibels(String list) {
        String[] parts = list.split(",");
        double[] values = new double[parts.length];
        for (int i = 0; i < parts.length; i++) values[i] = Double.parseDouble(parts[i].trim());
        return values;
    }
}
