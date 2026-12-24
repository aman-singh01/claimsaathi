package com.claimsaathi.demo;

import com.claimsaathi.audit.AuditContext;
import com.claimsaathi.audit.BillItem;
import com.claimsaathi.audit.Deduction;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Writes the bill, policy and decision letter for the demo claim, so the PDFs always match its JSON. */
final class DemoDocuments {
    private static final PDType1Font REGULAR = new PDType1Font(FontName.HELVETICA);
    private static final PDType1Font BOLD = new PDType1Font(FontName.HELVETICA_BOLD);
    private static final float[] BILL = {50, 120, 330, 400};
    private static final float[] LETTER = {50, 250, 330, 410};

    private DemoDocuments() {
    }

    static void write(AuditContext claim, Path directory) throws IOException {
        Files.createDirectories(directory);
        save(directory.resolve("hospital-bill.pdf"), List.of(bill(claim)));
        save(directory.resolve("claim-decision.pdf"), List.of(letter(claim)));
        save(directory.resolve("insurance-policy.pdf"), policy(claim));
    }

    private record Line(boolean bold, float[] columns, String... cells) {
        static Line text(String s) { return new Line(false, new float[]{50}, s); }
        static Line title(String s) { return new Line(true, new float[]{50}, s); }
    }

    private static List<Line> bill(AuditContext claim) {
        List<Line> lines = new ArrayList<>(List.of(Line.title("Example City Hospital"), Line.title("FINAL BILL"),
                Line.text("Patient: Demo Patient"), Line.text("Bill number: DEMO-1001"), Line.text(""),
                new Line(true, BILL, "Date", "Description", "Quantity", "Amount (Rs.)")));
        for (BillItem i : claim.items()) {
            lines.add(new Line(false, BILL, i.serviceDate().toString(), i.description(), i.quantity().toPlainString(),
                    i.amount().toPlainString()));
        }
        lines.add(new Line(true, BILL, "", "Total", "", claim.statedBillTotal().toPlainString()));
        return lines;
    }

    private static List<Line> letter(AuditContext claim) {
        List<Line> lines = new ArrayList<>(List.of(Line.title("Example General Insurance"), Line.title("CLAIM DECISION"),
                Line.text("Insured person: Demo Patient"), Line.text("Bill number: DEMO-1001"), Line.text(""),
                new Line(true, LETTER, "Charge", "Billed (Rs.)", "Cut (Rs.)", "Reason and clause")));
        for (Deduction d : claim.deductions()) {
            BillItem item = claim.itemFor(d).orElseThrow();
            String reason = switch (d.reason()) {
                case ROOM_RENT_LIMIT -> "Room rent limit";
                case PROPORTIONATE -> "Proportionate cut";
                case OTHER -> "Other";
                case NOT_STATED -> "";
            };
            lines.add(new Line(false, LETTER, item.description(), item.amount().toPlainString(),
                    d.amount().toPlainString(), reason + ", " + d.citedClause()));
        }
        lines.add(new Line(true, LETTER, "Total", claim.billedTotal().toPlainString(), claim.deductedTotal().toPlainString()));
        lines.add(Line.title("Amount paid: Rs. " + claim.billedTotal().subtract(claim.deductedTotal()).toPlainString()));
        return lines;
    }

    private static List<List<Line>> policy(AuditContext claim) {
        var room = claim.policy().roomRentClause();
        var ratio = claim.policy().proportionateClause();
        return List.of(
                page("Example General Insurance", "HEALTH POLICY WORDING", "",
                        "1. Definitions",
                        "1.1 Hospitalisation means admission for at least 24 consecutive hours.",
                        "1.2 Room rent means the daily charge for a hospital room.",
                        "1.3 Pre-existing disease means a condition diagnosed or treated in the 36 months before the first policy began.",
                        "1.4 Day care treatment means a procedure that needs less than 24 hours in hospital because of modern techniques.",
                        "1.5 Network hospital means a hospital that has agreed with us to treat you without advance payment.", "",
                        "2. Cover",
                        "2.1 We cover necessary hospitalisation expenses up to the sum insured.",
                        "2.2 We cover medical expenses in the 30 days before admission and the 60 days after discharge, if they relate to the same illness.",
                        "2.3 We cover day care treatment, including cataract surgery, dialysis and chemotherapy.",
                        "2.4 We pay up to Rs. 2,000 for an ambulance for each admission.",
                        "2.5 We cover the hospital expenses of an organ donor when you receive the organ.",
                        "2.6 We cover treatment in AYUSH hospitals up to the sum insured.",
                        "2.7 For every year without a claim, the sum insured grows by 10%, up to 50%."),
                page("3. Waiting periods",
                        "3.1 We do not cover any illness that begins in the first 30 days of the first policy. Accidents are covered from the first day.",
                        "3.2 Hernia, cataract, joint replacement and kidney stones are covered after 24 months.",
                        "3.3 Pre-existing diseases are covered after 36 months of continuous cover.", "",
                        "4. Limits",
                        room.section() + " " + room.quote(), "",
                        ratio.section() + " If the room chosen costs more than the limit in " + room.section() + ",",
                        "doctor, nursing and operation theatre charges are reduced in the same proportion.",
                        ratio.quote(), "",
                        "4.3 We pay up to Rs. 40,000 for cataract surgery on each eye.",
                        "4.4 If you are 61 or older when you first buy the policy, you pay 10% of every claim yourself."),
                page("5. Exclusions",
                        "5.1 We do not cover cosmetic or plastic surgery, unless it is needed after an accident, burns or cancer.",
                        "5.2 We do not cover dental treatment, unless it is needed after an accident.",
                        "5.3 We do not cover spectacles, contact lenses or hearing aids.",
                        "5.4 We do not cover treatment for alcohol or drug addiction.",
                        "5.5 We do not cover infertility treatment or IVF.",
                        "5.6 We do not cover admission only for tests or observation.",
                        "5.7 We do not cover treatment outside India.", "",
                        "6. Making a claim",
                        "6.1 For planned treatment in a network hospital, ask for cashless approval at least 48 hours before admission.",
                        "6.2 In an emergency, tell us within 24 hours of admission.",
                        "6.3 If you paid the hospital yourself, send us the claim within 30 days of discharge.",
                        "6.4 Send the discharge summary, the original bills and receipts, prescriptions, test reports and the claim form.",
                        "6.5 We decide a claim within 15 days of receiving the last document."),
                page("7. Your policy",
                        "7.1 You can cancel the policy within 30 days of receiving it and get your premium back.",
                        "7.2 You can renew the policy for life. We cannot refuse because you made a claim.",
                        "7.3 If you renew within 30 days of the end date, you keep the waiting periods you have completed.",
                        "7.4 You can move to another insurer and keep the waiting periods you have completed. Ask 45 days before renewal.",
                        "7.5 After 60 months of continuous cover, we cannot reject a claim for wrong or missing health information, except for fraud.",
                        "7.6 If you have more than one health policy, you choose which insurer to claim from first.", "",
                        "8. Complaints",
                        "8.1 If you disagree with a decision, write to our grievance officer.",
                        "8.2 If the answer does not satisfy you, you can take the complaint to the Insurance Ombudsman."));
    }

    /** Long lines wrap; "3. Waiting periods" and lines without a number at the top are titles. */
    private static List<Line> page(String... paragraphs) {
        List<Line> lines = new ArrayList<>();
        for (String paragraph : paragraphs) {
            if (paragraph.matches("\\d\\. .*|Example General Insurance|HEALTH POLICY WORDING")) {
                lines.add(Line.title(paragraph));
                continue;
            }
            StringBuilder line = new StringBuilder();
            for (String word : paragraph.split(" ")) {
                if (line.length() + word.length() > 92) {
                    lines.add(Line.text(line.toString()));
                    line.setLength(0);
                }
                line.append(line.isEmpty() ? "" : " ").append(word);
            }
            lines.add(Line.text(line.toString()));
        }
        return lines;
    }

    private static void save(Path file, List<List<Line>> pages) throws IOException {
        try (PDDocument document = new PDDocument()) {
            for (List<Line> lines : pages) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (PDPageContentStream out = new PDPageContentStream(document, page)) {
                    float y = 780;
                    for (Line line : lines) {
                        for (int c = 0; c < line.cells().length; c++) {
                            text(out, line.bold() ? BOLD : REGULAR, 10.5f, line.columns()[c], y, line.cells()[c]);
                        }
                        y -= 22;
                    }
                    text(out, BOLD, 9, 50, 40, "SYNTHETIC DEMO DOCUMENT - not a real hospital, insurer or patient. Page "
                            + document.getNumberOfPages());
                }
            }
            document.save(file.toFile());
        }
    }

    private static void text(PDPageContentStream out, PDType1Font font, float size, float x, float y, String s) throws IOException {
        out.beginText();
        out.setFont(font, size);
        out.newLineAtOffset(x, y);
        out.showText(s);
        out.endText();
    }
}
