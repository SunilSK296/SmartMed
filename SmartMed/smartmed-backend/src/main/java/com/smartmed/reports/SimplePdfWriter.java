package com.smartmed.reports;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal dependency-free PDF generator (text only, Courier, A4 landscape, automatic pagination).
 * Enough for tabular reports; no external PDF library or licence is required.
 */
public final class SimplePdfWriter {

    private static final int PAGE_W = 842;
    private static final int PAGE_H = 595;
    private static final int MARGIN = 36;
    private static final int FONT_SIZE = 8;
    private static final int LEADING = 11;
    /** Courier glyph advance is 0.6 em. */
    public static final int MAX_CHARS = (int) ((PAGE_W - 2 * MARGIN) / (FONT_SIZE * 0.6));

    private final String title;
    private final List<String[]> lines = new ArrayList<>();   // {style, text}: style B (bold) or N

    public SimplePdfWriter(String title) {
        this.title = title;
    }

    public SimplePdfWriter heading(String text) {
        lines.add(new String[]{"B", text});
        return this;
    }

    public SimplePdfWriter line(String text) {
        lines.add(new String[]{"N", text});
        return this;
    }

    public SimplePdfWriter blank() {
        return line("");
    }

    /** Adds a fixed-width table; each column is {@code widths[i]} characters wide (cells are cut / padded). */
    public SimplePdfWriter table(List<String> headers, List<List<String>> rows, int[] widths) {
        heading(row(headers, widths));
        line("-".repeat(Math.min(MAX_CHARS, java.util.Arrays.stream(widths).sum() + widths.length - 1)));
        for (List<String> r : rows) {
            line(row(r, widths));
        }
        return this;
    }

    private static String row(List<String> cells, int[] widths) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < widths.length; i++) {
            String c = i < cells.size() && cells.get(i) != null ? cells.get(i) : "";
            c = c.replace('\n', ' ').replace('\r', ' ');
            if (c.length() > widths[i]) {
                c = c.substring(0, Math.max(0, widths[i] - 1)) + "~";
            }
            sb.append(String.format("%-" + widths[i] + "s", c));
            if (i < widths.length - 1) {
                sb.append(' ');
            }
        }
        return sb.toString();
    }

    public byte[] build() {
        int perPage = (PAGE_H - 2 * MARGIN - 20) / LEADING;
        List<List<String[]>> pages = new ArrayList<>();
        for (int i = 0; i < lines.size(); i += perPage) {
            pages.add(lines.subList(i, Math.min(lines.size(), i + perPage)));
        }
        if (pages.isEmpty()) {
            pages.add(List.of());
        }
        // object numbers: 1 catalog, 2 pages, 3 font regular, 4 font bold, then (page, content) pairs
        List<String> objs = new ArrayList<>();
        StringBuilder kids = new StringBuilder();
        for (int p = 0; p < pages.size(); p++) {
            kids.append(5 + 2 * p).append(" 0 R ");
        }
        objs.add("<< /Type /Catalog /Pages 2 0 R >>");
        objs.add("<< /Type /Pages /Kids [" + kids.toString().trim() + "] /Count " + pages.size() + " >>");
        objs.add("<< /Type /Font /Subtype /Type1 /BaseFont /Courier /Encoding /WinAnsiEncoding >>");
        objs.add("<< /Type /Font /Subtype /Type1 /BaseFont /Courier-Bold /Encoding /WinAnsiEncoding >>");
        for (int p = 0; p < pages.size(); p++) {
            int contentNo = 6 + 2 * p;
            objs.add("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + PAGE_W + " " + PAGE_H + "] /Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents "
                    + contentNo + " 0 R >>");
            StringBuilder cs = new StringBuilder();
            cs.append("BT /F2 9 Tf ").append(MARGIN).append(' ').append(PAGE_H - MARGIN).append(" Td (")
                    .append(escape(title)).append(") Tj ET\n");
            cs.append("BT /F1 7 Tf ").append(PAGE_W - MARGIN - 60).append(' ').append(MARGIN - 18).append(" Td (Page ")
                    .append(p + 1).append('/').append(pages.size()).append(") Tj ET\n");
            int y = PAGE_H - MARGIN - 20;
            for (String[] l : pages.get(p)) {
                cs.append("BT /").append("B".equals(l[0]) ? "F2" : "F1").append(' ').append(FONT_SIZE).append(" Tf ")
                        .append(MARGIN).append(' ').append(y).append(" Td (").append(escape(l[1])).append(") Tj ET\n");
                y -= LEADING;
            }
            byte[] content = cs.toString().getBytes(StandardCharsets.ISO_8859_1);
            objs.add("<< /Length " + content.length + " >>\nstream\n" + new String(content, StandardCharsets.ISO_8859_1)
                    + "endstream");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<Integer> offsets = new ArrayList<>();
        write(out, "%PDF-1.4\n");
        for (int i = 0; i < objs.size(); i++) {
            offsets.add(out.size());
            write(out, (i + 1) + " 0 obj\n" + objs.get(i) + "\nendobj\n");
        }
        int xref = out.size();
        StringBuilder x = new StringBuilder("xref\n0 " + (objs.size() + 1) + "\n0000000000 65535 f \n");
        for (int off : offsets) {
            x.append(String.format("%010d 00000 n \n", off));
        }
        x.append("trailer\n<< /Size ").append(objs.size() + 1).append(" /Root 1 0 R >>\nstartxref\n").append(xref)
                .append("\n%%EOF\n");
        write(out, x.toString());
        return out.toByteArray();
    }

    private static void write(ByteArrayOutputStream out, String s) {
        out.writeBytes(s.getBytes(StandardCharsets.ISO_8859_1));
    }

    /** Escapes PDF string syntax and replaces characters outside Latin-1 (which WinAnsi cannot show). */
    static String escape(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (char c : s.toCharArray()) {
            if (c == '\\' || c == '(' || c == ')') {
                sb.append('\\').append(c);
            } else if (c < 32 || c > 255) {
                sb.append('?');
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
