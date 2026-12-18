package com.smartmed.consumption;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Universal Excel (.xlsx) and CSV/TSV parser for bulk medicine consumption.
 * Built entirely with standard JDK tools (java.util.zip and javax.xml) without external dependencies.
 */
public final class ExcelSheetParser {

    public record RawRow(int rowNumber, String medicine, long quantity, String department, Instant consumedAt) {}

    private static final Pattern COL_PATTERN = Pattern.compile("([A-Z]+)([0-9]+)");

    private ExcelSheetParser() {}

    public static List<RawRow> parse(byte[] bytes, String filename) {
        if (bytes == null || bytes.length == 0) {
            return List.of();
        }
        List<List<String>> table;
        boolean zipMagic = hasZipMagic(bytes);
        if (zipMagic || (filename != null && filename.toLowerCase().endsWith(".xlsx"))) {
            try {
                table = parseXlsx(bytes);
            } catch (Exception e) {
                if (zipMagic) {
                    throw new IllegalArgumentException("Invalid .xlsx spreadsheet: " + e.getMessage(), e);
                }
                // Non-ZIP file with .xlsx extension (e.g., plain CSV saved with .xlsx name): fallback to CSV
                table = parseCsv(bytes);
            }
        } else {
            table = parseCsv(bytes);
        }
        return convertToRawRows(table);
    }

    private static boolean hasZipMagic(byte[] bytes) {
        // ZIP magic bytes: PK\u0003\u0004 (0x50, 0x4B, 0x03, 0x04)
        return bytes.length >= 4 && bytes[0] == 0x50 && bytes[1] == 0x4B && bytes[2] == 0x03 && bytes[3] == 0x04;
    }

    private static List<List<String>> parseXlsx(byte[] bytes) throws Exception {
        Map<String, byte[]> zipFiles = new HashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    zipFiles.put(entry.getName(), zis.readAllBytes());
                }
                zis.closeEntry();
            }
        }
        if (zipFiles.isEmpty()) {
            throw new IllegalArgumentException("Invalid or corrupted .xlsx archive");
        }

        // 1. Parse sharedStrings.xml if present
        List<String> sharedStrings = new ArrayList<>();
        byte[] sstBytes = zipFiles.get("xl/sharedStrings.xml");
        if (sstBytes != null) {
            Document doc = newSecureXmlBuilder().parse(new ByteArrayInputStream(sstBytes));
            NodeList siList = doc.getElementsByTagName("si");
            for (int i = 0; i < siList.getLength(); i++) {
                Element si = (Element) siList.item(i);
                NodeList tList = si.getElementsByTagName("t");
                StringBuilder sb = new StringBuilder();
                for (int j = 0; j < tList.getLength(); j++) {
                    sb.append(tList.item(j).getTextContent());
                }
                sharedStrings.add(sb.toString().trim());
            }
        }

        // 2. Find sheet1.xml (or first worksheet)
        byte[] sheetBytes = zipFiles.get("xl/worksheets/sheet1.xml");
        if (sheetBytes == null) {
            for (Map.Entry<String, byte[]> e : zipFiles.entrySet()) {
                if (e.getKey().startsWith("xl/worksheets/sheet") && e.getKey().endsWith(".xml")) {
                    sheetBytes = e.getValue();
                    break;
                }
            }
        }
        if (sheetBytes == null) {
            return List.of();
        }

        Document doc = newSecureXmlBuilder().parse(new ByteArrayInputStream(sheetBytes));

        List<List<String>> table = new ArrayList<>();
        NodeList rowList = doc.getElementsByTagName("row");
        for (int i = 0; i < rowList.getLength(); i++) {
            Element rowEl = (Element) rowList.item(i);
            NodeList cList = rowEl.getElementsByTagName("c");
            List<String> row = new ArrayList<>();
            for (int j = 0; j < cList.getLength(); j++) {
                Element c = (Element) cList.item(j);
                String ref = c.getAttribute("r"); // e.g. A1, B1, C2
                String t = c.getAttribute("t");   // s, inlineStr, str, n
                int colIndex = (ref == null || ref.isEmpty()) ? row.size() : getColumnIndex(ref);

                while (row.size() <= colIndex) {
                    row.add("");
                }

                String val = "";
                NodeList vList = c.getElementsByTagName("v");
                if (vList.getLength() > 0) {
                    val = vList.item(0).getTextContent().trim();
                } else {
                    NodeList isList = c.getElementsByTagName("is");
                    if (isList.getLength() > 0) {
                        val = isList.item(0).getTextContent().trim();
                    }
                }

                if ("s".equals(t)) {
                    try {
                        int idx = Integer.parseInt(val);
                        val = (idx >= 0 && idx < sharedStrings.size()) ? sharedStrings.get(idx) : "";
                    } catch (NumberFormatException ignored) {
                        val = "";
                    }
                }
                row.set(colIndex, val);
            }
            table.add(row);
        }
        return table;
    }

    private static DocumentBuilder newSecureXmlBuilder() throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true);
        dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
        dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        dbf.setXIncludeAware(false);
        dbf.setExpandEntityReferences(false);
        return dbf.newDocumentBuilder();
    }

    private static int getColumnIndex(String cellRef) {
        if (cellRef == null || cellRef.isEmpty()) {
            return 0;
        }
        Matcher m = COL_PATTERN.matcher(cellRef);
        if (m.find()) {
            String colStr = m.group(1);
            int col = 0;
            for (char ch : colStr.toUpperCase().toCharArray()) {
                col = col * 26 + (ch - 'A' + 1);
            }
            return Math.max(0, col - 1);
        }
        return 0;
    }

    private static List<List<String>> parseCsv(byte[] bytes) {
        List<List<String>> table = new ArrayList<>();
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1); // Strip UTF-8 BOM
        }
        try (BufferedReader br = new BufferedReader(new InputStreamReader(
                new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8))) {
            String line;
            char delimiter = ',';
            boolean delimiterDetected = false;
            while ((line = br.readLine()) != null) {
                if (line.trim().isEmpty()) {
                    continue;
                }
                if (!delimiterDetected) {
                    if (line.contains(";") && !line.contains(",")) {
                        delimiter = ';';
                    } else if (line.contains("\t") && !line.contains(",")) {
                        delimiter = '\t';
                    }
                    delimiterDetected = true;
                }
                table.add(parseCsvLine(line, delimiter));
            }
        } catch (Exception ignored) {}
        return table;
    }

    private static List<String> parseCsvLine(String line, char delimiter) {
        List<String> cells = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    sb.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (c == delimiter && !inQuotes) {
                cells.add(cleanCell(sb.toString()));
                sb.setLength(0);
            } else {
                sb.append(c);
            }
        }
        cells.add(cleanCell(sb.toString()));
        return cells;
    }

    private static String cleanCell(String s) {
        String trimmed = s.trim();
        if (trimmed.startsWith("'=")) { // neutralise formula injection
            trimmed = trimmed.substring(1);
        }
        return trimmed;
    }

    private static List<RawRow> convertToRawRows(List<List<String>> table) {
        if (table == null || table.isEmpty()) {
            return List.of();
        }

        int medCol = 0;
        int qtyCol = 1;
        int deptCol = 2;
        int dateCol = 3;

        int startIndex = 0;
        List<String> firstRow = table.get(0);
        boolean hasHeader = isHeaderRow(firstRow);

        if (hasHeader) {
            startIndex = 1;
            medCol = -1;
            qtyCol = -1;
            deptCol = -1;
            dateCol = -1;
            for (int col = 0; col < firstRow.size(); col++) {
                String h = firstRow.get(col).toLowerCase().replaceAll("[^a-z]", "");
                if (medCol < 0 && (h.contains("medicin") || h.contains("item") || h.contains("drug") || h.contains("name") || h.equals("code"))) {
                    medCol = col;
                } else if (qtyCol < 0 && (h.contains("quant") || h.contains("qty") || h.contains("count") || h.contains("unit") || h.contains("amount"))) {
                    qtyCol = col;
                } else if (deptCol < 0 && (h.contains("dep") || h.contains("ward") || h.contains("loc"))) {
                    deptCol = col;
                } else if (dateCol < 0 && (h.contains("date") || h.contains("time") || h.contains("consumed"))) {
                    dateCol = col;
                }
            }
        }

        List<RawRow> result = new ArrayList<>();
        for (int i = startIndex; i < table.size(); i++) {
            List<String> row = table.get(i);
            if (row.isEmpty() || row.stream().allMatch(String::isBlank)) {
                continue;
            }
            int rowNumber = i + 1; // 1-based for human readability

            String med = (medCol >= 0 && medCol < row.size()) ? row.get(medCol).trim() : "";
            long qty = 0;
            if (qtyCol >= 0 && qtyCol < row.size()) {
                qty = parseQuantity(row.get(qtyCol).trim());
            }

            String dept = (deptCol >= 0 && deptCol < row.size()) ? row.get(deptCol).trim() : "";
            Instant date = null;
            if (dateCol >= 0 && dateCol < row.size() && !row.get(dateCol).isBlank()) {
                date = parseDate(row.get(dateCol).trim());
            }

            result.add(new RawRow(rowNumber, med, qty, dept, date));
        }
        return result;
    }

    private static long parseQuantity(String qtyStr) {
        if (qtyStr.isEmpty()) {
            return 0;
        }
        try {
            if (qtyStr.contains(".")) {
                double d = Double.parseDouble(qtyStr);
                if (!Double.isFinite(d) || d != Math.rint(d)) {
                    return 0;
                }
                return (long) d;
            }
            return Long.parseLong(qtyStr);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static boolean isHeaderRow(List<String> row) {
        if (row == null || row.isEmpty()) {
            return false;
        }
        for (String cell : row) {
            String lower = cell.toLowerCase().replaceAll("[^a-z]", "");
            if (lower.contains("medicin") || lower.contains("item") || lower.contains("qty")
                    || lower.contains("quant") || lower.contains("department") || lower.contains("ward")) {
                return true;
            }
        }
        return false;
    }

    private static Instant parseDate(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(s);
        } catch (DateTimeParseException ignored) {}
        try {
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
            return LocalDateTime.parse(s, fmt).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {}
        try {
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
            return LocalDateTime.parse(s, fmt).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {}
        try {
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd");
            return LocalDate.parse(s, fmt).atStartOfDay().toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {}
        try {
            long epoch = Long.parseLong(s);
            return Instant.ofEpochMilli(epoch);
        } catch (NumberFormatException ignored) {}
        return null;
    }
}

