package org.pressf5.dashboard.controller;

import lombok.RequiredArgsConstructor;
import org.pressf5.dashboard.service.DistanceLearningStatisticsService;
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
public class DistanceLearningController {
    private final DistanceLearningStatisticsService service;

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
        return ResponseEntity.ok(service.importWorkbook(file, snapshotDate, jwt.getSubject()));
    }
    private String ownerUsername(Jwt jwt) {
        return jwt != null && "DISTANCE_ADMIN".equals(jwt.getClaimAsString("role"))
            ? jwt.getSubject()
            : null;
    }
}
