package com.claimsaathi.appeals;

import com.claimsaathi.shared.ApiException;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Sets plain text on A4 pages. */
final class LetterPdf {
    /** Ships inside PDFBox. It has no rupee sign and no Indian scripts. */
    private static final String FONT = "/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf";
    private static final float SIZE = 11;
    private static final float LEADING = 15.5f;
    private static final float MARGIN = 68;
    private static final float WIDTH = PDRectangle.A4.getWidth() - 2 * MARGIN;
    private static final int LINES_PER_PAGE = (int) ((PDRectangle.A4.getHeight() - 2 * MARGIN) / LEADING);

    private LetterPdf() {
    }

    static byte[] render(String text) throws IOException {
        try (PDDocument document = new PDDocument(); InputStream file = PDDocument.class.getResourceAsStream(FONT);
             TrueTypeFont outlines = new TTFParser().parse(new RandomAccessReadBuffer(file))) {
            // Joined letters such as "fi" are looked up for every word, which takes seconds on a long letter
            outlines.setEnableGsub(false);
            PDFont font = PDType0Font.load(document, outlines, true);
            String printable = text.strip().replace("\t", "    ").replaceAll("₹\\s*", "Rs. ")
                    // A no-break space keeps an amount on the same line as its "Rs."
                    .replaceAll("Rs\\. (?=\\d)", "Rs.\u00a0");
            List<String> lines = wrap(widths(font, printable), printable);
            for (int from = 0; from < lines.size(); from += LINES_PER_PAGE) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (PDPageContentStream out = new PDPageContentStream(document, page)) {
                    out.beginText();
                    out.setFont(font, SIZE);
                    out.setLeading(LEADING);
                    out.newLineAtOffset(MARGIN, PDRectangle.A4.getHeight() - MARGIN - SIZE);
                    for (String line : lines.subList(from, Math.min(from + LINES_PER_PAGE, lines.size()))) {
                        out.showText(line);
                        out.newLine();
                    }
                    out.endText();
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }

    /** The width of every character used. Measuring one is slow, so each is measured once. */
    private static Map<Integer, Float> widths(PDFont font, String text) throws IOException {
        Map<Integer, Float> widths = new HashMap<>();
        for (int character : text.codePoints().filter(c -> c != '\n').distinct().toArray()) {
            String shown = Character.toString(character);
            try {
                widths.put(character, font.getStringWidth(shown) / 1000 * SIZE);
            } catch (IllegalArgumentException e) {
                throw ApiException.badRequest("The PDF cannot show \"" + shown + "\". Use English letters, or copy the text instead.");
            }
        }
        return widths;
    }

    private static List<String> wrap(Map<Integer, Float> widths, String text) {
        List<String> lines = new ArrayList<>();
        for (String paragraph : text.split("\n", -1)) {
            String line = "";
            for (String word : paragraph.stripTrailing().split(" ", -1)) {
                String longer = line.isEmpty() ? word : line + " " + word;
                if (fitting(widths, longer) == longer.length()) {
                    line = longer;
                    continue;
                }
                if (!line.isEmpty()) {
                    lines.add(line);
                }
                // A word wider than the page, such as a long link, is cut where it has to be
                int from = 0;
                for (int end = fitting(widths, word); from + end < word.length(); end = fitting(widths, word.substring(from))) {
                    lines.add(word.substring(from, from + end));
                    from += end;
                }
                line = word.substring(from);
            }
            lines.add(line);
        }
        return lines;
    }

    /** How many characters fit on one line. Stops at the first that does not, so long text costs no more than short. */
    private static int fitting(Map<Integer, Float> widths, String text) {
        float width = 0;
        int end = 0;
        while (end < text.length()) {
            int next = text.offsetByCodePoints(end, 1);
            width += widths.get(text.codePointAt(end));
            if (width > WIDTH) {
                return end;
            }
            end = next;
        }
        return end;
    }
}
