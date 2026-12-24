package com.claimsaathi.demo;

import com.claimsaathi.audit.PolicyClause;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DemoDocumentsTest {
    @TempDir Path temp;

    /** Pass -Ddemo.out=src/main/resources/demo to refresh the committed PDFs. */
    @Test
    void pdfsMatchTheDemoCase() throws IOException {
        var claim = new DemoCase(JsonMapper.builder().build()).context();
        String out = System.getProperty("demo.out");
        Path directory = out == null ? temp : Path.of(out);
        DemoDocuments.write(claim, directory);

        assertThat(page(directory, "hospital-bill.pdf", 1)).contains("164000.00", "Complete blood count", "SYNTHETIC");
        assertThat(page(directory, "claim-decision.pdf", 1)).contains("61500.00", "102500.00", "SYNTHETIC");
        for (PolicyClause clause : List.of(claim.policy().roomRentClause(), claim.policy().proportionateClause())) {
            assertThat(page(directory, "insurance-policy.pdf", clause.page())).contains(clause.section(), clause.quote());
        }
    }

    private static String page(Path directory, String file, int number) throws IOException {
        try (var document = Loader.loadPDF(directory.resolve(file).toFile())) {
            var stripper = new PDFTextStripper();
            stripper.setStartPage(number);
            stripper.setEndPage(number);
            return stripper.getText(document);
        }
    }
}
