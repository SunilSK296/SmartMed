package com.smartmed.consumption;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ExcelSheetParserTest {

    @Test
    @DisplayName("Parses standard CSV with headers and trims values")
    void parseCsvWithHeaders() {
        String csv = "Medicine,Quantity,Department,Date\n"
                + "Amoxicillin 500mg,10,ICU,2026-11-16 10:30:00\n"
                + "Paracetamol 500mg,25,Emergency,\n";

        List<ExcelSheetParser.RawRow> rows = ExcelSheetParser.parse(csv.getBytes(StandardCharsets.UTF_8), "test.csv");
        assertEquals(2, rows.size());

        ExcelSheetParser.RawRow r1 = rows.get(0);
        assertEquals(2, r1.rowNumber()); // Row 2 in spreadsheet
        assertEquals("Amoxicillin 500mg", r1.medicine());
        assertEquals(10, r1.quantity());
        assertEquals("ICU", r1.department());
        assertNotNull(r1.consumedAt());

        ExcelSheetParser.RawRow r2 = rows.get(1);
        assertEquals(3, r2.rowNumber());
        assertEquals("Paracetamol 500mg", r2.medicine());
        assertEquals(25, r2.quantity());
        assertEquals("Emergency", r2.department());
        assertNull(r2.consumedAt());
    }

    @Test
    @DisplayName("Parses CSV with quoted fields and embedded commas")
    void parseCsvWithQuotedFields() {
        String csv = "Medicine,Quantity,Department\n"
                + "\"Paracetamol, Oral Suspension\",5,Pediatrics\n"
                + "\"Ibuprofen \"\"Extra\"\"\",15,Surgery\n";

        List<ExcelSheetParser.RawRow> rows = ExcelSheetParser.parse(csv.getBytes(StandardCharsets.UTF_8), "data.csv");
        assertEquals(2, rows.size());
        assertEquals("Paracetamol, Oral Suspension", rows.get(0).medicine());
        assertEquals(5, rows.get(0).quantity());
        assertEquals("Pediatrics", rows.get(0).department());

        assertEquals("Ibuprofen \"Extra\"", rows.get(1).medicine());
        assertEquals(15, rows.get(1).quantity());
        assertEquals("Surgery", rows.get(1).department());
    }

    @Test
    @DisplayName("Parses semicolon-delimited CSV")
    void parseSemicolonDelimitedCsv() {
        String csv = "Medicine;Quantity;Department\n"
                + "Amoxicillin;12;ICU\n";

        List<ExcelSheetParser.RawRow> rows = ExcelSheetParser.parse(csv.getBytes(StandardCharsets.UTF_8), "semicolon.csv");
        assertEquals(1, rows.size());
        assertEquals("Amoxicillin", rows.get(0).medicine());
        assertEquals(12, rows.get(0).quantity());
        assertEquals("ICU", rows.get(0).department());
    }

    @Test
    @DisplayName("Parses synthetic XLSX zip archive")
    void parseSyntheticXlsx() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            // Add xl/sharedStrings.xml
            zos.putNextEntry(new ZipEntry("xl/sharedStrings.xml"));
            String sst = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                    + "<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" count=\"5\" uniqueCount=\"5\">\n"
                    + "  <si><t>Medicine</t></si>\n"
                    + "  <si><t>Quantity</t></si>\n"
                    + "  <si><t>Department</t></si>\n"
                    + "  <si><t>Amoxicillin</t></si>\n"
                    + "  <si><t>General Ward</t></si>\n"
                    + "</sst>";
            zos.write(sst.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            // Add xl/worksheets/sheet1.xml
            zos.putNextEntry(new ZipEntry("xl/worksheets/sheet1.xml"));
            String sheet = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                    + "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">\n"
                    + "  <sheetData>\n"
                    + "    <row r=\"1\">\n"
                    + "      <c r=\"A1\" t=\"s\"><v>0</v></c>\n"
                    + "      <c r=\"B1\" t=\"s\"><v>1</v></c>\n"
                    + "      <c r=\"C1\" t=\"s\"><v>2</v></c>\n"
                    + "    </row>\n"
                    + "    <row r=\"2\">\n"
                    + "      <c r=\"A2\" t=\"s\"><v>3</v></c>\n"
                    + "      <c r=\"B2\"><v>20</v></c>\n"
                    + "      <c r=\"C2\" t=\"s\"><v>4</v></c>\n"
                    + "    </row>\n"
                    + "  </sheetData>\n"
                    + "</worksheet>";
            zos.write(sheet.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        byte[] xlsxBytes = baos.toByteArray();
        List<ExcelSheetParser.RawRow> rows = ExcelSheetParser.parse(xlsxBytes, "consumption.xlsx");
        assertEquals(1, rows.size());
        assertEquals("Amoxicillin", rows.get(0).medicine());
        assertEquals(20, rows.get(0).quantity());
        assertEquals("General Ward", rows.get(0).department());
    }

    @Test
    @DisplayName("Empty or null input returns empty list")
    void emptyOrNullInput() {
        assertTrue(ExcelSheetParser.parse(null, "test.csv").isEmpty());
        assertTrue(ExcelSheetParser.parse(new byte[0], "test.csv").isEmpty());
    }

    @Test
    @DisplayName("Blank or invalid quantities yield 0 instead of defaulting to 1")
    void invalidQuantitiesYieldZero() {
        String csv = "Medicine,Quantity,Department,Notes\n"
                + "Amoxicillin,,ICU,2026-11-16\n"
                + "Paracetamol,abc,Emergency,note\n"
                + "Insulin,10.5,ICU,note\n"
                + "Ibuprofen,10.0,ICU,note\n";

        List<ExcelSheetParser.RawRow> rows = ExcelSheetParser.parse(csv.getBytes(StandardCharsets.UTF_8), "badqty.csv");
        assertEquals(4, rows.size());
        assertEquals(0, rows.get(0).quantity());
        assertEquals(0, rows.get(1).quantity());
        assertEquals(0, rows.get(2).quantity());
        assertEquals(10, rows.get(3).quantity());
        assertNull(rows.get(0).consumedAt(), "Notes column must not be parsed as Date when no Date header exists");
    }

    @Test
    @DisplayName("Corrupted ZIP bytes for xlsx throw IllegalArgumentException instead of CSV fallback")
    void corruptedZipThrows() {
        byte[] badZip = new byte[]{0x50, 0x4B, 0x03, 0x04, 0x00, 0x01, 0x02};
        assertThrows(IllegalArgumentException.class, () -> ExcelSheetParser.parse(badZip, "corrupt.xlsx"));
    }
}

