package tv.mooncast.receiver.card;

/** The photographs under the cards, with the licence under which each one is distributed. */
enum CardLandscape {
    LAKE("lake", "Luca Bravo", "CC0 1.0"),
    COAST("coast", "Marcreation", "Unsplash License"),
    WATERFALL("waterfall", "Jeffrey Workman", "CC0 1.0"),
    AURORA("aurora", "Francesco Ungaro", "Unsplash License");

    final String asset;
    final String credit;

    CardLandscape(String file, String photographer, String license) {
        asset = "landscapes/" + file + ".webp";
        credit = photographer + " · " + license;
    }

    CardLandscape next() {
        CardLandscape[] photos = values();
        return photos[(ordinal() + 1) % photos.length];
    }
}
