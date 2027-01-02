package com.github.lutzluca.btrbz.core.config;

import java.io.DataInputStream;
import java.io.IOException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

final class ConfigImagesTest {
    @Test
    void configImageDimensionsMatchBundledPngHeaders() throws IOException {
        for (var image : ConfigImages.values()) {
            String path = "/assets/btrbz/textures/gui/config/" + image.fileName();
            try (var stream = ConfigImages.class.getResourceAsStream(path)) {
                Assertions.assertNotNull(stream, "Missing config image resource: " + path);
                var data = new DataInputStream(stream);
                long signature = data.readLong();
                Assertions.assertEquals(0x89504E470D0A1A0AL, signature, "Not a PNG: " + path);
                int ihdrLength = data.readInt();
                Assertions.assertEquals(13, ihdrLength, "Unexpected IHDR length: " + path);
                int ihdrType = data.readInt();
                Assertions.assertEquals(0x49484452, ihdrType, "Missing IHDR chunk: " + path);
                int actualWidth = data.readInt();
                int actualHeight = data.readInt();
                Assertions.assertEquals(image.width(), actualWidth, "Width mismatch for " + image.name());
                Assertions.assertEquals(image.height(), actualHeight, "Height mismatch for " + image.name());
            }
        }
    }
}
