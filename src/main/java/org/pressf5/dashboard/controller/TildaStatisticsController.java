package org.pressf5.dashboard.controller;

import lombok.RequiredArgsConstructor;
import org.pressf5.dashboard.service.TildaStatisticsService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class TildaStatisticsController {
    private final TildaStatisticsService service;

    @GetMapping("/api/tilda/dates")
    public Object dates(@org.springframework.security.core.annotation.AuthenticationPrincipal Jwt jwt) {
        return service.getDates(jwt == null ? null : jwt.getSubject());
    }

    @GetMapping("/api/tilda/statistics")
    public Object statistics(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
        @org.springframework.security.core.annotation.AuthenticationPrincipal Jwt jwt
    ) {
        return service.getStatistics(date, jwt == null ? null : jwt.getSubject());
    }

    @GetMapping("/api/tilda/subjects")
    public Object subjects() {
        return service.getSubjects(false);
    }

    @GetMapping("/api/admin/tilda/subjects")
    public Object adminSubjects() {
        return service.getSubjects(true);
    }

    @PostMapping(value = "/api/admin/tilda/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> upload(
        @RequestPart("file") MultipartFile file,
        @RequestParam("snapshotDate") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate snapshotDate,
        @org.springframework.security.core.annotation.AuthenticationPrincipal Jwt jwt
    ) {
        if (jwt == null) throw new IllegalArgumentException("Требуется авторизация администратора.");
        return ResponseEntity.ok(service.importWorkbook(file, snapshotDate, jwt.getSubject()));
    }

    @PostMapping("/api/admin/tilda/subjects")
    public ResponseEntity<?> createSubject(@RequestBody Map<String, Object> body) {
        return ResponseEntity.ok(service.saveSubject(null, string(body, "name"), string(body, "pageUrl"),
            bool(body, "active", true), integer(body, "displayOrder")));
    }

    @PutMapping("/api/admin/tilda/subjects/{id}")
    public ResponseEntity<?> updateSubject(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        return ResponseEntity.ok(service.saveSubject(id, string(body, "name"), string(body, "pageUrl"),
            bool(body, "active", true), integer(body, "displayOrder")));
    }

    private String string(Map<String, Object> body, String key) {
        Object value = body.get(key);
        return value == null ? "" : value.toString();
    }

    private boolean bool(Map<String, Object> body, String key, boolean fallback) {
        Object value = body.get(key);
        return value == null ? fallback : Boolean.parseBoolean(value.toString());
    }

    private Integer integer(Map<String, Object> body, String key) {
        Object value = body.get(key);
        if (value == null || value.toString().isBlank()) return 0;
        try { return Integer.valueOf(value.toString()); }
        catch (NumberFormatException ex) { throw new IllegalArgumentException("Некорректный порядок отображения."); }
    }
}
