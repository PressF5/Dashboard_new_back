package org.pressf5.dashboard.service;

import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.*;
import org.pressf5.dashboard.entity.AdminUser;
import org.pressf5.dashboard.entity.DistanceLearningMetric;
import org.pressf5.dashboard.entity.DistanceLearningSnapshot;
import org.pressf5.dashboard.repository.AdminUserRepository;
import org.pressf5.dashboard.repository.DistanceLearningMetricRepository;
import org.pressf5.dashboard.repository.DistanceLearningSnapshotRepository;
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
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DistanceLearningStatisticsService {
    private static final String ORGANIZATIONAL = "ORGANIZATIONAL";
    private static final String METHODICAL = "METHODICAL";

    private final DistanceLearningSnapshotRepository snapshotRepository;
    private final DistanceLearningMetricRepository metricRepository;
    private final AdminUserRepository adminUserRepository;

    public List<Map<String, Object>> getDates(String username) {
        List<DistanceLearningSnapshot> snapshots = username == null || username.isBlank()
            ? snapshotRepository.findAllByOrderBySnapshotDateDesc()
            : snapshotRepository.findAllByUploadedBy_IdOrderBySnapshotDateDesc(findAdmin(username).getId());

        return snapshots.stream().map(DistanceLearningSnapshot::getSnapshotDate).distinct()
            .map(date -> Map.<String, Object>of("date", date.toString())).toList();
    }

    public List<Map<String, Object>> getUploads(String username) {
        AdminUser uploader = findAdmin(username);
        return snapshotRepository.findAllByUploadedBy_IdOrderBySnapshotDateDesc(uploader.getId()).stream()
            .map(snapshot -> {
                List<DistanceLearningMetric> metrics = metricRepository.findAllBySnapshot_IdOrderByDisplayOrderAsc(snapshot.getId());
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("snapshotDate", snapshot.getSnapshotDate().toString());
                row.put("fileName", snapshot.getOriginalFilename());
                row.put("uploadedAt", snapshot.getUploadedAt().toString());
                row.put("metricCount", metrics.size());
                return row;
            }).toList();
    }

    public Map<String, Object> getStatistics(LocalDate requestedDate, String username) {
        DistanceLearningSnapshot snapshot;
        if (username == null || username.isBlank()) {
            snapshot = requestedDate == null
                ? snapshotRepository.findAllByOrderBySnapshotDateDesc().stream().findFirst().orElse(null)
                : snapshotRepository.findTopBySnapshotDateOrderByUploadedAtDesc(requestedDate).orElse(null);
        } else {
            Long adminId = findAdmin(username).getId();
            snapshot = requestedDate == null
                ? snapshotRepository.findTopByUploadedBy_IdOrderBySnapshotDateDesc(adminId).orElse(null)
                : snapshotRepository.findByUploadedBy_IdAndSnapshotDate(adminId, requestedDate).orElse(null);
        }

        if (snapshot == null) {
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("date", requestedDate == null ? "" : requestedDate.toString());
            empty.put("sections", List.of());
            empty.put("message", "Нет загруженной статистики дистанционного обучения.");
            return empty;
        }

        List<DistanceLearningMetric> metrics = metricRepository.findAllBySnapshot_IdOrderByDisplayOrderAsc(snapshot.getId());
        Map<String, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
        grouped.put(ORGANIZATIONAL, new ArrayList<>());
        grouped.put(METHODICAL, new ArrayList<>());
        for (DistanceLearningMetric metric : metrics) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", metric.getMetricKey());
            item.put("parentKey", metric.getParentKey());
            item.put("label", metric.getLabel());
            item.put("note", metric.getNote());
            item.put("value", metric.getValue());
            item.put("order", metric.getDisplayOrder());
            grouped.computeIfAbsent(metric.getSectionCode(), ignored -> new ArrayList<>()).add(item);
        }

        List<Map<String, Object>> sections = new ArrayList<>();
        sections.add(section(ORGANIZATIONAL, "Организационный контур", grouped.get(ORGANIZATIONAL)));
        sections.add(section(METHODICAL, "Методический контур", grouped.get(METHODICAL)));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("date", snapshot.getSnapshotDate().toString());
        result.put("fileName", snapshot.getOriginalFilename());
        result.put("uploadedAt", snapshot.getUploadedAt().toString());
        result.put("sections", sections);
        return result;
    }

    @Transactional
    public Map<String, Object> importWorkbook(MultipartFile upload, LocalDate snapshotDate, String username) {
        if (snapshotDate == null) throw new IllegalArgumentException("Выберите дату статистики.");
        if (upload == null || upload.isEmpty()) throw new IllegalArgumentException("Выберите Excel-файл.");
        AdminUser uploader = findAdmin(username);
        String filename = Optional.ofNullable(upload.getOriginalFilename()).orElse("distance-learning.xlsx");
        if (filename.length() > 255) filename = filename.substring(filename.length() - 255);
        String lower = filename.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".xlsx") && !lower.endsWith(".xls")) {
            throw new IllegalArgumentException("Поддерживаются файлы .xlsx и .xls.");
        }

        Path temp = null;
        try {
            temp = Files.createTempFile("distance-learning-", lower.endsWith(".xls") ? ".xls" : ".xlsx");
            upload.transferTo(temp);
            List<ParsedMetric> parsed;
            try (InputStream input = Files.newInputStream(temp); Workbook workbook = WorkbookFactory.create(input)) {
                if (workbook.getNumberOfSheets() == 0) throw new IllegalArgumentException("В Excel-файле нет листов.");
                Sheet sheet = workbook.getSheet("Показатели");
                if (sheet == null) sheet = workbook.getSheetAt(0);

                DataFormatter formatter = new DataFormatter(Locale.forLanguageTag("ru-RU"));
                FormulaEvaluator evaluator = workbook.getCreationHelper().createFormulaEvaluator();
                parsed = parseSheet(sheet, formatter, evaluator);
            }

            if (parsed.isEmpty()) throw new IllegalArgumentException("На листе «Показатели» не найдены показатели с числовыми значениями.");

            DistanceLearningSnapshot snapshot = snapshotRepository
                .findByUploadedBy_IdAndSnapshotDate(uploader.getId(), snapshotDate)
                .orElseGet(DistanceLearningSnapshot::new);
            snapshot.setSnapshotDate(snapshotDate);
            snapshot.setUploadedBy(uploader);
            snapshot.setOriginalFilename(filename);
            snapshot = snapshotRepository.save(snapshot);

            metricRepository.deleteAllBySnapshotId(snapshot.getId());
            List<DistanceLearningMetric> entities = new ArrayList<>();
            for (ParsedMetric row : parsed) {
                DistanceLearningMetric metric = new DistanceLearningMetric();
                metric.setSnapshot(snapshot);
                metric.setMetricKey(row.key());
                metric.setSectionCode(row.sectionCode());
                metric.setParentKey(row.parentKey());
                metric.setLabel(row.label());
                metric.setNote(row.note());
                metric.setValue(row.value());
                metric.setDisplayOrder(row.order());
                entities.add(metric);
            }
            metricRepository.saveAll(entities);

            return Map.of(
                "snapshotDate", snapshotDate.toString(),
                "fileName", filename,
                "metricCount", entities.size(),
                "message", "Статистика дистанционного обучения успешно загружена."
            );
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Не удалось обработать Excel-файл: " +
                (ex.getMessage() == null ? "ошибка чтения" : ex.getMessage()), ex);
        } finally {
            if (temp != null) {
                try { Files.deleteIfExists(temp); } catch (Exception ignored) { }
            }
        }
    }

    private List<ParsedMetric> parseSheet(Sheet sheet, DataFormatter formatter, FormulaEvaluator evaluator) {
        List<ParsedMetric> result = new ArrayList<>();
        String section = null;
        String activeParent = null;
        int order = 0;

        for (int rowIndex = 0; rowIndex <= sheet.getLastRowNum(); rowIndex++) {
            Row row = sheet.getRow(rowIndex);
            if (row == null) continue;
            String rawLabel = formatter.formatCellValue(row.getCell(0), evaluator);
            String label = normalize(rawLabel);
            String rawValue = normalize(formatter.formatCellValue(row.getCell(1), evaluator));
            String note = normalize(formatter.formatCellValue(row.getCell(2), evaluator));
            if (label.isBlank()) continue;

            String normalizedLabel = label.toLowerCase(Locale.ROOT);
            if (normalizedLabel.equals("организационный контур")) {
                section = ORGANIZATIONAL;
                activeParent = null;
                continue;
            }
            if (normalizedLabel.equals("методический контур")) {
                section = METHODICAL;
                activeParent = null;
                continue;
            }
            if (normalizedLabel.equals("количество") || normalizedLabel.startsWith("организационный контур")) continue;
            if (section == null) continue;

            BigDecimal value = parseValue(rawValue, rowIndex + 1, label);
            if (value == null && !label.endsWith(":")) continue;

            String key = "row_" + (rowIndex + 1);
            boolean indented = !rawLabel.isEmpty() && Character.isWhitespace(rawLabel.charAt(0));
            String parentKey = indented ? activeParent : null;

            result.add(new ParsedMetric(key, section, parentKey, label, value, note.isBlank() ? null : note, order++));

            if (label.endsWith(":") || normalizedLabel.contains("в том числе:")) {
                activeParent = key;
            } else if (!indented) {
                activeParent = null;
            }
        }
        return result;
    }

    private BigDecimal parseValue(String rawValue, int rowNumber, String label) {
        if (rawValue == null || rawValue.isBlank()) return null;
        String normalized = rawValue.replace("\u00a0", "").replace(" ", "").replace(",", ".");
        try {
            BigDecimal value = new BigDecimal(normalized);
            if (value.signum() < 0) throw new NumberFormatException();
            return value;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Некорректное значение в строке " + rowNumber + " («" + label + "»).");
        }
    }

    private Map<String, Object> section(String code, String title, List<Map<String, Object>> metrics) {
        Map<String, Object> section = new LinkedHashMap<>();
        section.put("code", code);
        section.put("title", title);
        section.put("metrics", metrics == null ? List.of() : metrics);
        return section;
    }

    private AdminUser findAdmin(String username) {
        if (username == null || username.isBlank()) throw new IllegalArgumentException("Не удалось определить администратора загрузки.");
        return adminUserRepository.findByUsernameIgnoreCase(username)
            .orElseThrow(() -> new IllegalArgumentException("Администратор не найден."));
    }

    private String normalize(String value) {
        return value == null ? "" : value.replace('\u00a0', ' ').trim().replaceAll("\\s+", " ");
    }

    private record ParsedMetric(String key, String sectionCode, String parentKey, String label, BigDecimal value, String note, int order) {}
}
