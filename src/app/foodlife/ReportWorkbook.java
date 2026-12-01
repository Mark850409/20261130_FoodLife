package app.foodlife;

import org.json.JSONObject;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class ReportWorkbook {
    static final String MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String DECLARATION = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>";
    private static final String SPREADSHEET = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String RELS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String PACKAGE_RELS = "http://schemas.openxmlformats.org/package/2006/relationships";
    private static final String CONTENT_TYPES = "http://schemas.openxmlformats.org/package/2006/content-types";
    private static final String BOOK_PART = "application/vnd.openxmlformats-officedocument.spreadsheetml.";
    private static final String[] SUMMARY_HEADERS = summaryHeaders();
    private static final String[] DETAIL_HEADERS = {"日期", "餐別", "餐點／食材", "品牌", "食用份量", "熱量（大卡）"};
    private static final LocalDate EXCEL_EPOCH = LocalDate.of(1899, 12, 31);
    private static final LocalDate EXCEL_LEAP_BUG = LocalDate.of(1900, 3, 1);
    private static final int HEADER = 1;
    private static final int DATE = 2;
    private static final int NUMBER = 3;
    private static final int WRAP = 4;
    private static final int TOTAL = 5;
    private static final int TEXT = 0;
    private static final int MAX_CELL_TEXT = 32767;
    private static final int MAX_EXCEL_ROWS = 1048576;

    private final ZipOutputStream zip;
    private final BufferedWriter xml;
    private final Report report;

    private ReportWorkbook(ZipOutputStream zip, Report report) {
        this.zip = zip;
        this.report = report;
        xml = new BufferedWriter(new OutputStreamWriter(zip, StandardCharsets.UTF_8));
    }

    static void write(OutputStream destination, Report report) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(destination)) {
            ReportWorkbook workbook = new ReportWorkbook(zip, report);
            workbook.packageParts();
            workbook.summary();
            workbook.details();
        }
    }

    private void packageParts() throws IOException {
        part("[Content_Types].xml", "<Types xmlns=\"" + CONTENT_TYPES + "\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"" + BOOK_PART + "sheet.main+xml\"/>"
                + "<Override PartName=\"/xl/styles.xml\" ContentType=\"" + BOOK_PART + "styles+xml\"/>"
                + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"" + BOOK_PART + "worksheet+xml\"/>"
                + "<Override PartName=\"/xl/worksheets/sheet2.xml\" ContentType=\"" + BOOK_PART + "worksheet+xml\"/>"
                + "</Types>");
        part("_rels/.rels", "<Relationships xmlns=\"" + PACKAGE_RELS + "\">"
                + relationship("rId1", "officeDocument", "xl/workbook.xml") + "</Relationships>");
        part("xl/workbook.xml", "<workbook xmlns=\"" + SPREADSHEET + "\" xmlns:r=\"" + RELS + "\">"
                + "<bookViews><workbookView/></bookViews>"
                + "<sheets><sheet name=\"每日餐別\" sheetId=\"1\" r:id=\"rId1\"/>"
                + "<sheet name=\"逐筆明細\" sheetId=\"2\" r:id=\"rId2\"/></sheets></workbook>");
        part("xl/_rels/workbook.xml.rels", "<Relationships xmlns=\"" + PACKAGE_RELS + "\">"
                + relationship("rId1", "worksheet", "worksheets/sheet1.xml")
                + relationship("rId2", "worksheet", "worksheets/sheet2.xml")
                + relationship("rId3", "styles", "styles.xml") + "</Relationships>");
        part("xl/styles.xml", styles());
    }

    private static String relationship(String id, String type, String target) {
        return "<Relationship Id=\"" + id + "\" Type=\"" + RELS + "/" + type + "\" Target=\"" + target + "\"/>";
    }

    private static String styles() {
        return "<styleSheet xmlns=\"" + SPREADSHEET + "\">"
                + "<numFmts count=\"2\"><numFmt numFmtId=\"164\" formatCode=\"yyyy-mm-dd\"/>"
                + "<numFmt numFmtId=\"165\" formatCode=\"#,##0.##\"/></numFmts>"
                + "<fonts count=\"3\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font>"
                + "<font><b/><sz val=\"11\"/><color rgb=\"FFFFFFFF\"/><name val=\"Calibri\"/></font>"
                + "<font><b/><sz val=\"11\"/><color rgb=\"FF175C49\"/><name val=\"Calibri\"/></font></fonts>"
                + "<fills count=\"4\"><fill><patternFill patternType=\"none\"/></fill>"
                + "<fill><patternFill patternType=\"gray125\"/></fill>"
                + "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF175C49\"/><bgColor indexed=\"64\"/></patternFill></fill>"
                + "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFE4EEE6\"/><bgColor indexed=\"64\"/></patternFill></fill></fills>"
                + "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>"
                + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
                + "<cellXfs count=\"6\">" + style(0, 0, 0, null)
                + style(0, 1, 2, "vertical=\"center\" horizontal=\"center\" wrapText=\"1\"")
                + style(164, 0, 0, "vertical=\"top\"")
                + style(165, 0, 0, "vertical=\"top\"")
                + style(0, 0, 0, "vertical=\"top\" wrapText=\"1\"")
                + style(165, 2, 3, "vertical=\"top\"")
                + "</cellXfs><cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/>"
                + "</cellStyles></styleSheet>";
    }

    private static String style(int format, int font, int fill, String alignment) {
        String xf = "<xf numFmtId=\"" + format + "\" fontId=\"" + font + "\" fillId=\"" + fill
                + "\" borderId=\"0\" xfId=\"0\"";
        if (format != 0) xf += " applyNumberFormat=\"1\"";
        if (font != 0) xf += " applyFont=\"1\"";
        if (fill != 0) xf += " applyFill=\"1\"";
        return alignment == null ? xf + "/>" : xf + " applyAlignment=\"1\"><alignment " + alignment + "/></xf>";
    }

    private static String[] summaryHeaders() {
        String[] headers = new String[FoodData.MEALS.length * 2 + 2];
        headers[0] = "日期";
        for (int meal = 0; meal < FoodData.MEALS.length; meal++) {
            String name = FoodData.MEALS[meal];
            headers[1 + meal * 2] = meal < FoodData.SNACK_MEAL ? name + "餐點" : name;
            headers[2 + meal * 2] = name + "熱量（大卡）";
        }
        headers[headers.length - 1] = "全日熱量（大卡）";
        return headers;
    }

    private void summary() throws IOException {
        int[] widths = new int[SUMMARY_HEADERS.length];
        widths[0] = 14;
        for (int meal = 0; meal < FoodData.MEALS.length; meal++) {
            widths[1 + meal * 2] = meal < FoodData.SNACK_MEAL ? 33 : 29;
            widths[2 + meal * 2] = 15;
        }
        widths[widths.length - 1] = 16;
        sheet("xl/worksheets/sheet1.xml", SUMMARY_HEADERS, widths);
        int row = 1;
        for (Report.Day day : report.days) {
            StringBuilder[] names = new StringBuilder[FoodData.MEALS.length];
            int[] lines = new int[names.length];
            for (JSONObject entry : day.entries) {
                int meal = entry.optInt("meal");
                if (names[meal] == null) names[meal] = new StringBuilder();
                if (names[meal].length() >= MAX_CELL_TEXT - 512) continue;
                if (lines[meal]++ > 0) names[meal].append('\n');
                names[meal].append(foodName(entry, true));
            }
            int height = 1;
            for (int count : lines) height = Math.max(height, count);
            startRow(++row, Math.min(240, 19 * height));
            dateCell(0, row, day.date);
            for (int meal = 0; meal < names.length; meal++) {
                if (names[meal] != null) {
                    if (names[meal].length() >= MAX_CELL_TEXT - 512) names[meal].append("\n其餘餐點請見逐筆明細");
                    textCell(1 + meal * 2, row, names[meal].toString(), WRAP);
                    numberCell(2 + meal * 2, row, day.meals[meal], NUMBER);
                }
            }
            if (day.recorded) numberCell(SUMMARY_HEADERS.length - 1, row, day.total, TOTAL);
            xml.write("</row>");
        }
        endSheet(SUMMARY_HEADERS.length, row);
    }

    private void details() throws IOException {
        sheet("xl/worksheets/sheet2.xml", DETAIL_HEADERS, new int[]{14, 12, 37, 26, 28, 15});
        int row = 1;
        for (Report.Day day : report.days) {
            for (JSONObject entry : day.entries) {
                if (row == MAX_EXCEL_ROWS) throw new IOException("Excel row limit");
                startRow(++row, 0);
                dateCell(0, row, day.date);
                textCell(1, row, FoodData.MEALS[entry.optInt("meal")], TEXT);
                textCell(2, row, foodName(entry, false), WRAP);
                String brand = entry.optString("brand");
                if (!brand.isEmpty()) textCell(3, row, brand, WRAP);
                String portion = portion(entry);
                if (!portion.isEmpty()) textCell(4, row, portion, WRAP);
                numberCell(5, row, entry.optDouble("kcal", 0), NUMBER);
                xml.write("</row>");
            }
        }
        endSheet(DETAIL_HEADERS.length, row);
    }

    private static String foodName(JSONObject entry, boolean includeBrand) {
        String name = entry.optString("name").replace('\r', ' ').replace('\n', ' ');
        String brand = entry.optString("brand");
        return !includeBrand || brand.isEmpty() ? name : name + "（" + brand + "）";
    }

    private static String portion(JSONObject entry) {
        if (entry.has("grams")) return plain(entry.optDouble("grams")) + " g";
        if (!entry.has("portions")) return entry.optString("serving");
        String unit = entry.optString("serving");
        return plain(entry.optDouble("portions")) + " 份" + (unit.isEmpty() ? "" : "（基準 " + unit + "）");
    }

    private static String plain(double amount) {
        return Double.isFinite(amount) ? java.math.BigDecimal.valueOf(amount)
                .setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() : "";
    }

    private void sheet(String name, String[] headers, int[] widths) throws IOException {
        beginPart(name);
        xml.write("<worksheet xmlns=\"" + SPREADSHEET + "\"><sheetViews><sheetView workbookViewId=\"0\">"
                + "<pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/>"
                + "</sheetView></sheetViews><sheetFormatPr defaultRowHeight=\"16\"/><cols>");
        for (int i = 0; i < widths.length; i++) {
            xml.write("<col min=\"" + (i + 1) + "\" max=\"" + (i + 1) + "\" width=\""
                    + widths[i] + "\" customWidth=\"1\"/>");
        }
        xml.write("</cols><sheetData>");
        startRow(1, 29);
        for (int i = 0; i < headers.length; i++) textCell(i, 1, headers[i], HEADER);
        xml.write("</row>");
    }

    private void endSheet(int columns, int rows) throws IOException {
        xml.write("</sheetData><autoFilter ref=\"A1:" + reference(columns - 1, rows) + "\"/></worksheet>");
        endPart();
    }

    private void startRow(int row, int height) throws IOException {
        xml.write("<row r=\"" + row + "\"" + (height > 0 ? " ht=\"" + height + "\" customHeight=\"1\"" : "") + ">");
    }

    private void dateCell(int col, int row, LocalDate date) throws IOException {
        if (date.isBefore(EXCEL_EPOCH) || date.getYear() > 9999) {
            textCell(col, row, date.toString(), TEXT);
        } else {
            long serial = ChronoUnit.DAYS.between(EXCEL_EPOCH, date);
            numberCell(col, row, serial + (date.isBefore(EXCEL_LEAP_BUG) ? 0 : 1), DATE);
        }
    }

    private void numberCell(int col, int row, double amount, int style) throws IOException {
        if (!Double.isFinite(amount)) return;
        xml.write("<c r=\"" + reference(col, row) + "\" s=\"" + style + "\"><v>"
                + Double.toString(amount) + "</v></c>");
    }

    private void textCell(int col, int row, String value, int style) throws IOException {
        xml.write("<c r=\"" + reference(col, row) + "\" s=\"" + style
                + "\" t=\"inlineStr\"><is><t xml:space=\"preserve\">");
        writeText(value);
        xml.write("</t></is></c>");
    }

    private static String reference(int col, int row) {
        return String.valueOf((char) ('A' + col)) + row;
    }

    private void writeText(String value) throws IOException {
        int limit = Math.min(value.length(), MAX_CELL_TEXT);
        for (int i = 0; i < limit;) {
            int code = value.codePointAt(i);
            i += Character.charCount(code);
            if (i > limit) break;
            switch (code) {
                case '&': xml.write("&amp;"); break;
                case '<': xml.write("&lt;"); break;
                case '>': xml.write("&gt;"); break;
                case '\r': xml.write("&#13;"); break;
                default:
                    if (code == '\t' || code == '\n' || (code >= 32 && code <= 0xD7FF)
                            || (code >= 0xE000 && code <= 0xFFFD) || code >= 0x10000) {
                        xml.write(Character.toChars(code));
                    }
            }
        }
    }

    private void part(String name, String content) throws IOException {
        beginPart(name);
        xml.write(content);
        endPart();
    }

    private void beginPart(String name) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        xml.write(DECLARATION);
    }

    private void endPart() throws IOException {
        xml.flush();
        zip.closeEntry();
    }
}
