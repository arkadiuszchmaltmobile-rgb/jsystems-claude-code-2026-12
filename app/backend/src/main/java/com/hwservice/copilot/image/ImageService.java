package com.hwservice.copilot.image;

import com.hwservice.copilot.api.ApiProblem;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.UUID;

/**
 * Image validation by content sniffing, EXIF orientation, reduction to ≤ 1536 px JPEG ≤ 1.5 MB, storage on disk
 * (ADR-001 §3.9, D-BE-04).
 */
public class ImageService {

    public static final int MAX_EDGE = 1536;
    public static final int MAX_JPEG_BYTES = 1_500_000;
    public static final String UNSUPPORTED = "Dozwolone formaty: JPG, PNG, WebP";
    public static final String UNREADABLE = "Nie można odczytać pliku obrazu";

    private final Path dataDir;

    public ImageService(Path dataDir) {
        this.dataDir = dataDir;
    }

    enum Format { JPEG, PNG, WEBP }

    static Format sniff(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return Format.JPEG;
        }
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G'
                && b[4] == 0x0D && b[5] == 0x0A && b[6] == 0x1A && b[7] == 0x0A) {
            return Format.PNG;
        }
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return Format.WEBP;
        }
        return null;
    }

    /** Validates and converts any accepted upload to the JPEG that is stored and sent to the model. */
    public byte[] prepare(byte[] upload) {
        Format format = sniff(upload);
        if (format == null) {
            throw new ApiProblem(415, UNSUPPORTED);
        }
        BufferedImage src;
        try {
            src = ImageIO.read(new ByteArrayInputStream(upload));
        } catch (IOException | RuntimeException e) {
            src = null;
        }
        if (src == null) {
            throw new ApiProblem(400, UNREADABLE);
        }
        if (format == Format.JPEG) {
            src = applyOrientation(src, ExifOrientation.read(upload));
        }
        BufferedImage rgb = resizeFlatten(src);
        byte[] jpeg = encode(rgb, 0.85f);
        if (jpeg.length > MAX_JPEG_BYTES) {
            jpeg = encode(rgb, 0.75f);
        }
        return jpeg;
    }

    private static BufferedImage resizeFlatten(BufferedImage src) {
        int w = src.getWidth();
        int h = src.getHeight();
        double scale = Math.min(1.0, (double) MAX_EDGE / Math.max(w, h));
        int tw = Math.max(1, (int) Math.round(w * scale));
        int th = Math.max(1, (int) Math.round(h * scale));
        var out = new BufferedImage(tw, th, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, tw, th);
            g.drawImage(src, 0, 0, tw, th, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private static byte[] encode(BufferedImage img, float quality) {
        var writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        var out = new ByteArrayOutputStream();
        try (var ios = new MemoryCacheImageOutputStream(out)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.write(null, new IIOImage(img, null, null), param);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    /** Applies an EXIF orientation value (1–8) so the stored image is upright. */
    public static BufferedImage applyOrientation(BufferedImage src, int orientation) {
        if (orientation <= 1 || orientation > 8) {
            return src;
        }
        int w = src.getWidth();
        int h = src.getHeight();
        boolean swap = orientation >= 5;
        var t = new AffineTransform();
        switch (orientation) {
            case 2 -> { t.translate(w, 0); t.scale(-1, 1); }
            case 3 -> { t.translate(w, h); t.rotate(Math.PI); }
            case 4 -> { t.translate(0, h); t.scale(1, -1); }
            case 5 -> { t.rotate(-Math.PI / 2); t.scale(-1, 1); }
            case 6 -> { t.translate(h, 0); t.rotate(Math.PI / 2); }
            case 7 -> { t.scale(-1, 1); t.translate(-h, 0); t.translate(0, w); t.rotate(3 * Math.PI / 2); }
            case 8 -> { t.translate(0, w); t.rotate(3 * Math.PI / 2); }
            default -> { }
        }
        var out = new BufferedImage(swap ? h : w, swap ? w : h,
                src.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.drawImage(src, t, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    /** Saves the prepared JPEG; returns the path relative to the data directory. */
    public String save(UUID caseId, byte[] jpeg) {
        String relative = "images/" + caseId + ".jpg";
        try {
            Files.createDirectories(dataDir.resolve("images"));
            Files.write(dataDir.resolve(relative), jpeg);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return relative;
    }

    public byte[] load(UUID caseId) {
        try {
            return Files.readAllBytes(dataDir.resolve("images/" + caseId + ".jpg"));
        } catch (NoSuchFileException e) {
            throw ApiProblem.notFound("Nie znaleziono zdjęcia sprawy");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
