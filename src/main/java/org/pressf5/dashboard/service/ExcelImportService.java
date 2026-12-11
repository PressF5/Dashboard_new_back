package org.pressf5.dashboard.service;

import lombok.AllArgsConstructor;
import org.apache.poi.ss.usermodel.*;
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

    private final MsuRepository msuRepository;
    private final EducationalOrganizationRepository organizationRepository;
    private final DashboardMetricRepository dashboardMetricRepository;
    private final StatisticsSnapshotRepository statisticsSnapshotRepository;
    private final ImportBatchRepository importBatchRepository;
    private final SchoolStatisticsRepository schoolStatisticsRepository;
    private final MsuStatisticsRepository msuStatisticsRepository;
    private final RegionStatisticsRepository regionStatisticsRepository;
    private final SpoOrganizationRepository spoOrganizationRepository;
    private final SpoStatisticsRepository spoStatisticsRepository;

    @Transactional
    public Map<String, Object> importWorkbook(MultipartFile upload, LocalDate snapshotDate) {
        if (snapshotDate == null) {
            throw new IllegalArgumentException("Выберите дату статистики.");
        }

        if (upload == null || upload.isEmpty()) {
            throw new IllegalArgumentException("Выберите Excel-файл.");
        }

        String filename = Optional.ofNullable(upload.getOriginalFilename()).orElse("report.xlsx");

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
                Sheet generalSheet = workbook.getSheet(GENERAL_SHEET);
                Sheet spoSheet = workbook.getSheet(SPO_SHEET);

                validateGeneralSheet(generalSheet);
                validateSpoSheet(spoSheet);

                FormulaEvaluator evaluator = workbook
                        .getCreationHelper()
                        .createFormulaEvaluator();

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

                upsertDefinitions(schoolMetrics);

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

                Row spoTotalRow = findRowByFirstCell(
                        spoSheet,
                        SPO_TOTAL_NAME,
                        evaluator
                );

                if (spoTotalRow == null) {
                    throw new IllegalArgumentException(
                            "Не найдена строка «" + SPO_TOTAL_NAME
                                    + "» на листе «СПО»."
                    );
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
                StatisticsSnapshot snapshot = statisticsSnapshotRepository
                        .findBySnapshotDate(snapshotDate)
                        .orElseGet(StatisticsSnapshot::new);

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
                regionStatisticsRepository.save(
                        new RegionStatistics(snapshot, regionMetrics)
                );

                /*
                 * 8. Сохраняем итог СПО.
                 */
                List<SpoStatistics> spoStatisticsList = new ArrayList<>();

                SpoOrganization spoTotalOrganization =
                        ensureSpoOrganization(SPO_TOTAL_NAME);

                spoStatisticsList.add(
                        new SpoStatistics(
                                snapshot,
                                spoTotalOrganization,
                                readMetrics(spoTotalRow, spoMetrics, evaluator)
                        )
                );

                /*
                 * 9. Сохраняем отдельные организации СПО.
                 */
                int spoOrganizationCount = 0;

                for (
                        int rowIndex = 3;
                        rowIndex <= spoSheet.getLastRowNum();
                        rowIndex++
                ) {
                    Row row = spoSheet.getRow(rowIndex);

                    if (row == null) {
                        continue;
                    }

                    String organizationName = cellText(
                            row.getCell(0),
                            evaluator
                    ).trim();

                    if (
                            organizationName.isBlank()
                                    || organizationName.equalsIgnoreCase("Школа")
                                    || organizationName.equalsIgnoreCase(SPO_TOTAL_NAME)
                    ) {
                        continue;
                    }

                    Map<String, Object> values = readMetrics(
                            row,
                            spoMetrics,
                            evaluator
                    );

                    if (values.values().stream().allMatch(Objects::isNull)) {
                        continue;
                    }

                    SpoOrganization organization =
                            ensureSpoOrganization(organizationName);

                    spoStatisticsList.add(
                            new SpoStatistics(snapshot, organization, values)
                    );

                    spoOrganizationCount++;
                }

                /*
                 * 10. Обрабатываем листы МСУ.
                 */
                int schoolCount = 0;

                Set<String> msuNames = new LinkedHashSet<>();

                List<SchoolStatistics> schoolStatisticsList =
                        new ArrayList<>();

                List<MsuStatistics> msuStatisticsList =
                        new ArrayList<>();

                for (
                        int sheetIndex = 0;
                        sheetIndex < workbook.getNumberOfSheets();
                        sheetIndex++
                ) {
                    Sheet sheet = workbook.getSheetAt(sheetIndex);

                    String msuName = sheet.getSheetName().trim();

                    if (
                            msuName.equalsIgnoreCase(GENERAL_SHEET)
                                    || msuName.equalsIgnoreCase(SPO_SHEET)
                                    || msuName.equalsIgnoreCase(HIGHLIGHT_SHEET)
                                    || sheet.getLastRowNum() < 2
                    ) {
                        continue;
                    }

                    Msu msu = ensureMsu(msuName);
                    msuNames.add(msuName);

                    /*
                     * Строка 3 Excel — агрегат МСУ.
                     */
                    Row aggregate = sheet.getRow(2);

                    if (aggregate != null) {
                        msuStatisticsList.add(
                                new MsuStatistics(
                                        snapshot,
                                        msu,
                                        readMetrics(
                                                aggregate,
                                                schoolMetrics,
                                                evaluator
                                        )
                                )
                        );
                    }

                    /*
                     * Строки с 4-й Excel — отдельные школы.
                     */
                    for (
                            int rowIndex = 3;
                            rowIndex <= sheet.getLastRowNum();
                            rowIndex++
                    ) {
                        Row row = sheet.getRow(rowIndex);

                        if (row == null) {
                            continue;
                        }

                        String organizationName = cellText(
                                row.getCell(0),
                                evaluator
                        ).trim();

                        if (
                                organizationName.isBlank()
                                        || organizationName.equalsIgnoreCase("Школа")
                        ) {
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

                        EducationalOrganization organization =
                                ensureOrganization(msu, organizationName);

                        schoolStatisticsList.add(
                                new SchoolStatistics(
                                        snapshot,
                                        organization,
                                        values
                                )
                        );

                        schoolCount++;
                    }
                }

                if (msuNames.isEmpty()) {
                    throw new IllegalArgumentException(
                            "Не найдены листы МСУ в книге."
                    );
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
                    "Не удалось обработать Excel: "
                            + (
                            ex.getMessage() == null
                                    ? "ошибка чтения файла"
                                    : ex.getMessage()
                    ),
                    ex
            );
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

    private void validateGeneralSheet(Sheet sheet) {
        if (sheet == null) {
            throw new IllegalArgumentException(
                    "В книге отсутствует лист «Общее»."
            );
        }

        Row headers = sheet.getRow(1);

        if (headers == null || headers.getLastCellNum() < 2) {
            throw new IllegalArgumentException(
                    "Не найдена строка заголовков на листе «Общее»."
            );
        }
    }

    private void validateSpoSheet(Sheet sheet) {
        if (sheet == null) {
            throw new IllegalArgumentException(
                    "В книге отсутствует лист «СПО»."
            );
        }

        Row headers = sheet.getRow(1);

        if (headers == null || headers.getLastCellNum() < 2) {
            throw new IllegalArgumentException(
                    "Не найдена строка заголовков на листе «СПО»."
            );
        }
    }

    private void deletePreviousStatistics(Long snapshotId) {
        schoolStatisticsRepository.deleteAllBySnapshot_Id(snapshotId);
        msuStatisticsRepository.deleteAllBySnapshot_Id(snapshotId);
        regionStatisticsRepository.deleteBySnapshot_Id(snapshotId);
        spoStatisticsRepository.deleteAllBySnapshot_Id(snapshotId);

        /*
         * Выполняем DELETE до последующих INSERT.
         */
        schoolStatisticsRepository.flush();
        msuStatisticsRepository.flush();
        regionStatisticsRepository.flush();
        spoStatisticsRepository.flush();
    }

    private List<Metric> buildMetrics(
            Row headersRow,
            Sheet sheet,
            String keyPrefix
    ) {
        List<Metric> result = new ArrayList<>();

        Row groupsRow = sheet.getRow(0);

        String currentGroup = "Показатели";

        for (
                int column = 1;
                column < headersRow.getLastCellNum();
                column++
        ) {
            String label = cellText(
                    headersRow.getCell(column),
                    null
            ).trim();

            if (label.isBlank()) {
                continue;
            }

            String group = groupsRow == null
                    ? ""
                    : cellText(groupsRow.getCell(column), null).trim();

            /*
             * Учитываем объединённые ячейки заголовков.
             */
            if (group.isBlank() && groupsRow != null) {
                for (
                        org.apache.poi.ss.util.CellRangeAddress range
                        : sheet.getMergedRegions()
                ) {
                    if (
                            range.getFirstRow() <= 0
                                    && range.getLastRow() >= 0
                                    && range.getFirstColumn() <= column
                                    && range.getLastColumn() >= column
                    ) {
                        group = cellText(
                                groupsRow.getCell(range.getFirstColumn()),
                                null
                        ).trim();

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

            boolean percentage =
                    label.contains("%")
                            || label.toLowerCase(Locale.ROOT).contains("процент");

            result.add(
                    new Metric(
                            keyPrefix + column,
                            label,
                            column,
                            categoryKey,
                            currentGroup,
                            percentage ? "%" : null,
                            percentage
                    )
            );
        }

        return result;
    }

    private void upsertDefinitions(List<Metric> metrics) {
        List<DashboardMetric> definitions = metrics.stream()
                .map(metric -> new DashboardMetric(
                        metric.key(),
                        metric.label(),
                        metric.column(),
                        metric.category(),
                        metric.categoryLabel(),
                        metric.unit(),
                        metric.percentage()
                ))
                .toList();

        dashboardMetricRepository.saveAll(definitions);
    }

    private Map<String, Object> readMetrics(
            Row row,
            List<Metric> metrics,
            FormulaEvaluator evaluator
    ) {
        Map<String, Object> result = new LinkedHashMap<>();

        for (Metric metric : metrics) {
            Cell cell = row.getCell(
                    metric.column(),
                    Row.MissingCellPolicy.RETURN_BLANK_AS_NULL
            );

            Object value = value(cell, evaluator);

            String format = cell == null
                    ? ""
                    : cell.getCellStyle().getDataFormatString();

            if (
                    metric.percentage()
                            && value instanceof Number number
                            && format.contains("%")
                            && number.doubleValue() >= 0
                            && number.doubleValue() <= 1
            ) {
                value = number.doubleValue() * 100.0;
            }

            result.put(metric.key(), value);
        }

        return result;
    }

    private Row findRowByFirstCell(
            Sheet sheet,
            String expectedName,
            FormulaEvaluator evaluator
    ) {
        for (
                int rowIndex = 0;
                rowIndex <= sheet.getLastRowNum();
                rowIndex++
        ) {
            Row row = sheet.getRow(rowIndex);

            if (row == null) {
                continue;
            }

            String actualName = cellText(
                    row.getCell(0),
                    evaluator
            ).trim();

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
            CellValue evaluated = evaluator.evaluate(cell);

            if (evaluated == null) {
                return null;
            }

            return switch (evaluated.getCellType()) {
                case NUMERIC -> evaluated.getNumberValue();
                case STRING -> clean(evaluated.getStringValue());
                case BOOLEAN -> evaluated.getBooleanValue();
                default -> null;
            };
        }

        return switch (type) {
            case NUMERIC -> cell.getNumericCellValue();
            case STRING -> clean(cell.getStringCellValue());
            case BOOLEAN -> cell.getBooleanCellValue();
            default -> null;
        };
    }

    private String cellText(
            Cell cell,
            FormulaEvaluator evaluator
    ) {
        Object value = value(cell, evaluator);

        return value == null
                ? ""
                : String.valueOf(value);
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
        return msuRepository.findByName(name)
                .orElseGet(() -> {
                    Msu msu = new Msu();
                    msu.setName(name);

                    return msuRepository.save(msu);
                });
    }

    private EducationalOrganization ensureOrganization(
            Msu msu,
            String name
    ) {
        return organizationRepository
                .findByMsu_IdAndName(msu.getId(), name)
                .orElseGet(() -> {
                    EducationalOrganization organization =
                            new EducationalOrganization();

                    organization.setMsu(msu);
                    organization.setName(name);

                    return organizationRepository.save(organization);
                });
    }

    private SpoOrganization ensureSpoOrganization(String name) {
        String normalizedName = name.trim();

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
