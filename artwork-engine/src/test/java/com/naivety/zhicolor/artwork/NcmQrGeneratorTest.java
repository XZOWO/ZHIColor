package com.naivety.zhicolor.artwork;

import org.junit.Test;
import static org.junit.Assert.*;

public class NcmQrGeneratorTest {
    @Test
    public void generatesDeterministicSquareMatrixForNeteaseUrl() {
        String url = "https://music.163.com/login?codekey=test-qr-key-123456";
        boolean[][] first = NcmQrGenerator.encodeMatrix(url, 256);
        boolean[][] second = NcmQrGenerator.encodeMatrix(url, 256);

        assertTrue(first.length >= 256);
        assertEquals(first.length, first[0].length);
        assertEquals(first.length, second.length);

        boolean hasDark = false;
        boolean hasLight = false;
        for (int y = 0; y < first.length; y++) {
            assertArrayEquals(first[y], second[y]);
            for (int x = 0; x < first[y].length; x++) {
                if (first[y][x]) hasDark = true;
                else hasLight = true;
            }
        }
        assertTrue(hasDark);
        assertTrue(hasLight);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNullContent() {
        NcmQrGenerator.encodeMatrix(null, 200);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsEmptyContent() {
        NcmQrGenerator.encodeMatrix("", 200);
    }
}
