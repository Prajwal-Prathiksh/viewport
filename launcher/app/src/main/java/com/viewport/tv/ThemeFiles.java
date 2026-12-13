package com.viewport.tv;

import java.util.List;
import java.util.regex.Pattern;

/** The files ThemeProvider may write or delete under Config.dir, by the URI's path segments. */
final class ThemeFiles {
    static final String WALLPAPERS = "wallpapers";
    /** gallery_mode's own images and their captions (gallery.json); AVIF too. */
    static final String GALLERY = "gallery";

    static final String GALLERY_JSON = "gallery.json";
    /** The places Atlas flies between, from the private theme; it holds coordinates, so it never ships in the APK. */
    static final String PLACES_JSON = "places.json";

    private static final Pattern GALLERY_IMAGE =
            Pattern.compile("[A-Za-z0-9_.-]+\\.(jpg|jpeg|png|webp|avif)", Pattern.CASE_INSENSITIVE);
    /** The names tools/theme.sh accepts for a collection image, and the types WallpaperRotation reads. */
    private static final Pattern IMAGE =
            Pattern.compile("[A-Za-z0-9_.-]+\\.(jpg|jpeg|png|webp)", Pattern.CASE_INSENSITIVE);

    private ThemeFiles() {}

    /** The path relative to the theme directory, e.g. "config.json" or "wallpapers/dusk.jpg", or null if refused. */
    static String path(List<String> segments) {
        if (segments == null) return null;
        if (segments.size() == 1) {
            String name = segments.get(0);
            return Config.FILE_NAME.equals(name)
                            || "wallpaper.jpg".equals(name)
                            || "theme_revision".equals(name)
                            || PLACES_JSON.equals(name)
                    ? name
                    : null;
        }
        if (segments.size() == 2
                && WALLPAPERS.equals(segments.get(0))
                && (collectionImage(segments.get(1)) || WallpaperCaptions.FILE_NAME.equals(segments.get(1)))) {
            return WALLPAPERS + "/" + segments.get(1);
        }
        if (segments.size() == 2
                && GALLERY.equals(segments.get(0))
                && (galleryImage(segments.get(1)) || GALLERY_JSON.equals(segments.get(1)))) {
            return GALLERY + "/" + segments.get(1);
        }
        return null;
    }

    /** True for "wallpapers" alone: a delete of it clears the collection's images. */
    static boolean isCollection(List<String> segments) {
        return segments != null && segments.size() == 1 && WALLPAPERS.equals(segments.get(0));
    }

    /** True for "gallery" alone: a delete of it clears the gallery's images and gallery.json. */
    static boolean isGallery(List<String> segments) {
        return segments != null && segments.size() == 1 && GALLERY.equals(segments.get(0));
    }

    static boolean galleryImage(String name) {
        return name != null
                && !name.startsWith(".")
                && GALLERY_IMAGE.matcher(name).matches();
    }

    static boolean collectionImage(String name) {
        return name != null && !name.startsWith(".") && IMAGE.matcher(name).matches();
    }
}
