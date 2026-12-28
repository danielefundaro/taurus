package com.fundaro.zodiac.taurus.service.export;

/**
 * Text written into a CSV or XLSX file that a spreadsheet would read as a formula. Names, descriptions and notes come
 * from the users: a cell that starts with {@code = + - @} is prefixed with an apostrophe, so the spreadsheet shows it as
 * text instead of running it (formula injection).
 */
public final class SpreadsheetCells {

    private static final String FORMULA_PREFIXES = "=+-@";

    private SpreadsheetCells() {
    }

    /** The value as safe text; {@code null} stays {@code null}. */
    public static String neutralize(String value) {
        if (value != null && !value.isEmpty() && FORMULA_PREFIXES.indexOf(value.charAt(0)) >= 0) return "'" + value;
        return value;
    }

    /** A quoted CSV cell: formulas neutralized, quotes doubled, line breaks turned into spaces; empty for {@code null}. */
    public static String csv(String value) {
        if (value == null) return "";
        return '"' + neutralize(value).replace("\"", "\"\"").replace("\r", " ").replace("\n", " ") + '"';
    }
}
