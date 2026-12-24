package com.claimsaathi;

import org.apache.fontbox.FontBoxFont;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.CIDFontMapping;
import org.apache.pdfbox.pdmodel.font.FontMapper;
import org.apache.pdfbox.pdmodel.font.FontMappers;
import org.apache.pdfbox.pdmodel.font.FontMapping;
import org.apache.pdfbox.pdmodel.font.PDCIDSystemInfo;
import org.apache.pdfbox.pdmodel.font.PDFontDescriptor;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.WritableRaster;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Random;

/** Makes image-only copies of PDFs, and runs the same Tesseract as the app's image, so tests need only Docker. */
public final class Scans {
    /** blur is how many times the page is softened; noise is the usual change of a pixel's grey, out of 255. */
    public record Quality(String name, int dpi, double tilt, int turn, int blur, double noise, float jpeg) {
    }

    public static final Quality OFFICE = new Quality("office scanner, 200 dpi", 200, 0.8, 0, 0, 6, 0.6f);

    private static GenericContainer<?> tesseract;

    /**
     * The sample PDFs name a font without containing it, so each computer draws them with a font of its own.
     * This always uses the one inside PDFBox, which gives every computer the same scans.
     */
    static {
        try (var in = PDDocument.class.getResourceAsStream("/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf")) {
            var font = new TTFParser().parse(new RandomAccessReadBuffer(in));
            FontMappers.set(new FontMapper() {
                @Override
                public FontMapping<TrueTypeFont> getTrueTypeFont(String name, PDFontDescriptor descriptor) {
                    return new FontMapping<>(font, true);
                }

                @Override
                public FontMapping<FontBoxFont> getFontBoxFont(String name, PDFontDescriptor descriptor) {
                    return new FontMapping<>(font, true);
                }

                @Override
                public CIDFontMapping getCIDFont(String name, PDFontDescriptor descriptor, PDCIDSystemInfo info) {
                    return new CIDFontMapping(null, font, true);
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Scans() {
    }

    public static synchronized String command() {
        if (tesseract == null) {
            tesseract = new GenericContainer<>(new ImageFromDockerfile("claimsaathi-test-tesseract", false).withDockerfileFromBuilder(b -> b
                    .from("eclipse-temurin:25-jre")
                    .run("apt-get update -qq && apt-get install -y -qq --no-install-recommends tesseract-ocr tesseract-ocr-eng tesseract-ocr-osd")
                    .build())).withCommand("sleep", "infinity");
            tesseract.start();
        }
        // The limit that the app sets does not reach into a container by itself
        return "docker exec -i -e OMP_THREAD_LIMIT=1 " + tesseract.getContainerId() + " tesseract";
    }

    public static byte[] scan(byte[] pdf, Quality quality) throws IOException {
        Random random = new Random(7);
        try (PDDocument source = Loader.loadPDF(pdf); PDDocument target = new PDDocument()) {
            PDFRenderer renderer = new PDFRenderer(source);
            for (int i = 0; i < source.getNumberOfPages(); i++) {
                BufferedImage image = spoil(renderer.renderImageWithDPI(i, quality.dpi(), ImageType.GRAY), quality, random);
                PDPage page = new PDPage(new PDRectangle(image.getWidth() * 72f / quality.dpi(), image.getHeight() * 72f / quality.dpi()));
                target.addPage(page);
                try (PDPageContentStream out = new PDPageContentStream(target, page)) {
                    out.drawImage(JPEGFactory.createFromImage(target, image, quality.jpeg()), 0, 0, page.getMediaBox().getWidth(), page.getMediaBox().getHeight());
                }
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            target.save(bytes);
            return bytes.toByteArray();
        }
    }

    private static BufferedImage spoil(BufferedImage page, Quality quality, Random random) {
        boolean sideways = quality.turn() % 180 != 0;
        int width = sideways ? page.getHeight() : page.getWidth();
        int height = sideways ? page.getWidth() : page.getHeight();
        BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = result.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, width, height);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.translate(width / 2.0, height / 2.0);
        g.rotate(Math.toRadians(quality.turn() + quality.tilt()));
        g.drawImage(page, -page.getWidth() / 2, -page.getHeight() / 2, null);
        g.dispose();
        for (int i = 0; i < quality.blur(); i++) {
            float ninth = 1 / 9f;
            result = new java.awt.image.ConvolveOp(new java.awt.image.Kernel(3, 3, new float[]{ninth, ninth, ninth, ninth, ninth, ninth, ninth, ninth, ninth}),
                    java.awt.image.ConvolveOp.EDGE_NO_OP, null).filter(result, null);
        }
        WritableRaster raster = result.getRaster();
        int[] greys = raster.getSamples(0, 0, width, height, 0, (int[]) null);
        for (int i = 0; i < greys.length; i++) {
            // Paper and ink are never pure white and black in a scan
            greys[i] = (int) Math.clamp(20 + greys[i] * 0.85 + random.nextGaussian() * quality.noise(), 0, 255);
        }
        raster.setSamples(0, 0, width, height, 0, greys);
        return result;
    }
}
