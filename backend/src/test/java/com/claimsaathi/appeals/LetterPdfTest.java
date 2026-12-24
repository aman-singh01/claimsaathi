package com.claimsaathi.appeals;

import com.claimsaathi.shared.ApiException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LetterPdfTest {
    private static String read(byte[] pdf) throws Exception {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(document).replaceAll("[\\s\u00a0]+", " ");
        }
    }

    @Test
    void keepsEveryWordAcrossLinesAndPages() throws Exception {
        String words = IntStream.range(0, 1500).mapToObj(i -> "word" + i).collect(Collectors.joining(" "));
        assertThat(read(LetterPdf.render("Dear Sir,\n\n" + words))).contains("Dear Sir, " + words);
    }

    @Test
    void writesTheRupeeSignInLettersAndRefusesWhatItCannotShow() throws Exception {
        assertThat(read(LetterPdf.render("₹1,200 – “José”"))).contains("Rs. 1,200 – “José”");
        assertThatThrownBy(() -> LetterPdf.render("नमस्ते")).isInstanceOf(ApiException.class).hasMessageContaining("cannot show");
    }

    @Test
    void neverSplitsAnAmountFromItsCurrency() throws Exception {
        for (int filler = 60; filler < 100; filler++) {
            try (PDDocument document = Loader.loadPDF(LetterPdf.render("n".repeat(filler) + " paid Rs. 1,02,500"))) {
                assertThat(new PDFTextStripper().getText(document)).containsPattern("Rs\\.[ \u00a0]1,02,500");
            }
        }
    }

    @Test
    @Timeout(20)
    void cutsAWordThatIsLongerThanThePage() throws Exception {
        assertThat(read(LetterPdf.render("x".repeat(50_000))).replace(" ", "")).hasSize(50_000);
    }
}
