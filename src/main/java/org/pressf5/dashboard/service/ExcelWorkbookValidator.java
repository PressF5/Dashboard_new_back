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

        validateExactlyOneTotal(
                generalSheet,
                REGION_TOTAL_NAME
        );

        validateExactlyOneTotal(
                spoSheet,
                SPO_TOTAL_NAME
        );

        int msuSheetsCount = 0;

        for (int i = 0; i < workbook.getNumberOfSheets(); i++) {
            Sheet sheet = workbook.getSheetAt(i);

            String sheetName = normalize(sheet.getSheetName());

            if (equals(sheetName, GENERAL_SHEET)
                    || equals(sheetName, SPO_SHEET)
                    || equals(sheetName, HIGHLIGHT_SHEET)) {
                continue;
            }

            validateMsuSheet(sheet, generalSheet.getRow(1));

            msuSheetsCount++;
        }

        if (msuSheetsCount == 0) {
            throw new IllegalArgumentException(
                    "В книге не найдены листы МСУ."
            );
        }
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

        String firstHeader = cellText(header.getCell(0));

        if (!equals(firstHeader, SCHOOL_HEADER)) {
            throw new IllegalArgumentException(
                    "На листе «" + sheetName
                            + "» в первом столбце ожидается заголовок «Школа»."
            );
        }

        if (header.getLastCellNum() < 2) {
            throw new IllegalArgumentException(
                    "На листе «" + sheetName
                            + "» отсутствуют показатели."
            );
        }

        Set<String> uniqueHeaders = new HashSet<>();

        int metricCount = 0;

        for (int column = 1;
             column < header.getLastCellNum();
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

            metricCount++;
        }

        if (metricCount == 0) {
            throw new IllegalArgumentException(
                    "На листе «" + sheetName
                            + "» не найдено ни одного показателя."
            );
        }
    }


    private void validateMsuSheet(
            Sheet sheet,
            Row expectedHeaders
    ) {
        String sheetName = sheet.getSheetName();

        validateHeader(sheet, sheetName);

        if (sheet.getLastRowNum() < 2
                || sheet.getRow(2) == null) {
            throw new IllegalArgumentException(
                    "На листе МСУ «" + sheetName
                            + "» отсутствует строка агрегированной статистики."
            );
        }

        Row actualHeaders = sheet.getRow(1);

        if (actualHeaders.getLastCellNum() != expectedHeaders.getLastCellNum()) {
            throw new IllegalArgumentException(
                    "На листе МСУ «" + sheetName
                            + "» отличается количество столбцов от листа «Общее»."
            );
        }

        for (int column = 0;
             column < expectedHeaders.getLastCellNum();
             column++) {

            String expected = normalize(
                    cellText(expectedHeaders.getCell(column))
            );

            String actual = normalize(
                    cellText(actualHeaders.getCell(column))
            );

            if (!equals(expected, actual)) {
                throw new IllegalArgumentException(
                        "На листе МСУ «" + sheetName
                                + "» заголовок столбца "
                                + (column + 1)
                                + " не совпадает с листом «Общее». "
                                + "Ожидалось: «" + expected
                                + "», получено: «" + actual + "»."
                );
            }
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
