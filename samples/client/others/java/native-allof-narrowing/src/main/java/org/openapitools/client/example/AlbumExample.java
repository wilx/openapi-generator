package org.openapitools.client.example;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.openapitools.client.JSON;
import org.openapitools.client.model.Album;
import org.openapitools.client.model.Gallery;
import org.openapitools.client.model.MediaItem;
import org.openapitools.client.model.NamedAlbum;
import org.openapitools.client.model.Photo;
import org.openapitools.client.model.PhotoAlbum;
import org.openapitools.client.model.PhotoLayout;

import java.util.List;
import java.util.Set;

public class AlbumExample {
    public static void main(String[] args) throws Exception {
        Photo sunrise = new Photo().width(2400);
        sunrise.setName("Sunrise");
        Photo sunset = new Photo().width(3200);
        sunset.setName("Sunset");

        // NamedAlbum forwards the four type arguments to Album.
        PhotoAlbum photos = new PhotoAlbum();
        NamedAlbum<Photo, Photo, Photo, PhotoLayout> named = photos;
        Album<Photo, Photo, Photo, PhotoLayout> album = named;
        named.setTitle("A day at the coast");
        album.setCover(sunrise);
        album.addEntriesItem(sunrise).addEntriesItem(sunset);
        album.addFavoritesItem(sunset);
        album.setLayout(new PhotoLayout().columns(2));

        Gallery gallery = new Gallery().addAlbumsItem(photos);
        ObjectMapper mapper = new JSON().getMapper();
        String json = mapper.writeValueAsString(gallery);
        Gallery restored = mapper.readValue(json, Gallery.class);
        System.out.println(json);

        // A gallery can contain any album. Its cover is always a MediaItem.
        Album<?, ?, ?, ?> first = restored.getAlbums().get(0);
        MediaItem preview = first.getCover();
        System.out.println("Cover: " + preview.getName());
        if (!(first instanceof PhotoAlbum)) {
            throw new IllegalStateException("Expected a PhotoAlbum after reading the gallery");
        }

        // Once the album kind is known, the inherited getters return the narrower types.
        PhotoAlbum result = (PhotoAlbum) first;
        Photo cover = result.getCover();
        List<Photo> entries = result.getEntries();
        Set<Photo> favorites = result.getFavorites();
        PhotoLayout layout = result.getLayout();
        System.out.printf("%s (%d columns)%n", result.getTitle(), layout.getColumns());
        for (Photo entry : entries) {
            System.out.printf("%s, %d pixels wide%s%n", entry.getName(), entry.getWidth(),
                    favorites.contains(entry) ? " (favorite)" : "");
        }
        if (!cover.equals(entries.get(0)) || !favorites.contains(entries.get(1)) || layout.getColumns() != 2) {
            throw new IllegalStateException("Album contents changed during the JSON round-trip");
        }
    }
}
