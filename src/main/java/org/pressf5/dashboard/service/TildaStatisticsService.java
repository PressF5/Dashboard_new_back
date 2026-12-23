package org.pressf5.dashboard.service;

import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.*;
import org.pressf5.dashboard.entity.AdminUser;
import org.pressf5.dashboard.entity.TildaStatisticsItem;
import org.pressf5.dashboard.entity.TildaStatisticsSnapshot;
import org.pressf5.dashboard.entity.TildaSubject;
import org.pressf5.dashboard.repository.AdminUserRepository;
import org.pressf5.dashboard.repository.TildaStatisticsItemRepository;
import org.pressf5.dashboard.repository.TildaStatisticsSnapshotRepository;
import org.pressf5.dashboard.repository.TildaSubjectRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TildaStatisticsService {
    private final TildaSubjectRepository subjectRepository;
    private final TildaStatisticsSnapshotRepository snapshotRepository;
    private final TildaStatisticsItemRepository itemRepository;
    private final AdminUserRepository adminUserRepository;

    public List<Map<String, Object>> getDates(String username) {
        List<TildaStatisticsSnapshot> snapshots = username == null || username.isBlank()
            ? snapshotRepository.findAllByOrderBySnapshotDateDesc()
            : snapshotRepository.findAllByUploadedBy_IdOrderBySnapshotDateDesc(findAdmin(username).getId());

        return snapshots.stream()
            .map(TildaStatisticsSnapshot::getSnapshotDate)
            .distinct()
            .map(date -> Map.<String, Object>of("date", date.toString()))
            .toList();
    }

    public Map<String, Object> getStatistics(LocalDate requestedDate, String username) {
        TildaStatisticsSnapshot snapshot;
        if (username == null || username.isBlank()) {
            snapshot = requestedDate == null
                ? snapshotRepository.findTopByOrderBySnapshotDateDescUploadedAtDesc().orElse(null)
                : snapshotRepository.findTopBySnapshotDateOrderByUploadedAtDesc(requestedDate).orElse(null);
        } else {
            Long adminId = findAdmin(username).getId();
            snapshot = requestedDate == null
                ? snapshotRepository.findTopByUploadedBy_IdOrderBySnapshotDateDesc(adminId).orElse(null)
                : snapshotRepository.findByUploadedBy_IdAndSnapshotDate(adminId, requestedDate).orElse(null);
        }

        if (snapshot == null) {
            return Map.of("date", requestedDate == null ? "" : requestedDate.toString(),
                "metrics", List.of(), "totalViews", 0L, "subjectCount", 0,
                "message", "Нет загруженной статистики «УспешныйЕГЭ»");
        }

        List<Map<String, Object>> metrics = itemRepository
            .findAllBySnapshot_IdOrderBySubject_DisplayOrderAscSubject_NameAsc(snapshot.getId())
            .stream()
            .map(item -> {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("subjectId", item.getSubject().getId());
                row.put("name", item.getSubject().getName());
                row.put("pageUrl", item.getSubject().getPageUrl());
                row.put("views", item.getViews());
                return row;
            }).toList();

        long totalViews = metrics.stream()
            .mapToLong(row -> ((Number) row.get("views")).longValue())
            .sum();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("date", snapshot.getSnapshotDate().toString());
        result.put("uploadedAt", snapshot.getUploadedAt().toString());
        result.put("fileName", snapshot.getOriginalFilename());
        result.put("totalViews", totalViews);
        result.put("subjectCount", metrics.size());
        result.put("metrics", metrics);
        return result;
    }

    public List<Map<String, Object>> getSubjects(boolean includeInactive) {
        List<TildaSubject> subjects = includeInactive
            ? subjectRepository.findAllByOrderByDisplayOrderAscNameAsc()
            : subjectRepository.findAllByActiveTrueOrderByDisplayOrderAscNameAsc();
        return subjects.stream().map(this::subjectMap).toList();
    }

    @Transactional
    public Map<String, Object> saveSubject(Long id, String name, String pageUrl, boolean active, Integer displayOrder) {
        String normalizedName = normalize(name);
        String normalizedUrl = normalize(pageUrl);
        validateSubject(normalizedName, normalizedUrl);

        TildaSubject subject = id == null
            ? new TildaSubject()
            : subjectRepository.findById(id).orElseThrow(() -> new IllegalArgumentException("Предмет не найден."));

        subjectRepository.findByNameIgnoreCase(normalizedName).ifPresent(existing -> {
            if (!existing.getId().equals(subject.getId())) {
                throw new IllegalArgumentException("Предмет с таким названием уже существует.");
            }
        });

        subject.setName(normalizedName);
        subject.setPageUrl(normalizedUrl);
        subject.setActive(active);
        subject.setDisplayOrder(displayOrder == null ? 0 : displayOrder);
        return subjectMap(subjectRepository.save(subject));
    }

    @Transactional
    public Map<String, Object> importWorkbook(MultipartFile upload, LocalDate snapshotDate, String username) {
        if (snapshotDate == null) throw new IllegalArgumentException("Выберите дату статистики.");
        if (upload == null || upload.isEmpty()) throw new IllegalArgumentException("Выберите Excel-файл.");
        AdminUser uploader = findAdmin(username);

        String filename = Optional.ofNullable(upload.getOriginalFilename()).orElse("successful-ege.xlsx");
        if (filename.length() > 255) filename = filename.substring(filename.length() - 255);
        String lower = filename.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".xlsx") && !lower.endsWith(".xls")) {
            throw new IllegalArgumentException("Поддерживаются файлы .xlsx и .xls.");
        }

        Path temp = null;
        try {
            temp = Files.createTempFile("tilda-statistics-", lower.endsWith(".xls") ? ".xls" : ".xlsx");
            upload.transferTo(temp);

            try (InputStream input = Files.newInputStream(temp);
                 Workbook workbook = WorkbookFactory.create(input)) {
                if (workbook.getNumberOfSheets() == 0) throw new IllegalArgumentException("В Excel-файле нет листов.");
                Sheet sheet = workbook.getSheetAt(0);
                Row header = sheet.getRow(0);
                if (header == null) throw new IllegalArgumentException("В файле отсутствует строка заголовков.");

                DataFormatter formatter = new DataFormatter(Locale.forLanguageTag("ru-RU"));
                FormulaEvaluator evaluator = workbook.getCreationHelper().createFormulaEvaluator();
                Map<String, Integer> columns = new HashMap<>();
                for (int c = 0; c < header.getLastCellNum(); c++) {
                    String value = normalize(formatter.formatCellValue(header.getCell(c), evaluator)).toLowerCase(Locale.ROOT);
                    if (value.equals("название предмета")) columns.put("name", c);
                    if (value.equals("страница/ссылка")) columns.put("url", c);
                    if (value.equals("просмотры")) columns.put("views", c);
                }
                if (!columns.keySet().containsAll(List.of("name", "url", "views"))) {
                    throw new IllegalArgumentException("Структура файла не соответствует шаблону статистики. Ожидаются столбцы: «название предмета», «страница/ссылка», «просмотры».");
                }

                Map<Long, Long> imported = new LinkedHashMap<>();
                Set<String> seenKeys = new HashSet<>();
                Set<String> seenNames = new HashSet<>();
                int displayOrder = 0;

                for (int rowIndex = 1; rowIndex <= sheet.getLastRowNum(); rowIndex++) {
                    Row row = sheet.getRow(rowIndex);
                    if (row == null) continue;

                    String name = normalize(formatter.formatCellValue(row.getCell(columns.get("name")), evaluator));
                    String fileUrl = normalize(formatter.formatCellValue(row.getCell(columns.get("url")), evaluator));
                    if (name.isBlank() && fileUrl.isBlank()) continue;
                    if (name.isBlank()) throw new IllegalArgumentException("Не указано название предмета в строке " + (rowIndex + 1) + ".");
                    if (fileUrl.isBlank()) throw new IllegalArgumentException("Не указана ссылка для предмета «" + name + "» в строке " + (rowIndex + 1) + ".");
                    validateSubject(name, fileUrl);
                    if (!seenNames.add(name.toLowerCase(Locale.ROOT))) {
                        throw new IllegalArgumentException("Предмет «" + name + "» повторяется в файле (строка " + (rowIndex + 1) + ").");
                    }

                    String duplicateKey = fileUrl.toLowerCase(Locale.ROOT);
                    if (!seenKeys.add(duplicateKey)) {
                        throw new IllegalArgumentException("Ссылка «" + fileUrl + "» повторяется в строке " + (rowIndex + 1) + ".");
                    }

                    String viewsText = normalize(formatter.formatCellValue(row.getCell(columns.get("views")), evaluator))
                        .replace(" ", "").replace("\u00a0", "").replace(",", ".");
                    long views;
                    try {
                        double parsed = Double.parseDouble(viewsText);
                        if (parsed < 0 || parsed != Math.floor(parsed)) throw new NumberFormatException();
                        views = (long) parsed;
                    } catch (NumberFormatException ex) {
                        throw new IllegalArgumentException("Некорректное количество просмотров для предмета «" + name + "» в строке " + (rowIndex + 1) + ".");
                    }

                    Optional<TildaSubject> subjectByUrl = subjectRepository.findByPageUrlIgnoreCase(fileUrl);
                    Optional<TildaSubject> subjectByName = subjectRepository.findByNameIgnoreCase(name);
                    if (subjectByUrl.isPresent() && subjectByName.isPresent()
                        && !subjectByUrl.get().getId().equals(subjectByName.get().getId())) {
                        throw new IllegalArgumentException("Название «" + name + "» и ссылка «" + fileUrl + "» уже относятся к разным предметам в справочнике.");
                    }
                    TildaSubject subject = subjectByUrl.or(() -> subjectByName).orElseGet(TildaSubject::new);

                    subject.setName(name);
                    subject.setPageUrl(fileUrl);
                    subject.setActive(true);
                    if (subject.getDisplayOrder() == null || subject.getId() == null) subject.setDisplayOrder(displayOrder);
                    subject = subjectRepository.save(subject);
                    imported.put(subject.getId(), views);
                    displayOrder++;
                }

                if (imported.isEmpty()) throw new IllegalArgumentException("В файле не найдены строки статистики.");

                TildaStatisticsSnapshot snapshot = snapshotRepository
                    .findByUploadedBy_IdAndSnapshotDate(uploader.getId(), snapshotDate)
                    .orElseGet(TildaStatisticsSnapshot::new);
                snapshot.setSnapshotDate(snapshotDate);
                snapshot.setUploadedBy(uploader);
                snapshot.setOriginalFilename(filename);
                snapshot = snapshotRepository.save(snapshot);

                itemRepository.deleteAllBySnapshotId(snapshot.getId());
                List<TildaStatisticsItem> items = new ArrayList<>();
                for (Map.Entry<Long, Long> entry : imported.entrySet()) {
                    TildaSubject subject = subjectRepository.findById(entry.getKey())
                        .orElseThrow(() -> new IllegalStateException("Предмет не найден после сохранения."));
                    TildaStatisticsItem item = new TildaStatisticsItem();
                    item.setSnapshot(snapshot);
                    item.setSubject(subject);
                    item.setViews(entry.getValue());
                    items.add(item);
                }
                itemRepository.saveAll(items);

                long totalViews = items.stream().mapToLong(TildaStatisticsItem::getViews).sum();
                return Map.of("snapshotDate", snapshotDate.toString(), "fileName", filename,
                    "subjectCount", items.size(), "totalViews", totalViews,
                    "message", "Статистика «УспешныйЕГЭ» успешно загружена.");
            }
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Не удалось обработать файл статистики: " +
                (ex.getMessage() == null ? "ошибка чтения" : ex.getMessage()), ex);
        } finally {
            if (temp != null) {
                try { Files.deleteIfExists(temp); } catch (Exception ignored) { }
            }
        }
    }

    private AdminUser findAdmin(String username) {
        if (username == null || username.isBlank()) throw new IllegalArgumentException("Не удалось определить администратора загрузки.");
        return adminUserRepository.findByUsernameIgnoreCase(username)
            .orElseThrow(() -> new IllegalArgumentException("Администратор не найден."));
    }

    private void validateSubject(String name, String url) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Укажите название предмета.");
        if (url == null || url.isBlank()) throw new IllegalArgumentException("Укажите ссылку на страницу.");
        if (!url.startsWith("/") && !url.startsWith("https://") && !url.startsWith("http://")) {
            throw new IllegalArgumentException("Ссылка должна начинаться с / или содержать полный http(s)-адрес.");
        }
    }

    private Map<String, Object> subjectMap(TildaSubject subject) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", subject.getId());
        row.put("name", subject.getName());
        row.put("pageUrl", subject.getPageUrl());
        row.put("active", subject.isActive());
        row.put("displayOrder", subject.getDisplayOrder());
        return row;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ");
    }
}
