package org.pressf5.dashboard.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.pressf5.dashboard.entity.ImportType;
import org.pressf5.dashboard.service.DistanceLearningStatisticsService;
import org.pressf5.dashboard.service.ImportBatchService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;

@RestController
@RequiredArgsConstructor
@Slf4j
public class DistanceLearningController {
    private final DistanceLearningStatisticsService service;
    private final ImportBatchService importBatchService;

    @GetMapping("/api/distance-learning/dates")
    public Object dates(@AuthenticationPrincipal Jwt jwt) {
        return service.getDates(ownerUsername(jwt));
    }

    @GetMapping("/api/distance-learning/statistics")
    public Object statistics(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
        @AuthenticationPrincipal Jwt jwt
    ) {
        return service.getStatistics(date, ownerUsername(jwt));
    }

    @GetMapping("/api/admin/distance-learning/uploads")
    public Object uploads(@AuthenticationPrincipal Jwt jwt) {
        if (jwt == null) throw new IllegalArgumentException("Требуется авторизация администратора.");
        return service.getUploads(jwt.getSubject());
    }

    @PostMapping(value = "/api/admin/distance-learning/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> upload(
        @RequestPart("file") MultipartFile file,
        @RequestParam("snapshotDate") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate snapshotDate,
        @AuthenticationPrincipal Jwt jwt
    ) {
        if (jwt == null) throw new IllegalArgumentException("Требуется авторизация администратора.");

        Object result;
        try {
            result = service.importWorkbook(file, snapshotDate, jwt.getSubject());
        } catch (RuntimeException ex) {
            recordFailure(snapshotDate, file, ex, jwt);
            throw ex;
        }

        try {
            importBatchService.recordSuccess(
                snapshotDate,
                file == null ? null : file.getOriginalFilename(),
                jwt.getSubject(),
                ImportType.DISTANCE_LEARNING
            );
        } catch (RuntimeException auditException) {
            log.error("Не удалось сохранить запись об успешном импорте дистанционного обучения для {}", jwt.getSubject(), auditException);
        }

        return ResponseEntity.ok(result);
    }

    private void recordFailure(LocalDate snapshotDate, MultipartFile file, RuntimeException exception, Jwt jwt) {
        if (snapshotDate == null) return;

        String message = exception.getMessage() == null ? "Неизвестная ошибка импорта." : exception.getMessage();
        if (message.length() > 1800) message = message.substring(0, 1800);

        try {
            importBatchService.recordFailure(
                snapshotDate,
                file == null ? null : file.getOriginalFilename(),
                message,
                jwt.getSubject(),
                ImportType.DISTANCE_LEARNING
            );
        } catch (RuntimeException auditException) {
            exception.addSuppressed(auditException);
            log.error("Не удалось сохранить запись о неудачном импорте дистанционного обучения для {}", jwt.getSubject(), auditException);
        }
    }

    private String ownerUsername(Jwt jwt) {
        return jwt != null && "DISTANCE_ADMIN".equals(jwt.getClaimAsString("role"))
            ? jwt.getSubject()
            : null;
    }
}
