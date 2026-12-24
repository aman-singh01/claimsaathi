package com.claimsaathi.cases;

import com.claimsaathi.jobs.JobRejectedException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Reads a PDF page by page: the text it contains, or for a scan the text in its image. */
final class PdfText {
    static final int MAX_PAGES = 100;
    private static final int MAX_PAGE_CHARACTERS = 50_000;

    /** A page with less text than this may be a scan with a stamp or an app's name on it. */
    private static final int LITTLE_TEXT = 100;
    private static final int DPI = 300;
    private static final int MAX_PIXELS_ACROSS = 3_600;

    /** scan is null when the text came from the PDF itself. rotation is how the page has to be shown to be upright. */
    record Page(String text, TextRecogniser.Scan scan, int rotation) {
    }

    private PdfText() {
    }

    static List<Page> read(Path file, String label, TextRecogniser recogniser, Consumer<String> progress) throws IOException {
        // Working data goes to temporary files, not memory
        try (PDDocument document = Loader.loadPDF(file.toFile(), "", null, null, IOUtils.createTempFileOnlyStreamCache())) {
            int pages = document.getNumberOfPages();
            if (pages == 0 || pages > MAX_PAGES) {
                throw new JobRejectedException("The %s must have 1 to %d pages".formatted(label, MAX_PAGES));
            }
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            PDFRenderer renderer = new PDFRenderer(document);
            renderer.setSubsamplingAllowed(true);
            List<Page> read = new ArrayList<>(pages);
            for (int page = 1; page <= pages; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                // PostgreSQL text cannot hold NUL characters
                String content = stripper.getText(document).replace("\0", "").strip();
                if (content.length() > MAX_PAGE_CHARACTERS) {
                    throw new JobRejectedException("Page %d of the %s has too much text to read".formatted(page, label));
                }
                TextRecogniser.Scan scan = null;
                if (content.length() < LITTLE_TEXT && recogniser.available()) {
                    progress.accept("Reading the %s, scanned page %d of %d".formatted(label, page, pages));
                    scan = scan(renderer, document.getPage(page - 1), page - 1, recogniser);
                }
                if (scan != null && scan.text().length() > content.length() * 1.5) {
                    read.add(new Page(scan.text(), scan, (document.getPage(page - 1).getRotation() + scan.turn()) % 360));
                } else {
                    read.add(new Page(content, null, 0));
                }
            }
            return read;
        } catch (InvalidPasswordException e) {
            throw new JobRejectedException("The %s is password protected. Upload an unlocked copy.".formatted(label));
        } catch (IOException e) {
            throw new JobRejectedException("The %s is damaged and could not be read".formatted(label));
        }
    }

    /** Null when the image cannot be read. The page is then left for the user, and the others are still read. */
    private static TextRecogniser.Scan scan(PDFRenderer renderer, PDPage page, int index, TextRecogniser recogniser) {
        float longest = Math.max(page.getCropBox().getWidth(), page.getCropBox().getHeight());
        float scale = Math.min(DPI / 72f, MAX_PIXELS_ACROSS / longest);
        try {
            return recogniser.read(renderer.renderImage(index, scale, ImageType.GRAY), Math.round(scale * 72));
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            LoggerFactory.getLogger(PdfText.class).warn("A scanned page could not be read: {}", e.getClass().getSimpleName());
            return null;
        }
    }
}
