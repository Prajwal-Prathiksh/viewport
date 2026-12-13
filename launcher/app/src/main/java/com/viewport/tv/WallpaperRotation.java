package com.viewport.tv;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Lists a theme's loose wallpapers, the pictures Home falls back to when the theme has no gallery. */
final class WallpaperRotation {
    private WallpaperRotation() {}

    /** Up to 100 JPEG, PNG or WebP files of at most 10 MB in {@code directory}, sorted by name; empty when missing. */
    static List<File> images(File directory) {
        List<File> result = new ArrayList<>();
        File[] entries = directory == null ? null : directory.listFiles();
        if (entries == null) return result;
        Arrays.sort(entries, Comparator.comparing(File::getName));
        for (File entry : entries) {
            String name = entry.getName().toLowerCase(Locale.ROOT);
            if (entry.isFile()
                    && entry.length() > 0
                    && entry.length() <= 10 * 1024 * 1024
                    && (name.endsWith(".jpg")
                            || name.endsWith(".jpeg")
                            || name.endsWith(".png")
                            || name.endsWith(".webp"))) {
                result.add(entry);
                if (result.size() == 100) break;
            }
        }
        return result;
    }
}
