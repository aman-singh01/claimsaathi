package com.claimsaathi.cases;

import com.claimsaathi.shared.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.awt.image.ConvolveOp;
import java.awt.image.DataBufferByte;
import java.awt.image.Kernel;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Reads the text of a scanned page with Tesseract, a program without a language model. It reports
 * where each word stands and how sure it is, and it cannot make up a plausible amount the way a
 * model could. That matters, because its text is what every later check compares against.
 */
@Component
class TextRecogniser {
    /** Position and size are fractions of the upright page. */
    record Word(String text, double x, double y, double w, double h) {
    }

    /** turn is how far the page has to be turned clockwise to be upright. unsure lists doubtful words with digits. */
    record Scan(int turn, List<Word> words, String text, List<String> unsure) {
    }

    /** Position and size in pixels. */
    private record Box(String text, double x, double y, double w, double h, double confidence) {
        double middle(double slope) {
            return y + h / 2 - slope * (x + w / 2);
        }
    }

    private static final Logger log = LoggerFactory.getLogger(TextRecogniser.class);
    private static final Pattern TURN = Pattern.compile("Rotate: (\\d+)\\s+Orientation confidence: ([\\d.]+)");
    private static final double SURE_OF_TURN = 2;
    /** Specks and stains get lower values. A doubtful word is kept: losing a "not" would be worse than misspelling it. */
    private static final double WORD = 5;
    private static final Pattern TEXT = Pattern.compile(".*[\\p{L}\\p{N}].*|[-–&%/]");
    private static final double SURE = 80;
    private static final double SMALL_TILT = Math.toRadians(0.3);
    /** Smooths away fine speckle, which made Tesseract read a "1" standing alone in a table as letters. */
    private static final float[] SMOOTH = gaussian(1.3, 3);
    private static final int SECONDS_PER_PAGE = 120;

    private final List<String> command;
    private volatile boolean missing;

    TextRecogniser(AppProperties properties) {
        String text = properties.ocrCommand();
        this.command = text == null || text.isBlank() ? List.of() : List.of(text.strip().split("\\s+"));
        this.missing = command.isEmpty();
    }

    boolean available() {
        return !missing;
    }

    /** Null when Tesseract is not installed or finds no text. */
    Scan read(BufferedImage page, int dpi) throws IOException {
        if (missing) {
            return null;
        }
        int turn = turn(page, dpi);
        BufferedImage upright = turn == 0 ? page : quarterTurns(page, turn / 90);
        double tilt = tilt(upright);
        BufferedImage straight = upright;
        AffineTransform back = new AffineTransform();
        if (Math.abs(tilt) >= SMALL_TILT) {
            // The words are read from the straight page. Their boxes are then moved back to where they stand on the real one
            AffineTransform straighten = AffineTransform.getRotateInstance(-tilt, upright.getWidth() / 2.0, upright.getHeight() / 2.0);
            straight = transformed(upright, straighten, upright.getWidth(), upright.getHeight());
            back = AffineTransform.getRotateInstance(tilt, upright.getWidth() / 2.0, upright.getHeight() / 2.0);
        }
        List<Box> boxes = words(straight, dpi);
        double slope = slope(boxes);
        if (boxes.isEmpty()) {
            return null;
        }
        List<Word> words = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        for (List<Box> row : rows(boxes, slope)) {
            text.append(text.isEmpty() ? "" : "\n").append(row.stream().map(Box::text).collect(Collectors.joining(" ")));
            for (Box b : row) {
                Point2D centre = back.transform(new Point2D.Double(b.x() + b.w() / 2, b.y() + b.h() / 2), null);
                words.add(new Word(b.text(), fraction(centre.getX() - b.w() / 2, upright.getWidth()),
                        fraction(centre.getY() - b.h() / 2, upright.getHeight()),
                        fraction(b.w(), upright.getWidth()), fraction(b.h(), upright.getHeight())));
            }
        }
        List<String> unsure = boxes.stream().filter(b -> b.confidence() < SURE && b.text().chars().anyMatch(Character::isDigit))
                .map(Box::text).toList();
        return new Scan(turn, words, text.toString(), unsure);
    }

    private static double fraction(double part, int whole) {
        return Math.round(Math.clamp(part / whole, 0, 1) * 10_000) / 10_000.0;
    }

    private int turn(BufferedImage page, int dpi) throws IOException {
        Matcher found = TURN.matcher(run(page, dpi, "--psm", "0"));
        return found.find() && Double.parseDouble(found.group(2)) >= SURE_OF_TURN ? Integer.parseInt(found.group(1)) % 360 : 0;
    }

    private List<Box> words(BufferedImage page, int dpi) throws IOException {
        List<Box> words = new ArrayList<>();
        // Mode 6 takes the page as one block. Mode 4, meant for columns, sometimes lost a whole table column
        for (String line : run(smooth(page), dpi, "-l", "eng", "--psm", "6", "tsv").split("\n")) {
            String[] cells = line.strip().split("\t");
            if (cells.length == 12 && cells[0].equals("5") && Double.parseDouble(cells[10]) >= WORD
                    && TEXT.matcher(cells[11]).matches()) {
                words.add(new Box(corrected(cells[11]), Integer.parseInt(cells[6]), Integer.parseInt(cells[7]), Integer.parseInt(cells[8]),
                        Integer.parseInt(cells[9]), Double.parseDouble(cells[10])));
            }
        }
        return words;
    }

    /** Misreadings that cannot be anything else: no amount or clause number ends in a comma and one or two digits. */
    private static String corrected(String word) {
        return word.equals("lf") ? "If" : word.replace(",.", ".").replaceFirst("(\\d),(\\d{1,2})$", "$1.$2");
    }

    /**
     * How far the page is turned, in radians. Rows of text and the gaps between them stand out most when
     * the dark points are added up along the direction of the lines, so the direction with the sharpest
     * change from row to row wins. Points are taken a few pixels apart, which is enough and fast.
     */
    static double tilt(BufferedImage page) {
        int step = Math.max(1, page.getWidth() / 800);
        int width = page.getWidth();
        byte[] greys = ((DataBufferByte) page.getRaster().getDataBuffer()).getData();
        long sum = 0;
        int count = 0;
        for (int i = 0; i < greys.length; i += 101) {
            sum += greys[i] & 0xff;
            count++;
        }
        double dark = 0.65 * sum / count;
        int[] xs = new int[greys.length / (step * step) + 1];
        int[] ys = new int[xs.length];
        int points = 0;
        for (int y = 0; y < page.getHeight(); y += step) {
            for (int x = 0; x < width && points < xs.length; x += step) {
                if ((greys[y * width + x] & 0xff) < dark) {
                    xs[points] = x / step;
                    ys[points++] = y / step;
                }
            }
        }
        double best = 0;
        for (double[] search : new double[][]{{7, 0.5}, {0.5, 0.1}}) {
            double centre = best;
            double bestScore = -1;
            for (int i = (int) Math.round(-search[0] / search[1]); i <= Math.round(search[0] / search[1]); i++) {
                double degrees = centre + i * search[1];
                double score = sharpness(xs, ys, points, Math.tan(Math.toRadians(degrees)), page.getHeight() / step, width / step);
                if (score > bestScore) {
                    bestScore = score;
                    best = degrees;
                }
            }
        }
        return Math.toRadians(best);
    }

    private static double sharpness(int[] xs, int[] ys, int points, double slope, int height, int width) {
        int shift = width / 4;
        int[] rows = new int[height + 2 * shift + 2];
        for (int i = 0; i < points; i++) {
            rows[Math.clamp((int) Math.round(ys[i] - slope * xs[i]) + shift, 0, rows.length - 1)]++;
        }
        double score = 0;
        for (int i = 1; i < rows.length; i++) {
            double change = rows[i] - rows[i - 1];
            score += change * change;
        }
        return score;
    }

    /** How much lines of text fall per pixel to the right: the middle value over neighbouring words. */
    private static double slope(List<Box> words) {
        List<Double> slopes = new ArrayList<>();
        for (int i = 1; i < words.size(); i++) {
            Box a = words.get(i - 1);
            Box b = words.get(i);
            double across = b.x() + b.w() / 2 - a.x() - a.w() / 2;
            double down = b.y() + b.h() - a.y() - a.h();
            if (across > 0 && Math.abs(down) < across / 4) {
                slopes.add(down / across);
            }
        }
        slopes.sort(null);
        return slopes.size() < 5 ? 0 : slopes.get(slopes.size() / 2);
    }

    /** Tesseract can treat table columns as separate blocks, so rows are rebuilt from the positions. */
    private static List<List<Box>> rows(List<Box> words, double slope) {
        List<Box> sorted = words.stream().sorted(Comparator.comparingDouble(b -> b.middle(slope))).toList();
        List<Double> heights = words.stream().map(Box::h).sorted().toList();
        double near = heights.get(heights.size() / 2) * 0.6;
        List<List<Box>> rows = new ArrayList<>();
        double last = Double.NEGATIVE_INFINITY;
        for (Box word : sorted) {
            if (word.middle(slope) - last > near) {
                rows.add(new ArrayList<>());
            }
            rows.getLast().add(word);
            last = word.middle(slope);
        }
        rows.forEach(row -> row.sort(Comparator.comparingDouble(Box::x)));
        return rows;
    }

    private static float[] gaussian(double spread, int reach) {
        float[] weights = new float[2 * reach + 1];
        double sum = 0;
        for (int i = -reach; i <= reach; i++) {
            sum += Math.exp(-i * i / (2 * spread * spread));
        }
        for (int i = -reach; i <= reach; i++) {
            weights[i + reach] = (float) (Math.exp(-i * i / (2 * spread * spread)) / sum);
        }
        return weights;
    }

    private static BufferedImage smooth(BufferedImage page) {
        BufferedImage across = new ConvolveOp(new Kernel(SMOOTH.length, 1, SMOOTH), ConvolveOp.EDGE_NO_OP, null).filter(page, null);
        return new ConvolveOp(new Kernel(1, SMOOTH.length, SMOOTH), ConvolveOp.EDGE_NO_OP, null).filter(across, null);
    }

    private static BufferedImage quarterTurns(BufferedImage page, int turns) {
        int width = turns % 2 == 0 ? page.getWidth() : page.getHeight();
        int height = turns % 2 == 0 ? page.getHeight() : page.getWidth();
        AffineTransform turn = AffineTransform.getTranslateInstance(width / 2.0, height / 2.0);
        turn.quadrantRotate(turns);
        turn.translate(-page.getWidth() / 2.0, -page.getHeight() / 2.0);
        return transformed(page, turn, width, height);
    }

    private static BufferedImage transformed(BufferedImage page, AffineTransform transform, int width, int height) {
        BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = result.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, width, height);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(page, transform, null);
        g.dispose();
        return result;
    }

    /** The image goes in and the text comes out through pipes, so nothing private is written to disk. */
    private String run(BufferedImage page, int dpi, String... options) throws IOException {
        List<String> line = new ArrayList<>(command);
        line.addAll(List.of("stdin", "stdout", "--dpi", String.valueOf(dpi)));
        line.addAll(List.of(options));
        ProcessBuilder builder = new ProcessBuilder(line).redirectError(ProcessBuilder.Redirect.DISCARD);
        builder.environment().put("OMP_THREAD_LIMIT", "1");
        Process process;
        try {
            process = builder.start();
        } catch (IOException e) {
            missing = true;
            log.warn("Scanned pages cannot be read: {} was not found", command.getFirst());
            return "";
        }
        Thread limit = Thread.startVirtualThread(() -> {
            try {
                if (!process.waitFor(SECONDS_PER_PAGE, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                }
            } catch (InterruptedException e) {
                // the page was read in time
            }
        });
        Thread.startVirtualThread(() -> {
            try (OutputStream in = process.getOutputStream()) {
                in.write("P5 %d %d 255\n".formatted(page.getWidth(), page.getHeight()).getBytes(StandardCharsets.US_ASCII));
                in.write(((DataBufferByte) page.getRaster().getDataBuffer()).getData());
            } catch (IOException e) {
                // Tesseract stopped early; its output tells how far it got
            }
        });
        try {
            return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } finally {
            limit.interrupt();
            process.destroy();
        }
    }
}
