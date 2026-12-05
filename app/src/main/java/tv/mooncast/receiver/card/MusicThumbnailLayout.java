package tv.mooncast.receiver.card;

import tv.mooncast.receiver.card.MusicScreenDrawing.Box;

/** Places the header, artwork and transport within the launcher’s entire frame. */
record MusicThumbnailLayout(Box frame, Box panel, Box hero, Box airplay, Box origin,
        Box cover, Box disc, Box button, Box title, Box artist, Box rail, Box elapsed,
        Box duration, float unit, boolean rtl) {
    static MusicThumbnailLayout at(int width, int height, boolean rtl) {
        float u = Math.min(width / 508f, height / 360f);
        float inset = 16 * u;
        float headerBottom = height * .212f;
        float heroBottom = height * .655f;
        float center = width / 2f;
        float side = Math.min((heroBottom - headerBottom) * .95f, (center - inset) / .85f);
        float coverLeft = center - .85f * side;
        float coverTop = (headerBottom + heroBottom - side) / 2;
        float discCenter = center + .31f * side;
        float label = .34f * side;
        float words = inset + 16 * u;
        float footer = height - inset;
        float row = footer - heroBottom;
        return new MusicThumbnailLayout(new Box(0, 0, width, height),
                new Box(inset, headerBottom, width - inset, footer),
                new Box(inset, headerBottom, width - inset, heroBottom),
                across(width, rtl, 21 * u, headerBottom / 2 - 14 * u, 59 * u,
                        headerBottom / 2 + 14 * u),
                across(width, rtl, 76 * u, 0, width - inset, headerBottom),
                across(width, rtl, coverLeft, coverTop, coverLeft + side, coverTop + side),
                across(width, rtl, discCenter - .49f * side, coverTop + .01f * side,
                        discCenter + .49f * side, coverTop + .99f * side),
                across(width, rtl, discCenter - label / 2, coverTop + (side - label) / 2,
                        discCenter + label / 2, coverTop + (side + label) / 2),
                across(width, rtl, words, heroBottom + .04f * row, width - words,
                        heroBottom + .42f * row),
                across(width, rtl, words, heroBottom + .40f * row, width - words,
                        heroBottom + .60f * row),
                across(width, rtl, words, heroBottom + .67f * row, width - words,
                        heroBottom + .72f * row),
                across(width, rtl, words, heroBottom + .73f * row, center, footer),
                across(width, rtl, center, heroBottom + .73f * row, width - words, footer), u, rtl);
    }

    float anchor() { return rtl ? rail.right() : rail.left(); }

    float progressAt(float share) {
        return anchor() + (rtl ? -1 : 1) * rail.width() * Math.max(0, Math.min(1, share));
    }

    private static Box across(int width, boolean rtl, float l, float t, float r, float b) {
        return rtl ? new Box(width - r, t, width - l, b) : new Box(l, t, r, b);
    }
}
