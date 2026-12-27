# Photo albums with Java HttpClient and Jackson

Run [AlbumExample](src/main/java/org/openapitools/client/example/AlbumExample.java)
to build a photo album, serialize it as part of a gallery and read it back.
The example uses the generated client's JSON configuration and makes no HTTP requests.

## Run the example

From this directory, use JDK 17 and Maven to build the client and copy its dependencies.

```sh
mvn clean package
java -cp 'target/classes:target/lib/*' org.openapitools.client.example.AlbumExample
```

The program prints the gallery JSON followed by the cover, album title and photo widths.
Sunset is marked as a favorite.

## How the types fit together

The [OpenAPI document](api/openapi.yaml) uses `allOf` to specialize four properties.
[Album](src/main/java/org/openapitools/client/model/Album.java) owns the fields.
[NamedAlbum](src/main/java/org/openapitools/client/model/NamedAlbum.java) adds a title
and forwards the type parameters to its parent.
[PhotoAlbum](src/main/java/org/openapitools/client/model/PhotoAlbum.java) supplies the concrete types.

| Property | Album | PhotoAlbum |
| --- | --- | --- |
| Cover | `TCover extends MediaItem` | `Photo` |
| Entries | `List<TEntries>` | `List<Photo>` |
| Favorites | `Set<TFavorites>` | `Set<Photo>` |
| Layout | `TLayout` (free-form object) | `PhotoLayout` |

You can write through an `Album<Photo, Photo, Photo, PhotoLayout>` reference and
read the same values through `PhotoAlbum`. Both restrict the cover and collection
elements to photos. The `uniqueItems` constraint makes favorites a set.

In [Gallery](src/main/java/org/openapitools/client/model/Gallery.java), `getFeatured()`
returns a concrete `PhotoAlbum`. The `getAlbums()` list and the
[saveAlbum](src/main/java/org/openapitools/client/api/DefaultApi.java) operation
use wildcards to accept different album kinds. The `kind` discriminator identifies
a photo album when reading the list back.

## Regenerate

From the OpenAPI Generator repository root, build the CLI and regenerate this client.

```sh
./mvnw -pl modules/openapi-generator-cli -am package -DskipTests -Dmaven.javadoc.skip=true
./bin/generate-samples.sh bin/configs/java-native-allof-narrowing.yaml
```
