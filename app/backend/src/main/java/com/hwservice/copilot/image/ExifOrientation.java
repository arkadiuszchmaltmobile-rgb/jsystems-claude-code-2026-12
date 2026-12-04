package com.hwservice.copilot.image;

/** Minimal reader of the EXIF orientation tag (0x0112) from a JPEG APP1 segment. Returns 1 when absent. */
final class ExifOrientation {

    private ExifOrientation() {
    }

    static int read(byte[] b) {
        try {
            int i = 2;
            while (i + 4 < b.length && (b[i] & 0xFF) == 0xFF) {
                int marker = b[i + 1] & 0xFF;
                int len = ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
                if (marker == 0xDA) {
                    break;
                }
                if (marker == 0xE1 && i + 10 < b.length && b[i + 4] == 'E' && b[i + 5] == 'x' && b[i + 6] == 'i'
                        && b[i + 7] == 'f') {
                    return fromTiff(b, i + 10, i + 2 + len);
                }
                i += 2 + len;
            }
        } catch (RuntimeException e) {
            return 1;
        }
        return 1;
    }

    private static int fromTiff(byte[] b, int tiff, int end) {
        boolean little = b[tiff] == 'I';
        int ifd = tiff + u32(b, tiff + 4, little);
        int count = u16(b, ifd, little);
        for (int n = 0; n < count; n++) {
            int entry = ifd + 2 + n * 12;
            if (entry + 12 > end) {
                break;
            }
            if (u16(b, entry, little) == 0x0112) {
                return u16(b, entry + 8, little);
            }
        }
        return 1;
    }

    private static int u16(byte[] b, int o, boolean little) {
        return little ? (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) : ((b[o] & 0xFF) << 8) | (b[o + 1] & 0xFF);
    }

    private static int u32(byte[] b, int o, boolean little) {
        return little
                ? (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24)
                : ((b[o] & 0xFF) << 24) | ((b[o + 1] & 0xFF) << 16) | ((b[o + 2] & 0xFF) << 8) | (b[o + 3] & 0xFF);
    }
}
