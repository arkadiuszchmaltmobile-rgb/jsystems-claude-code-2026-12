package com.hwservice.copilot.image;

import com.hwservice.copilot.api.ApiProblem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Image validation and reduction (ADR-001 §3.9, AC-05, AC-21, D-BE-04). */
class ImageServiceTest {

    private static final Path EXAMPLES = Path.of("../../assets/example-images");

    @TempDir
    Path dataDir;

    private ImageService service() {
        return new ImageService(dataDir);
    }

    private static byte[] png(int w, int h) throws IOException {
        var img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        var out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private static BufferedImage read(byte[] jpeg) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(jpeg));
    }

    @Test
    void largePngIsResizedToJpegWithinLimits() throws IOException {
        byte[] jpeg = service().prepare(png(3000, 2000));

        var img = read(jpeg);
        assertThat(Math.max(img.getWidth(), img.getHeight())).isEqualTo(1536);
        assertThat(img.getWidth()).isEqualTo(1536);
        assertThat(jpeg.length).isLessThanOrEqualTo(ImageService.MAX_JPEG_BYTES);
        assertThat(jpeg[0]).isEqualTo((byte) 0xFF);
        assertThat(jpeg[1]).isEqualTo((byte) 0xD8);
    }

    @Test
    void smallImageIsNotUpscaled() throws IOException {
        var img = read(service().prepare(png(400, 300)));

        assertThat(img.getWidth()).isEqualTo(400);
        assertThat(img.getHeight()).isEqualTo(300);
    }

    @Test
    void gifRenamedToJpgIsRejectedBySniffing() {
        byte[] gif = "GIF89a\u0001\u0000\u0001\u0000\u0000\u0000\u0000;".getBytes();

        assertThatThrownBy(() -> service().prepare(gif))
                .isInstanceOf(ApiProblem.class)
                .hasMessage("Dozwolone formaty: JPG, PNG, WebP")
                .satisfies(e -> assertThat(((ApiProblem) e).status()).isEqualTo(415));
    }

    @Test
    void corruptPngIsUnreadable() {
        byte[] bytes = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3};

        assertThatThrownBy(() -> service().prepare(bytes))
                .isInstanceOf(ApiProblem.class)
                .hasMessage("Nie można odczytać pliku obrazu")
                .satisfies(e -> assertThat(((ApiProblem) e).status()).isEqualTo(400));
    }

    @Test
    void realWebpExampleIsDecoded() throws IOException {
        byte[] jpeg = service().prepare(Files.readAllBytes(EXAMPLES.resolve("laptop-2.webp")));

        var img = read(jpeg);
        assertThat(Math.max(img.getWidth(), img.getHeight())).isLessThanOrEqualTo(1536);
    }

    @Test
    void realJpegExamplesAreDecoded() throws IOException {
        for (String name : new String[]{"laptop-1.png", "phone-1.jpg", "phone-2.jpeg", "phone-3.jpeg"}) {
            byte[] jpeg = service().prepare(Files.readAllBytes(EXAMPLES.resolve(name)));
            assertThat(jpeg.length).as(name).isLessThanOrEqualTo(ImageService.MAX_JPEG_BYTES);
        }
    }

    @Test
    void exifOrientationSixRotatesPortrait() {
        // Orientation 6 = rotate 90° clockwise: a 200x100 raster becomes 100x200.
        var rotated = ImageService.applyOrientation(new BufferedImage(200, 100, BufferedImage.TYPE_INT_RGB), 6);

        assertThat(rotated.getWidth()).isEqualTo(100);
        assertThat(rotated.getHeight()).isEqualTo(200);
    }

    @Test
    void storesAndLoadsByCaseId() throws IOException {
        var id = UUID.randomUUID();
        var svc = service();
        byte[] jpeg = svc.prepare(png(10, 10));

        String path = svc.save(id, jpeg);

        assertThat(path).isEqualTo("images/" + id + ".jpg");
        assertThat(svc.load(id)).isEqualTo(jpeg);
    }
}
