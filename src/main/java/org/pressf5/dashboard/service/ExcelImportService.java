package org.pressf5.dashboard.service;

import lombok.AllArgsConstructor;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.pressf5.dashboard.entity.*;
import org.pressf5.dashboard.repository.*;
import org.pressf5.dashboard.status.ImportStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;

@Service
@AllArgsConstructor
public class ExcelImportService {

    private static final String GENERAL_SHEET = "Общее";
    private static final String SPO_SHEET = "СПО";
    private static final String HIGHLIGHT_SHEET = "Подсветка";

    private static final String REGION_TOTAL_NAME = "Итого по ДНР (Школы)";
    private static final String SPO_TOTAL_NAME = "Итого по ДНР (СПО)";

    private static final int IMPORT_LOCK_NAMESPACE = 1234567;

    private final MsuRepository msuRepository;
    private final EducationalOrganizationRepository organizationRepository;
    private final StatisticsSnapshotRepository statisticsSnapshotRepository;
    private final ImportBatchRepository importBatchRepository;
    private final SchoolStatisticsRepository schoolStatisticsRepository;
    private final MsuStatisticsRepository msuStatisticsRepository;
    private final RegionStatisticsRepository regionStatisticsRepository;
    private final SpoOrganizationRepository spoOrganizationRepository;
    private final SpoStatisticsRepository spoStatisticsRepository;
    private final ImportLockRepository importLockRepository;
    private final SnapshotMetricDefinitionRepository snapshotMetricDefinitionRepository;
    private final ExcelWorkbookValidator workbookValidator;

    @Transactional
    public Map<String, Object> importWorkbook(MultipartFile upload, LocalDate snapshotDate) {
        if (snapshotDate == null) {
            throw new IllegalArgumentException("Выберите дату статистики.");
        }

        if (upload == null || upload.isEmpty()) {
            throw new IllegalArgumentException("Выберите Excel-файл.");
        }

        String filename = Optional.ofNullable(upload.getOriginalFilename()).orElse("report.xlsx");
        if (filename.length() > 255) {
            filename = filename.substring(filename.length() - 255);
        }

        String lower = filename.toLowerCase(Locale.ROOT);

        if (!lower.endsWith(".xlsx") && !lower.endsWith(".xls")) {
            throw new IllegalArgumentException("Поддерживаются файлы .xlsx и .xls.");
        }

        Path temp = null;

        try {
            temp = Files.createTempFile("school-dashboard-", lower.endsWith(".xls") ? ".xls" : ".xlsx"
            );

            upload.transferTo(temp);

            try (
                    InputStream in = Files.newInputStream(temp);
                    Workbook workbook = WorkbookFactory.create(in)
            ) {
                workbookValidator.validate(workbook);

                Sheet generalSheet = workbook.getSheet(GENERAL_SHEET);
                Sheet spoSheet = workbook.getSheet(SPO_SHEET);

                FormulaEvaluator evaluator = workbook
                        .getCreationHelper()
                        .createFormulaEvaluator();

                lockSnapshotDate(snapshotDate);

                /*
                 * 1. Показатели школьного свода.
                 */
                Row generalHeaders = generalSheet.getRow(1);

                List<Metric> schoolMetrics = buildMetrics(
                        generalHeaders,
                        generalSheet,
                        "metric_"
                );

                if (schoolMetrics.isEmpty()) {
                    throw new IllegalArgumentException("На листе «Общее» не найдены показатели.");
                }

                /*
                 * 2. Региональный итог по школам.
                 */
                Row regionTotalRow = findRowByFirstCell(generalSheet, REGION_TOTAL_NAME, evaluator);

                if (regionTotalRow == null) {
                    throw new IllegalArgumentException("Не найдена строка «" + REGION_TOTAL_NAME + "» на листе «Общее».");
                }

                Map<String, Object> regionMetrics = readMetrics(regionTotalRow, schoolMetrics, evaluator);

                /*
                 * 3. Показатели СПО.
                 */
                List<Metric> spoMetrics = buildMetrics(spoSheet.getRow(1), spoSheet, "spo_metric_");

                if (spoMetrics.isEmpty()) {
                    throw new IllegalArgumentException("На листе «СПО» не найдены показатели.");
                }

                Row spoTotalRow = findRowByFirstCell(spoSheet, SPO_TOTAL_NAME, evaluator);

                if (spoTotalRow == null) {
                    throw new IllegalArgumentException("Не найдена строка «" + SPO_TOTAL_NAME + "» на листе «СПО».");
                }

                /*
                 * 4. Создаём запись импорта.
                 */
                ImportBatch batch = new ImportBatch();
                batch.setSnapshotDate(snapshotDate);
                batch.setOriginalFilename(filename);
                batch.setStatus(ImportStatus.PROCESSING);
                batch.setMessage("Обработка файла");

                batch = importBatchRepository.save(batch);

                /*
                 * 5. Создаём или обновляем снимок статистики.
                 */
                StatisticsSnapshot snapshot = statisticsSnapshotRepository.findBySnapshotDate(snapshotDate).orElseGet(StatisticsSnapshot::new);

                snapshot.setSnapshotDate(snapshotDate);
                snapshot.setSourceImport(batch);

                snapshot = statisticsSnapshotRepository.save(snapshot);

                /*
                 * 6. Удаляем статистические данные предыдущего импорта
                 * за эту дату. Справочники не затрагиваем.
                 */
                deletePreviousStatistics(snapshot.getId());

                /*
                 * 7. Сохраняем региональный итог школ.
                 */
                saveMetricDefinitions(snapshot, schoolMetrics);
                saveMetricDefinitions(snapshot, spoMetrics);
                regionStatisticsRepository.save(new RegionStatistics(snapshot, regionMetrics));

                /*
                 * 8. Сохраняем итог СПО.
                 */
                List<SpoStatistics> spoStatisticsList = new ArrayList<>();

                SpoOrganization spoTotalOrganization = ensureSpoOrganization(SPO_TOTAL_NAME);

                spoStatisticsList.add(
                        new SpoStatistics(snapshot, spoTotalOrganization, readMetrics(spoTotalRow, spoMetrics, evaluator)));

                /*
                 * 9. Сохраняем отдельные организации СПО.
                 */

                int spoOrganizationCount = 0;
                Set<String> importedSpoNames = new HashSet<>();

                for (int rowIndex = 3; rowIndex <= spoSheet.getLastRowNum(); rowIndex++) {
                    Row row = spoSheet.getRow(rowIndex);

                    if (row == null) {
                        continue;
                    }

                    String organizationName = normalizeOrganizationName(
                            cellText(row.getCell(0), evaluator)
                    );

                    if (organizationName.isBlank()
                            || organizationName.equalsIgnoreCase("Школа")
                            || organizationName.equalsIgnoreCase(SPO_TOTAL_NAME)) {
                        continue;
                    }

                    if (!importedSpoNames.add(organizationKey(organizationName))) {
                        throw new IllegalArgumentException(
                                "Лист «СПО»: организация «"
                                        + organizationName
                                        + "» повторяется в строке "
                                        + (rowIndex + 1)
                                        + "."
                        );
                    }

                    Map<String, Object> values = readMetrics(
                            row,
                            spoMetrics,
                            evaluator
                    );

                    SpoOrganization organization = ensureSpoOrganization(
                            organizationName
                    );

                    spoStatisticsList.add(
                            new SpoStatistics(snapshot, organization, values)
                    );

                    spoOrganizationCount++;
                }

                if (spoOrganizationCount == 0) {
                    throw new IllegalArgumentException(
                            "На листе «СПО» не найдены данные организаций."
                    );
                }

                /*
                 * 10. Обрабатываем листы МСУ.
                 */
                int schoolCount = 0;

                Set<String> msuNames = new LinkedHashSet<>();
                Set<String> importedMsuNames = new HashSet<>();

                List<SchoolStatistics> schoolStatisticsList = new ArrayList<>();
                List<MsuStatistics> msuStatisticsList = new ArrayList<>();

                for (int sheetIndex = 0;
                     sheetIndex < workbook.getNumberOfSheets();
                     sheetIndex++) {

                    Sheet sheet = workbook.getSheetAt(sheetIndex);

                    String msuName = normalizeOrganizationName(
                            sheet.getSheetName()
                    );

                    if (msuName.equalsIgnoreCase(GENERAL_SHEET)
                            || msuName.equalsIgnoreCase(SPO_SHEET)
                            || msuName.equalsIgnoreCase(HIGHLIGHT_SHEET)) {
                        continue;
                    }

                    // Не обрабатываем вспомогательные листы как МСУ.
                    if (!workbookValidator.isMsuSheet(sheet)) {
                        continue;
                    }

                    if (!importedMsuNames.add(organizationKey(msuName))) {
                        throw new IllegalArgumentException(
                                "Лист МСУ «" + msuName + "» повторяется."
                        );
                    }

                    Msu msu = ensureMsu(msuName);
                    msuNames.add(msu.getName());

                    /*
                     * Строка 3 Excel — агрегат МСУ.
                     */
                    Row aggregate = sheet.getRow(2);

                    if (aggregate != null) {
                        msuStatisticsList.add(
                                new MsuStatistics(
                                        snapshot,
                                        msu,
                                        readMetrics(aggregate, schoolMetrics, evaluator)
                                )
                        );
                    }

                    /*
                     * Строки с 4-й Excel — отдельные школы.
                     */
                    Set<String> importedSchoolNames = new HashSet<>();

                    for (int rowIndex = 3;
                         rowIndex <= sheet.getLastRowNum();
                         rowIndex++) {

                        Row row = sheet.getRow(rowIndex);

                        if (row == null) {
                            continue;
                        }

                        String organizationName = normalizeOrganizationName(
                                cellText(row.getCell(0), evaluator)
                        );

                        if (organizationName.isBlank()
                                || organizationName.equalsIgnoreCase("Школа")) {
                            continue;
                        }

                        Map<String, Object> values = readMetrics(
                                row,
                                schoolMetrics,
                                evaluator
                        );

                        if (values.values().stream().allMatch(Objects::isNull)) {
                            continue;
                        }

                        if (!importedSchoolNames.add(organizationKey(organizationName))) {
                            throw new IllegalArgumentException(
                                    "Лист МСУ «"
                                            + msuName
                                            + "»: школа «"
                                            + organizationName
                                            + "» повторяется в строке "
                                            + (rowIndex + 1)
                                            + "."
                            );
                        }

                        EducationalOrganization organization = ensureOrganization(
                                msu,
                                organizationName
                        );

                        schoolStatisticsList.add(
                                new SchoolStatistics(snapshot, organization, values)
                        );

                        schoolCount++;
                    }
                }

                if (msuNames.isEmpty()) {
                    throw new IllegalArgumentException(
                            "Не найдены листы МСУ в книге."
                    );
                }

                if (schoolCount == 0) {
                    throw new IllegalArgumentException(
                            "В книге не найдены данные ни по одной школе."
                    );
                }

                if (msuNames.isEmpty()) {
                    throw new IllegalArgumentException(
                            "Не найдены листы МСУ в книге."
                    );
                }

                if (schoolCount == 0) {
                    throw new IllegalArgumentException(
                            "В книге не найдены данные ни по одной школе."
                    );
                }

                if (spoOrganizationCount == 0) {
                    throw new IllegalArgumentException(
                            "На листе «СПО» не найдены данные организаций."
                    );
                }

                if (msuNames.isEmpty()) {
                    throw new IllegalArgumentException("Не найдены листы МСУ в книге.");
                }

                /*
                 * 11. Сохраняем подготовленные записи.
                 */
                msuStatisticsRepository.saveAll(msuStatisticsList);
                schoolStatisticsRepository.saveAll(schoolStatisticsList);
                spoStatisticsRepository.saveAll(spoStatisticsList);

                /*
                 * 12. Завершаем импорт.
                 */
                batch.setStatus(ImportStatus.SUCCESS);
                batch.setMessage("Импорт завершён");
                batch.setSchoolsRead(schoolCount);
                batch.setCreatedOrUpdatedMsu(msuNames.size());
                batch.setSpoOrganizationsRead(spoOrganizationCount);

                importBatchRepository.save(batch);

                Map<String, Object> result = new LinkedHashMap<>();

                result.put("batchId", batch.getId());
                result.put("snapshotDate", snapshotDate.toString());
                result.put("status", "SUCCESS");
                result.put("schoolsRead", schoolCount);
                result.put("msuCount", msuNames.size());
                result.put("spoOrganizationsRead", spoOrganizationCount);
                result.put("message", "Импорт завершён");

                return result;
            }
        } catch (Exception ex) {
            if (ex instanceof IllegalArgumentException iae) {
                throw iae;
            }

            throw new IllegalArgumentException(
                    "Не удалось обработать Excel: " + (
                            ex.getMessage() == null ? "ошибка чтения файла" : ex.getMessage()), ex);
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (Exception ignored) {
                    // Временный файл не должен влиять на результат импорта.
                }
            }
        }
    }

    private String normalizeOrganizationName(String name) {
        if (name == null) {
            return "";
        }

        return name
                .replace('\u00A0', ' ')
                .replaceAll("\\s+", " ")
                .trim();
    }

    private String organizationKey(String name) {
        return normalizeOrganizationName(name)
                .toLowerCase(Locale.ROOT);
    }

    private void saveMetricDefinitions(StatisticsSnapshot snapshot, List<Metric> metrics) {
        List<SnapshotMetricDefinition> definitions = metrics.stream()
                .map(metric -> {
                    SnapshotMetricDefinition definition = new SnapshotMetricDefinition();

                    definition.setSnapshot(snapshot);
                    definition.setMetricKey(metric.key());
                    definition.setLabel(metric.label());
                    definition.setMetricOrder(metric.column());
                    definition.setCategoryKey(metric.category());
                    definition.setCategoryLabel(metric.categoryLabel());
                    definition.setUnit(metric.unit());
                    definition.setPercentage(metric.percentage());

                    return definition;
                })
                .toList();

        snapshotMetricDefinitionRepository.saveAll(definitions);
    }

    private void lockSnapshotDate(LocalDate snapshotDate) {
        int snapshotDay = Math.toIntExact(snapshotDate.toEpochDay());

        importLockRepository.lockSnapshotDate(IMPORT_LOCK_NAMESPACE, snapshotDay);
    }

    private void deletePreviousStatistics(Long snapshotId) {
        /*
         * Удаляем школьную статистику.
         */
        schoolStatisticsRepository.deleteAllBySnapshot_Id(snapshotId);

        /*
         * Удаляем агрегаты МСУ.
         */
        msuStatisticsRepository.deleteAllBySnapshot_Id(snapshotId);

        /*
         * Удаляем региональную статистику.
         */
        regionStatisticsRepository.deleteBySnapshot_Id(snapshotId);

        /*
         * Удаляем статистику СПО.
         */
        spoStatisticsRepository.deleteAllBySnapshot_Id(snapshotId);

        /*
         * Удаляем определения метрик предыдущего импорта.
         */
        snapshotMetricDefinitionRepository.deleteAllBySnapshot_Id(snapshotId);

        /*
         * Принудительно выполняем DELETE до последующих INSERT.
         *
         * Это важно при повторной загрузке того же снимка,
         * поскольку на snapshot_id + metric_key действует UNIQUE.
         */
        schoolStatisticsRepository.flush();
        msuStatisticsRepository.flush();
        regionStatisticsRepository.flush();
        spoStatisticsRepository.flush();
        snapshotMetricDefinitionRepository.flush();
    }

    private List<Metric> buildMetrics(Row headersRow, Sheet sheet, String keyPrefix) {
        List<Metric> result = new ArrayList<>();

        Row groupsRow = sheet.getRow(0);

        String currentGroup = "Показатели";

        for (int column = 1; column < headersRow.getLastCellNum(); column++) {
            String label = cellText(headersRow.getCell(column), null).trim();

            if (label.isBlank()) {
                continue;
            }

            String group = groupsRow == null ? "" : cellText(groupsRow.getCell(column), null).trim();

            /*
             * Учитываем объединённые ячейки заголовков.
             */
            if (group.isBlank() && groupsRow != null) {
                for (CellRangeAddress range : sheet.getMergedRegions()) {
                    if (range.getFirstRow() <= 0
                                    && range.getLastRow() >= 0
                                    && range.getFirstColumn() <= column
                                    && range.getLastColumn() >= column) {
                        group = cellText(groupsRow.getCell(range.getFirstColumn()), null).trim();

                        break;
                    }
                }
            }

            if (!group.isBlank()) {
                currentGroup = group;
            }

            String categoryKey = "group_"
                    + currentGroup
                    .toLowerCase(Locale.ROOT)
                    .replaceAll("[^\\p{L}\\p{N}]+", "_")
                    .replaceAll("^_+|_+$", "");

            boolean percentage = label.contains("%") || label.toLowerCase(Locale.ROOT).contains("процент");

            result.add(new Metric(keyPrefix + column, label, column, categoryKey, currentGroup, percentage ? "%" : null, percentage));
        }

        return result;
    }

    private Map<String, Object> readMetrics(Row row, List<Metric> metrics, FormulaEvaluator evaluator) {
        Map<String, Object> result = new LinkedHashMap<>();

        for (Metric metric : metrics) {
            Cell cell = row.getCell(metric.column(), Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);

            Object value = value(cell, evaluator);

            String format = cell == null ? "" : cell.getCellStyle().getDataFormatString();
            if (metric.percentage()
                    && value instanceof Number number
                    && format.contains("%")) {

                double numericValue = number.doubleValue();

                /*
                 * Excel хранит обычные процентные доли как 0..1.
                 * Значения, уже выраженные в процентных пунктах,
                 * например 35.1365, повторно не умножаем.
                 */
                if (numericValue >= 0.0 && numericValue <= 1.0) {
                    value = numericValue * 100.0;
                }
            }

            result.put(metric.key(), value);
        }

        return result;
    }

    private Row findRowByFirstCell(Sheet sheet, String expectedName, FormulaEvaluator evaluator) {
        for (int rowIndex = 0; rowIndex <= sheet.getLastRowNum(); rowIndex++) {
            Row row = sheet.getRow(rowIndex);

            if (row == null) {
                continue;
            }

            String actualName = cellText(row.getCell(0), evaluator).trim();

            if (actualName.equalsIgnoreCase(expectedName)) {
                return row;
            }
        }

        return null;
    }


    private Object value(Cell cell, FormulaEvaluator evaluator) {
        if (cell == null) {
            return null;
        }

        CellType type = cell.getCellType();

        if (type == CellType.FORMULA) {
            CellValue evaluated;

            try {
                evaluated = evaluator.evaluate(cell);
            } catch (RuntimeException ex) {
                throw formulaError(cell, ex);
            }

            if (evaluated == null) {
                return null;
            }

            return switch (evaluated.getCellType()) {
                case NUMERIC -> evaluated.getNumberValue();

                case STRING -> clean(
                        evaluated.getStringValue()
                );

                case BOOLEAN -> evaluated.getBooleanValue();

                case BLANK, _NONE -> null;

                case ERROR -> throw formulaError(
                        cell,
                        FormulaError.forInt(
                                evaluated.getErrorValue()
                        ).getString()
                );

                default -> null;
            };
        }

        if (type == CellType.ERROR) {
            throw formulaError(
                    cell,
                    FormulaError.forInt(
                            cell.getErrorCellValue()
                    ).getString()
            );
        }

        return switch (type) {
            case NUMERIC -> cell.getNumericCellValue();

            case STRING -> clean(
                    cell.getStringCellValue()
            );

            case BOOLEAN -> cell.getBooleanCellValue();

            case BLANK, _NONE -> null;

            default -> null;
        };
    }

    private IllegalArgumentException formulaError(
            Cell cell,
            Object error
    ) {
        String sheetName = cell.getSheet().getSheetName();
        String address = cell.getAddress().formatAsString();

        return new IllegalArgumentException(
                "Ошибка значения Excel: лист «"
                        + sheetName
                        + "», ячейка "
                        + address
                        + ". Ошибка: "
                        + error
        );
    }

    private IllegalArgumentException formulaError(
            Cell cell,
            RuntimeException cause
    ) {
        String sheetName = cell.getSheet().getSheetName();
        String address = cell.getAddress().formatAsString();

        return new IllegalArgumentException(
                "Не удалось вычислить формулу Excel: лист «"
                        + sheetName
                        + "», ячейка "
                        + address
                        + ".",
                cause
        );
    }

    private String cellText(Cell cell, FormulaEvaluator evaluator) {
        Object value = value(cell, evaluator);
        return value == null ? "" : String.valueOf(value);
    }

    private String clean(String value) {
        if (value == null) {
            return null;
        }

        String result = value.trim();

        return result.isEmpty()
                || result.equals("-")
                || result.equals("—")
                ? null
                : result;
    }

    private Msu ensureMsu(String name) {
        String normalizedName = normalizeOrganizationName(name);

        if (normalizedName.isBlank()) {
            throw new IllegalArgumentException("Обнаружено пустое название МСУ.");
        }

        return msuRepository.findByNameIgnoreCase(normalizedName)
                .orElseGet(() -> {
                    Msu msu = new Msu();
                    msu.setName(normalizedName);

                    return msuRepository.save(msu);
                });
    }

    private EducationalOrganization ensureOrganization(Msu msu, String name) {
        String normalizedName = normalizeOrganizationName(name);

        if (normalizedName.isBlank()) {
            throw new IllegalArgumentException("Обнаружено пустое название образовательной организации.");
        }

        return organizationRepository
                .findByMsu_IdAndNameIgnoreCase(
                        msu.getId(),
                        normalizedName
                )
                .orElseGet(() -> {
                    EducationalOrganization organization = new EducationalOrganization();

                    organization.setMsu(msu);
                    organization.setName(normalizedName);

                    return organizationRepository.save(organization);
                });
    }

    private SpoOrganization ensureSpoOrganization(String name) {
        String normalizedName = normalizeOrganizationName(name);

        if (normalizedName.isBlank()) {
            throw new IllegalArgumentException("Обнаружено пустое название организации СПО.");
        }

        return spoOrganizationRepository
                .findByNameIgnoreCase(normalizedName)
                .orElseGet(() -> {
                    SpoOrganization organization = new SpoOrganization();

                    organization.setName(normalizedName);

                    return spoOrganizationRepository.save(organization);
                });
    }

    private record Metric(
            String key,
            String label,
            int column,
            String category,
            String categoryLabel,
            String unit,
            boolean percentage
    ) {
    }
}
