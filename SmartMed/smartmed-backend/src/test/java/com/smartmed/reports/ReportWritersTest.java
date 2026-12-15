package com.smartmed.reports;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReportWritersTest {

    @Test void csvEscapesQuotesCommasAndNewlines() {
        String csv = new String(new CsvWriter().row("a,b", "say \"hi\"", "line1\nline2", 5).bytes(), StandardCharsets.UTF_8);
        assertTrue(csv.contains("\"a,b\",\"say \"\"hi\"\"\",\"line1\nline2\",5\r\n"));
    }

    @Test void csvNeutralisesFormulaInjection() {
        String csv = new String(new CsvWriter().row("=cmd|' /C calc'!A0", "+1", "-1", "@SUM(A1)", -5).bytes(), StandardCharsets.UTF_8);
        assertTrue(csv.contains("'=cmd"));
        assertTrue(csv.contains(",'+1,'-1,'@SUM(A1),-5"), "numbers stay numbers, text formulas are neutralised: " + csv);
    }

    @Test void pdfHasValidStructureAndPaginates() {
        SimplePdfWriter w = new SimplePdfWriter("Test report (with) \\ special");
        List<List<String>> rows = new ArrayList<>();
        for (int i = 0; i < 200; i++) rows.add(List.of("Medicine " + i, String.valueOf(i * 3), "ünïcode ✓ (x)"));
        w.table(List.of("Name", "Qty", "Note"), rows, new int[]{30, 8, 20});
        byte[] pdf = w.build();
        String s = new String(pdf, StandardCharsets.ISO_8859_1);
        assertTrue(s.startsWith("%PDF-1.4"));
        assertTrue(s.trim().endsWith("%%EOF"));
        int pages = (int) s.split("/Type /Page /Parent", -1).length - 1;
        assertTrue(pages >= 4, "expected multiple pages, got " + pages);
        assertTrue(s.contains("/Count " + pages));
        // xref offsets must point at "N 0 obj"
        int xrefPos = Integer.parseInt(s.substring(s.lastIndexOf("startxref") + 10, s.lastIndexOf("%%EOF")).trim());
        assertTrue(s.substring(xrefPos).startsWith("xref"));
        String[] xl = s.substring(xrefPos).split("\n");
        int count = Integer.parseInt(xl[1].split(" ")[1]);
        for (int i = 1; i < count; i++) {
            int off = Integer.parseInt(xl[2 + i].substring(0, 10));
            assertTrue(s.substring(off).startsWith(i + " 0 obj"), "object " + i);
        }
        assertFalse(s.contains("✓"));
    }

    @Test void emptyPdfStillValid() {
        byte[] pdf = new SimplePdfWriter("Empty").build();
        assertTrue(new String(pdf, StandardCharsets.ISO_8859_1).contains("/Count 1"));
    }
}
