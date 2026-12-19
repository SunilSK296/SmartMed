package com.smartmed.reports;

import java.nio.charset.StandardCharsets;
import java.util.List;

/** RFC 4180 CSV with protection against spreadsheet formula injection. */
public final class CsvWriter {

    private final StringBuilder sb = new StringBuilder("\uFEFF");   // BOM: Excel opens UTF-8 correctly

    public CsvWriter row(List<?> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(cell(cells.get(i)));
        }
        sb.append("\r\n");
        return this;
    }

    public CsvWriter row(Object... cells) {
        return row(List.of(cells));
    }

    static String cell(Object o) {
        if (o == null) {
            return "";
        }
        String s = String.valueOf(o);
        if (!s.isEmpty() && (o instanceof CharSequence) && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) {
            s = "'" + s;                                                  // neutralise formulas
        }
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            s = "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    public byte[] bytes() {
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }
}
