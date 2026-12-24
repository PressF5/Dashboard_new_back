package org.pressf5.dashboard.service;

import lombok.AllArgsConstructor;
import org.apache.poi.ss.usermodel.*;
import org.pressf5.dashboard.entity.*;
import org.pressf5.dashboard.repository.ImportBatchRepository;
import org.pressf5.dashboard.repository.PublicationMsuRepository;
import org.pressf5.dashboard.repository.PublicationMsuSourceCodeRepository;
import org.pressf5.dashboard.repository.PublicationMsuStatisticsRepository;
import org.pressf5.dashboard.repository.PublicationSnapshotRepository;
import org.pressf5.dashboard.status.ImportStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;

@Service
@AllArgsConstructor
public class PublicationImportService {

    private final ImportBatchRepository importBatchRepository;
    private final PublicationSnapshotRepository publicationSnapshotRepository;
    private final PublicationMsuStatisticsRepository publicationMsuStatisticsRepository;
    private final PublicationMsuRepository publicationMsuRepository;
    private final PublicationMsuSourceCodeRepository publicationMsuSourceCodeRepository;
    private final org.pressf5.dashboard.repository.AdminUserRepository adminUserRepository;

    @Transactional
    public Map<String, Object> importWorkbook(
            MultipartFile upload,
            LocalDate snapshotDate,
            String username
    ) {
        if (snapshotDate == null) {
            throw new IllegalArgumentException("Выберите дату статистики.");
        }

        if (upload == null || upload.isEmpty()) {
            throw new IllegalArgumentException("Выберите Excel-файл.");
        }

        String filename = Optional.ofNullable(upload.getOriginalFilename())
                .orElse("publications.xlsx");

        if (filename.length() > 255) {
            filename = filename.substring(filename.length() - 255);
        }

        String lower = filename.toLowerCase(Locale.ROOT);

        if (!lower.endsWith(".xlsx") && !lower.endsWith(".xls")) {
            throw new IllegalArgumentException("Поддерживаются файлы .xlsx и .xls.");
        }

        Path temp = null;

        try {
            temp = Files.createTempFile(
                    "publication-statistics-",
                    lower.endsWith(".xls") ? ".xls" : ".xlsx"
            );

            upload.transferTo(temp);

            try (
                    InputStream in = Files.newInputStream(temp);
                    Workbook workbook = WorkbookFactory.create(in)
            ) {
                Sheet sheet = workbook.getSheetAt(0);
                Row header = sheet.getRow(0);

                if (
                        header == null
                                || sheet.getLastRowNum() < 1
                                || !text(header.getCell(1))
                                .toLowerCase(Locale.ROOT)
                                .contains("округ")
                ) {
                    throw new IllegalArgumentException(
                            "Структура файла не соответствует шаблону статистики публикаций."
                    );
                }

                FormulaEvaluator evaluator = workbook
                        .getCreationHelper()
                        .createFormulaEvaluator();

                DataFormatter dataFormatter = new DataFormatter(Locale.ROOT);

                ImportBatch batch = new ImportBatch();
                org.pressf5.dashboard.entity.AdminUser uploader = adminUserRepository.findByUsernameIgnoreCase(username)
                        .orElseThrow(() -> new IllegalArgumentException("Администратор не найден."));
                batch.setUploadedBy(uploader);
                batch.setImportType(ImportType.PUBLICATIONS);
                batch.setSnapshotDate(snapshotDate);
                batch.setOriginalFilename(filename);
                batch.setStatus(ImportStatus.PROCESSING);
                batch.setMessage("Импорт публикаций");

                batch = importBatchRepository.save(batch);
                Long batchId = batch.getId();

                PublicationSnapshot snapshot = publicationSnapshotRepository
                        .findBySnapshotDate(snapshotDate)
                        .orElseGet(PublicationSnapshot::new);

                snapshot.setSnapshotDate(snapshotDate);
                snapshot.setSourceImport(batch);

                snapshot = publicationSnapshotRepository.save(snapshot);

                Long snapshotId = snapshot.getId();

                publicationMsuStatisticsRepository
                        .deleteAllBySnapshot_Id(snapshotId);

                int count = 0;

                List<PublicationMsuStatistics> statisticsList =
                        new ArrayList<>();

                for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                    Row row = sheet.getRow(i);

                    if (row == null) {
                        continue;
                    }

                    String name = normalizeName(text(row.getCell(1)));

                    if (name.isBlank() || name.equals("-")) {
                        continue;
                    }

                    // DataFormatter сохраняет формат отображения ячейки,
                    // в том числе ведущие нули в кодах.
                    String code = dataFormatter
                            .formatCellValue(row.getCell(0), evaluator)
                            .trim();

                    if (code.isBlank() || code.equals("-")) {
                        throw new IllegalArgumentException(
                                "Не указан код МСУ в строке Excel: " + (i + 1)
                        );
                    }

                    PublicationMsu publicationMsu =
                            resolvePublicationMsu(code, name);

                    PublicationMsuStatistics statistics =
                            new PublicationMsuStatistics();

                    statistics.setSnapshot(snapshot);
                    statistics.setMsu(publicationMsu);

                    statistics.setSocialPublications(number(row.getCell(2)));
                    statistics.setWebsitePublications(number(row.getCell(3)));
                    statistics.setParentChatPublications(number(row.getCell(4)));
                    statistics.setThematicVideos(number(row.getCell(5)));
                    statistics.setPublicationReach(number(row.getCell(6)));

                    Double organizationsPercent = decimal(
                            row.getCell(7),
                            evaluator
                    );

                    statistics.setOrganizationsPercent(
                            organizationsPercent == null
                                    ? null
                                    : BigDecimal.valueOf(organizationsPercent)
                    );

                    statisticsList.add(statistics);
                    count++;
                }

                if (count == 0) {
                    throw new IllegalArgumentException(
                            "В файле не найдены строки с данными по МСУ."
                    );
                }

                publicationMsuStatisticsRepository.saveAll(statisticsList);

                batch.setStatus(ImportStatus.SUCCESS);
                batch.setMessage("Импорт публикаций завершён");
                batch.setSchoolsRead(count);
                batch.setCreatedOrUpdatedMsu(count);

                importBatchRepository.save(batch);

                return Map.of(
                        "batchId", batchId,
                        "snapshotDate", snapshotDate.toString(),
                        "status", "SUCCESS",
                        "msuCount", count,
                        "message", "Статистика публикаций импортирована."
                );
            }
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException(
                    "Не удалось обработать файл публикаций: "
                            + (ex.getMessage() == null
                            ? "ошибка чтения"
                            : ex.getMessage()),
                    ex
            );
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (Exception ignored) {
                }
            }
        }
    }

    private PublicationMsu resolvePublicationMsu(
            String sourceCode,
            String name
    ) {
        Optional<PublicationMsuSourceCode> existingCode =
                publicationMsuSourceCodeRepository.findBySourceCode(sourceCode);

        if (existingCode.isPresent()) {
            PublicationMsu publicationMsu =
                    existingCode.get().getPublicationMsu();

            updateMsuNameIfNeeded(publicationMsu, name, sourceCode);

            return publicationMsu;
        }

        PublicationMsu publicationMsu = publicationMsuRepository
                .findByNormalizedName(name)
                .orElseGet(() -> {
                    PublicationMsu newMsu = new PublicationMsu();
                    newMsu.setName(name);
                    newMsu.setActive(true);

                    return publicationMsuRepository.save(newMsu);
                });

        PublicationMsuSourceCode mapping = new PublicationMsuSourceCode();
        mapping.setPublicationMsu(publicationMsu);
        mapping.setSourceCode(sourceCode);

        publicationMsuSourceCodeRepository.save(mapping);

        return publicationMsu;
    }

    private void updateMsuNameIfNeeded(
            PublicationMsu publicationMsu,
            String newName,
            String sourceCode
    ) {
        if (normalizeName(publicationMsu.getName())
                .equalsIgnoreCase(normalizeName(newName))) {
            return;
        }

        Optional<PublicationMsu> anotherMsu =
                publicationMsuRepository.findByNormalizedName(newName);

        if (
                anotherMsu.isPresent()
                        && !anotherMsu.get().getId().equals(publicationMsu.getId())
        ) {
            throw new IllegalArgumentException(
                    "Код МСУ " + sourceCode
                            + " уже связан с названием «"
                            + publicationMsu.getName()
                            + "», но в файле указано «"
                            + newName
                            + "». Новое название уже связано с другим МСУ."
            );
        }

        publicationMsu.setName(normalizeName(newName));
        publicationMsuRepository.save(publicationMsu);
    }

    private String normalizeName(String value) {
        if (value == null) {
            return "";
        }

        return value.trim().replaceAll("\\s+", " ");
    }

    private String text(Cell cell) {
        if (cell == null) {
            return "";
        }

        if (cell.getCellType() == CellType.STRING) {
            return Optional.ofNullable(cell.getStringCellValue())
                    .orElse("")
                    .trim();
        }

        if (cell.getCellType() == CellType.NUMERIC) {
            return String.valueOf((long) cell.getNumericCellValue());
        }

        return "";
    }

    private Long number(Cell cell) {
        String value = text(cell)
                .replace(" ", "")
                .replace(",", ".");

        if (
                value.isBlank()
                        || value.equals("-")
                        || value.equals("—")
        ) {
            return null;
        }

        try {
            return (long) Double.parseDouble(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private Double decimal(
            Cell cell,
            FormulaEvaluator evaluator
    ) {
        if (cell == null) {
            return null;
        }

        if (cell.getCellType() == CellType.NUMERIC) {
            return cell.getNumericCellValue();
        }

        if (cell.getCellType() == CellType.FORMULA) {
            CellValue evaluated = evaluator.evaluate(cell);

            if (evaluated == null) {
                return null;
            }

            return switch (evaluated.getCellType()) {
                case NUMERIC -> evaluated.getNumberValue();
                case STRING -> parseDecimal(evaluated.getStringValue());
                case BLANK, _NONE -> null;

                case ERROR -> throw new IllegalArgumentException(
                        "Ошибка формулы в ячейке "
                                + cell.getAddress().formatAsString()
                );

                default -> null;
            };
        }

        if (cell.getCellType() == CellType.STRING) {
            return parseDecimal(cell.getStringCellValue());
        }

        return null;
    }

    private Double parseDecimal(String value) {
        if (value == null) {
            return null;
        }

        String normalized = value
                .trim()
                .replace(" ", "")
                .replace(",", ".");

        if (
                normalized.isBlank()
                        || normalized.equals("-")
                        || normalized.equals("—")
        ) {
            return null;
        }

        try {
            return Double.parseDouble(normalized);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}