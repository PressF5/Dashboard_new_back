package org.pressf5.dashboard.service;

import lombok.AllArgsConstructor;
import org.pressf5.dashboard.entity.AdminUser;
import org.pressf5.dashboard.entity.ImportBatch;
import org.pressf5.dashboard.entity.ImportType;
import org.pressf5.dashboard.repository.AdminUserRepository;
import org.pressf5.dashboard.repository.ImportBatchRepository;
import org.pressf5.dashboard.status.ImportStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@AllArgsConstructor
public class ImportBatchService {

    private final ImportBatchRepository importBatchRepository;
    private final AdminUserRepository adminUserRepository;

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getHistory(String username, String roleCode) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Не удалось определить администратора.");
        }

        ImportType type = switch (roleCode == null ? "" : roleCode) {
            case "STATISTICS_ADMIN" -> ImportType.STATISTICS;
            case "PUBLICATIONS_ADMIN" -> ImportType.PUBLICATIONS;
            case "TILDA_ADMIN" -> ImportType.TILDA;
            case "DISTANCE_ADMIN" -> ImportType.DISTANCE_LEARNING;
            default -> throw new IllegalArgumentException("Для этой роли история импорта недоступна.");
        };

        AdminUser uploader = adminUserRepository.findByUsernameIgnoreCase(username)
                .orElseThrow(() -> new IllegalArgumentException("Администратор не найден."));

        return importBatchRepository
                .findTop100ByUploadedBy_IdAndImportTypeOrderByUploadedAtDesc(uploader.getId(), type)
                .stream()
                .map(batch -> {
                    Map<String, Object> result = new LinkedHashMap<>();
                    result.put("id", batch.getId());
                    result.put("uploaded_at", batch.getUploadedAt());
                    result.put("snapshot_date", batch.getSnapshotDate());
                    result.put("original_filename", batch.getOriginalFilename());
                    result.put("status", batch.getStatus());
                    result.put("message", batch.getMessage());
                    result.put("schools_read", batch.getSchoolsRead());
                    result.put("created_or_updated_msu", batch.getCreatedOrUpdatedMsu());
                    result.put("spo_organizations_read", batch.getSpoOrganizationsRead());
                    result.put("import_type", batch.getImportType());
                    return result;
                })
                .toList();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordSuccess(
            LocalDate snapshotDate,
            String filename,
            String username,
            ImportType importType
    ) {
        ImportBatch batch = new ImportBatch();
        batch.setSnapshotDate(snapshotDate);
        batch.setOriginalFilename(normalizeFilename(filename));
        batch.setStatus(ImportStatus.SUCCESS);
        batch.setMessage("Импорт завершён.");
        batch.setImportType(importType);
        batch.setUploadedBy(findUploader(username));
        importBatchRepository.save(batch);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(
            LocalDate snapshotDate,
            String filename,
            String message,
            String username,
            ImportType importType
    ) {
        if (snapshotDate == null) {
            throw new IllegalArgumentException("Для записи неудачного импорта требуется дата статистики.");
        }

        ImportBatch batch = new ImportBatch();
        batch.setSnapshotDate(snapshotDate);
        batch.setOriginalFilename(normalizeFilename(filename));
        batch.setStatus(ImportStatus.FAILED);
        batch.setMessage(message);
        batch.setImportType(importType);
        findUploader(username).ifPresent(batch::setUploadedBy);
        importBatchRepository.save(batch);
    }

    private AdminUser findUploader(String username) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Не удалось определить администратора импорта.");
        }
        return adminUserRepository.findByUsernameIgnoreCase(username)
                .orElseThrow(() -> new IllegalArgumentException("Администратор импорта не найден."));
    }

    private String normalizeFilename(String filename) {
        if (filename == null || filename.isBlank()) {
            return null;
        }
        return filename.length() > 255 ? filename.substring(filename.length() - 255) : filename;
    }
}
