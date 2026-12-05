package tv.mooncast.receiver.media;

import tv.mooncast.receiver.airplay.Photo;

/** A photo a sender asked for, with its number among all that was asked. */
final class AskedPhoto {
    final int number;
    final Photo photo;

    AskedPhoto(int number, Photo photo) {
        this.number = number;
        this.photo = photo;
    }
}
