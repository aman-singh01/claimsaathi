package com.claimsaathi.cases;

import com.claimsaathi.Scans;
import com.claimsaathi.Scans.Quality;
import com.claimsaathi.shared.AppProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** Reads image-only copies of the demo PDFs and compares them, line by line, with the text of the originals. */
class ScanQualityTest {
    private static final Pattern AMOUNT = Pattern.compile("\\d[\\d,]*\\.\\d\\d");
    private final TextRecogniser recogniser = new TextRecogniser(
            new AppProperties(Path.of("."), true, "", true, false, false, "", 1, 1, "", Scans.command()));

    private static byte[] demo(String name) throws IOException {
        try (var in = ScanQualityTest.class.getResourceAsStream("/demo/" + name)) {
            return in.readAllBytes();
        }
    }

    private List<PdfText.Page> read(byte[] pdf) throws IOException {
        Path file = Files.createTempFile("scan", ".pdf");
        try {
            Files.write(file, pdf);
            return PdfText.read(file, "document", recogniser, message -> { });
        } finally {
            Files.delete(file);
        }
    }

    private static List<String> lines(List<PdfText.Page> pages) {
        return pages.stream().flatMap(p -> p.text().lines()).map(l -> l.strip().replaceAll("\\s+", " ")).filter(l -> !l.isEmpty()).toList();
    }

    private record Result(int lines, int exact, List<Integer> rotations, List<String> unsure, List<String> wrongAmounts, List<String> lostAmounts) {
    }

    private Result measure(String name, Quality quality) {
        try {
            List<String> truth = lines(read(demo(name)));
            List<PdfText.Page> pages = read(Scans.scan(demo(name), quality));
            List<String> got = lines(pages);
            String all = String.join("\n", truth);
            Result result = new Result(truth.size(), (int) truth.stream().filter(got::contains).count(),
                    pages.stream().map(PdfText.Page::rotation).distinct().toList(),
                    pages.stream().filter(p -> p.scan() != null).flatMap(p -> p.scan().unsure().stream()).toList(),
                    got.stream().flatMap(l -> AMOUNT.matcher(l).results().map(MatchResult::group)).filter(a -> !all.contains(a)).toList(),
                    AMOUNT.matcher(all).results().map(MatchResult::group).filter(a -> !String.join("\n", got).contains(a)).toList());
            StringBuilder report = new StringBuilder("SCAN %s, %s: %s%n".formatted(quality.name(), name, result));
            got.stream().filter(l -> !truth.contains(l)).limit(6).forEach(l -> report.append("SCAN    read: ").append(l).append('\n'));
            System.out.print(report);
            return result;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private record Task(String name, Quality quality, double exact) {
    }

    /** Four at a time: each page keeps one processor core busy for some seconds. */
    private void check(List<Task> tasks) throws Exception {
        try (var pool = Executors.newFixedThreadPool(4)) {
            List<Future<Result>> results = tasks.stream().map(t -> pool.submit(() -> measure(t.name(), t.quality()))).toList();
            for (int i = 0; i < tasks.size(); i++) {
                Result result = results.get(i).get();
                assertThat(result.wrongAmounts()).as(tasks.get(i).toString()).isEmpty();
                if (tasks.get(i).exact() > 0) {
                    assertThat(result.lostAmounts()).as(tasks.get(i).toString()).isEmpty();
                }
                assertThat((double) result.exact() / result.lines()).as(tasks.get(i).toString()).isGreaterThanOrEqualTo(tasks.get(i).exact());
                assertThat(result.rotations()).containsExactly((360 - tasks.get(i).quality().turn()) % 360);
            }
        }
    }

    private static final Quality TILTED = new Quality("tilted 3 degrees, 150 dpi", 150, 3, 0, 1, 10, 0.4f);
    private static final Quality SIDEWAYS = new Quality("sideways, 200 dpi", 200, -1, 90, 0, 6, 0.6f);
    private static final Quality UPSIDE_DOWN = new Quality("upside down, 200 dpi", 200, 0.5, 180, 0, 6, 0.6f);
    private static final Quality FAX = new Quality("fax, 100 dpi", 100, 0.5, 0, 0, 12, 0.3f);

    @Test
    void readsOrdinaryScansWithoutAWrongAmount() throws Exception {
        check(List.of(new Task("hospital-bill.pdf", Scans.OFFICE, 0.8), new Task("claim-decision.pdf", Scans.OFFICE, 0.9),
                new Task("hospital-bill.pdf", TILTED, 0.8), new Task("hospital-bill.pdf", SIDEWAYS, 0.8),
                new Task("insurance-policy.pdf", TILTED, 0.6),
                new Task("claim-decision.pdf", UPSIDE_DOWN, 0.9)));
    }

    /** The numbers in the README: FULL_SCANS=true ./mvnw test -Dtest=ScanQualityTest */
    @Test
    @EnabledIfEnvironmentVariable(named = "FULL_SCANS", matches = "true")
    void measuresEveryQuality() throws Exception {
        check(Stream.of(Scans.OFFICE, TILTED, SIDEWAYS, UPSIDE_DOWN, FAX).flatMap(q -> Stream.of("hospital-bill.pdf", "claim-decision.pdf", "insurance-policy.pdf")
                .map(name -> new Task(name, q, 0))).toList());
    }

    /** A word must be marked where it stands, also when the page was turned and straightened first. */
    @Test
    void knowsWhereWordsStand() throws Exception {
        for (Quality quality : List.of(TILTED, SIDEWAYS)) {
            var words = read(Scans.scan(demo("hospital-bill.pdf"), quality)).getFirst().scan().words();
            var word = words.stream().filter(w -> w.text().equals("Orthopaedic")).findFirst().orElseThrow();
            // Where DemoDocuments writes it on an A4 page of 595 by 842 points, turned around the middle by the tilt
            double x = 120 + 28 - 297.5, y = 842 - (780 - 15 * 22) - 4 - 421, tilt = Math.toRadians(quality.tilt());
            assertThat(word.x() + word.w() / 2).isCloseTo((x * Math.cos(tilt) - y * Math.sin(tilt) + 297.5) / 595, within(0.01));
            assertThat(word.y() + word.h() / 2).isCloseTo((x * Math.sin(tilt) + y * Math.cos(tilt) + 421) / 842, within(0.01));
        }
    }

    @Test
    void leavesScansToTheUserWithoutTesseract() throws Exception {
        var none = new TextRecogniser(new AppProperties(Path.of("."), true, "", true, false, false, "", 1, 1, "", "no-such-program"));
        assertThat(none.read(new java.awt.image.BufferedImage(50, 50, java.awt.image.BufferedImage.TYPE_BYTE_GRAY), 300)).isNull();
        assertThat(none.available()).isFalse();
    }
}
