package com.viewport.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

public class GalleryFilesTest {
    @Test
    public void galleryImagesAndCaptionsAreAllowed() {
        assertEquals("gallery/monet.avif", ThemeFiles.path(Arrays.asList("gallery", "monet.avif")));
        assertEquals("gallery/a-b_c.JPG", ThemeFiles.path(Arrays.asList("gallery", "a-b_c.JPG")));
        assertEquals("gallery/gallery.json", ThemeFiles.path(Arrays.asList("gallery", "gallery.json")));
    }

    @Test
    public void otherGalleryNamesAreRefused() {
        assertNull(ThemeFiles.path(Arrays.asList("gallery", "..")));
        assertNull(ThemeFiles.path(Arrays.asList("gallery", "run.sh")));
        assertNull(ThemeFiles.path(Arrays.asList("gallery", ".avif")));
        assertNull(ThemeFiles.path(Arrays.asList("gallery", "sub", "a.avif")));
        assertNull(ThemeFiles.path(Arrays.asList("wallpapers", "a.avif")));
        assertFalse(ThemeFiles.galleryImage("gallery.json"));
    }

    @Test
    public void onlyTheBareFolderIsTheGallery() {
        assertTrue(ThemeFiles.isGallery(Collections.singletonList("gallery")));
        assertFalse(ThemeFiles.isGallery(Arrays.asList("gallery", "a.avif")));
    }

    @Test
    public void letterboxOnlyForShapesFarFromTheScreen() {
        assertFalse(GalleryImages.letterbox(3840, 2160, 1920, 1080));
        assertFalse(GalleryImages.letterbox(2000, 1200, 1920, 1080)); // 1.67 vs 1.78
        assertTrue(GalleryImages.letterbox(1080, 1350, 1920, 1080)); // portrait
        assertTrue(GalleryImages.letterbox(2000, 2000, 1920, 1080)); // square
        assertTrue(GalleryImages.letterbox(4000, 1000, 1920, 1080)); // panorama
    }

    @Test
    public void theBagPlaysEveryImageBeforeRepeating() {
        GalleryImages.Bag<String> bag = new GalleryImages.Bag<>(Arrays.asList("a", "b", "c"), new java.util.Random(1));
        java.util.Set<String> seen = new java.util.HashSet<>();
        String prev = null;
        for (int i = 0; i < 3; i++) seen.add(prev = bag.next(null));
        assertEquals(3, seen.size());
        assertFalse(prev.equals(bag.next(null))); // a new round never starts with the image just shown
    }

    @Test
    public void theBagSkipsTheExcludedImage() {
        GalleryImages.Bag<String> bag = new GalleryImages.Bag<>(Arrays.asList("a", "b"), new java.util.Random(2));
        for (int i = 0; i < 10; i++) assertEquals("b", bag.next("a"));
        GalleryImages.Bag<String> one =
                new GalleryImages.Bag<>(Collections.singletonList("a"), new java.util.Random(2));
        assertEquals("a", one.next("a"));
    }
}
