package org.pressf5.dashboard.service;

import org.apache.poi.ss.usermodel.*;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

@Component
public class ExcelWorkbookValidator {

    private static final String GENERAL_SHEET = "Общее";
    private static final String SPO_SHEET = "СПО";
    private static final String HIGHLIGHT_SHEET = "Подсветка";

    private static final String REGION_TOTAL_NAME =
            "Итого по ДНР (Школы)";

    private static final String SPO_TOTAL_NAME =
            "Итого по ДНР (СПО)";

    private static final String SCHOOL_HEADER = "Школа";

    public void validate(Workbook workbook) {
        if (workbook == null || workbook.getNumberOfSheets() == 0) {
            throw new IllegalArgumentException(
                    "Excel-файл не содержит листов."
            );
        }

        Sheet generalSheet = workbook.getSheet(GENERAL_SHEET);
        Sheet spoSheet = workbook.getSheet(SPO_SHEET);

        validateRequiredSheet(generalSheet, GENERAL_SHEET);
        validateRequiredSheet(spoSheet, SPO_SHEET);

        validateHeader(generalSheet, GENERAL_SHEET);
        validateHeader(spoSheet, SPO_SHEET);

        validateExactlyOneTotal(generalSheet, REGION_TOTAL_NAME);
        validateExactlyOneTotal(spoSheet, SPO_TOTAL_NAME);

        int msuSheetsCount = 0;

        for (int i = 0; i < workbook.getNumberOfSheets(); i++) {
            Sheet sheet = workbook.getSheetAt(i);
            String sheetName = normalize(sheet.getSheetName());

            if (isReservedSheet(sheetName)) {
                continue;
            }

            // Вспомогательные листы не считаем листами МСУ.
            if (!isMsuSheet(sheet)) {
                continue;
            }

            validateMsuSheet(sheet);
            validateMetricHeaders(generalSheet, sheet);

            msuSheetsCount++;
        }

        if (msuSheetsCount == 0) {
            throw new IllegalArgumentException(
                    "В книге не найдены листы МСУ."
            );
        }
    }

    public boolean isMsuSheet(Sheet sheet) {
        return hasSchoolHeader(sheet);
    }

    private boolean hasSchoolHeader(Sheet sheet) {
        if (sheet == null) {
            return false;
        }

        // Поддерживаем оба варианта:
        // A1:A2 объединены — заголовок находится в A1.
        // Заголовок находится непосредственно в A2.
        for (int rowIndex = 0; rowIndex <= 1; rowIndex++) {
            Row row = sheet.getRow(rowIndex);

            if (row != null
                    && equals(cellText(row.getCell(0)), SCHOOL_HEADER)) {
                return true;
            }
        }

        return false;
    }

    private boolean isReservedSheet(String sheetName) {
        return equals(sheetName, GENERAL_SHEET)
                || equals(sheetName, SPO_SHEET)
                || equals(sheetName, HIGHLIGHT_SHEET);
    }

    private void validateRequiredSheet(
            Sheet sheet,
            String sheetName
    ) {
        if (sheet == null) {
            throw new IllegalArgumentException(
                    "В книге отсутствует лист «"
                            + sheetName + "»."
            );
        }
    }

    private void validateHeader(
            Sheet sheet,
            String sheetName
    ) {
        Row header = sheet.getRow(1);

        if (header == null) {
            throw new IllegalArgumentException(
                    "На листе «" + sheetName
                            + "» отсутствует строка заголовков."
            );
        }

        if (!hasSchoolHeader(sheet)) {
            throw new IllegalArgumentException(
                    "На листе «" + sheetName
                            + "» в первом столбце ожидается заголовок «Школа»."
            );
        }

        int lastMetricColumn = lastMetricColumn(header);

        if (lastMetricColumn < 1) {
            throw new IllegalArgumentException(
                    "На листе «" + sheetName
                            + "» отсутствуют показатели."
            );
        }

        Set<String> uniqueHeaders = new HashSet<>();

        for (int column = 1;
             column <= lastMetricColumn;
             column++) {

            String label = normalize(
                    cellText(header.getCell(column))
            );

            if (label.isBlank()) {
                continue;
            }

            String normalizedLabel = label.toLowerCase(Locale.ROOT);

            if (!uniqueHeaders.add(normalizedLabel)) {
                throw new IllegalArgumentException(
                        "На листе «" + sheetName
                                + "» повторяется заголовок «"
                                + label + "»."
                );
            }
        }
    }

    private void validateMetricHeaders(
            Sheet generalSheet,
            Sheet msuSheet
    ) {
        Row generalHeader = generalSheet.getRow(1);
        Row msuHeader = msuSheet.getRow(1);

        int generalLastColumn = lastMetricColumn(generalHeader);
        int msuLastColumn = lastMetricColumn(msuHeader);

        if (generalLastColumn != msuLastColumn) {
            throw new IllegalArgumentException(
                    "На листе МСУ «" + msuSheet.getSheetName()
                            + "» количество столбцов показателей "
                            + "не совпадает с листом «Общее»."
            );
        }

        for (int column = 1;
             column <= generalLastColumn;
             column++) {

            String expected = normalize(
                    cellText(generalHeader.getCell(column))
            );

            String actual = normalize(
                    cellText(msuHeader.getCell(column))
            );

            if (!expected.equalsIgnoreCase(actual)) {
                throw new IllegalArgumentException(
                        "На листе МСУ «"
                                + msuSheet.getSheetName()
                                + "» заголовок столбца "
                                + (column + 1)
                                + " не совпадает с листом «Общее». "
                                + "Ожидается «"
                                + expected
                                + "», найдено «"
                                + actual
                                + "»."
                );
            }
        }
    }

    private int lastMetricColumn(Row header) {
        if (header == null) {
            return 0;
        }

        int last = header.getLastCellNum() - 1;

        while (last >= 1
                && normalize(cellText(header.getCell(last))).isBlank()) {
            last--;
        }

        return last;
    }

    private void validateMsuSheet(Sheet sheet) {
        String sheetName = sheet.getSheetName();

        validateHeader(sheet, sheetName);

        if (sheet.getLastRowNum() < 2
                || sheet.getRow(2) == null) {
            throw new IllegalArgumentException(
                    "На листе МСУ «" + sheetName
                            + "» отсутствует строка агрегированной статистики."
            );
        }
    }

    private void validateExactlyOneTotal(
            Sheet sheet,
            String expectedName
    ) {
        int count = 0;

        for (int rowIndex = 0;
             rowIndex <= sheet.getLastRowNum();
             rowIndex++) {

            Row row = sheet.getRow(rowIndex);

            if (row == null) {
                continue;
            }

            String value = cellText(row.getCell(0));

            if (equals(value, expectedName)) {
                count++;
            }
        }

        if (count == 0) {
            throw new IllegalArgumentException(
                    "На листе «" + sheet.getSheetName()
                            + "» не найдена строка «"
                            + expectedName + "»."
            );
        }

        if (count > 1) {
            throw new IllegalArgumentException(
                    "На листе «" + sheet.getSheetName()
                            + "» обнаружено несколько строк «"
                            + expectedName + "»."
            );
        }
    }

    private String cellText(Cell cell) {
        if (cell == null) {
            return "";
        }

        return switch (cell.getCellType()) {
            case STRING -> normalize(cell.getStringCellValue());

            case NUMERIC -> normalize(
                    String.valueOf(cell.getNumericCellValue())
            );

            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());

            case FORMULA -> normalize(cell.getCellFormula());

            default -> "";
        };
    }

    private String normalize(String value) {
        if (value == null) {
            return "";
        }

        return value
                .replace('\u00A0', ' ')
                .replaceAll("\\s+", " ")
                .trim();
    }

    private boolean equals(String first, String second) {
        return normalize(first).equalsIgnoreCase(
                normalize(second)
        );
    }
}
