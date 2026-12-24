package org.pressf5.dashboard.api;

import lombok.AllArgsConstructor;
import org.pressf5.dashboard.service.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.pressf5.dashboard.entity.ImportType;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.Map;

@RestController
@RequestMapping("/api")
@AllArgsConstructor
public class ApiController {

    private final DashboardService dashboardService;
    private final ExcelImportService excelImportService;
    private final PublicationImportService publicationImportService;
    private final PublicationDashboardService publicationDashboardService;
    private final ImportBatchService importBatchService;

    @GetMapping("/dashboard/dates")
    public Object dates() {
        return dashboardService.getDates();
    }

    @GetMapping("/dashboard/msu")
    public Object msu(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return dashboardService.getMsu(date);
    }

    @GetMapping("/dashboard/organizations")
    public Object organizations(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date, @RequestParam(required = false) Long msuId) {
        return dashboardService.getOrganizations(date, msuId);
    }

    @GetMapping("/dashboard/statistics")
    public Object statistics(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Long msuId,
            @RequestParam(required = false) Long organizationId) {
        return dashboardService.getStatistics(date, msuId, organizationId);
    }

    @PostMapping(value = "/admin/imports", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> upload(@RequestPart("file") MultipartFile file, @RequestParam("snapshotDate") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate snapshotDate, @AuthenticationPrincipal Jwt jwt) {
        try {
            return ResponseEntity.ok(
                    excelImportService.importWorkbook(
                            file,
                            snapshotDate,
                            jwt.getSubject()
                    )
            );

        } catch (RuntimeException ex) {

            if (snapshotDate != null) {
                String filename = file == null
                        ? null
                        : file.getOriginalFilename();

                String message = ex.getMessage() == null
                        ? "Неизвестная ошибка импорта"
                        : ex.getMessage();

                if (message.length() > 1800) {
                    message = message.substring(0, 1800);
                }

                try {
                    importBatchService.recordFailure(
                            snapshotDate,
                            filename,
                            message,
                            jwt == null ? null : jwt.getSubject(),
                            ImportType.STATISTICS
                    );
                } catch (RuntimeException loggingException) {
                    ex.addSuppressed(loggingException);
                }
            }

            throw ex;
        }
    }

    @GetMapping("/publications/dates")
    public Object publicationDates() {
        return publicationDashboardService.getDates();
    }

    @GetMapping("/publications/statistics")
    public Object publicationStatistics(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Long msuId) {
        return publicationDashboardService.getStatistics(date, msuId);
    }

    @PostMapping(value = "/admin/publications/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> uploadPublications(
            @RequestPart("file") MultipartFile file,
            @RequestParam("snapshotDate")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate snapshotDate,
            @AuthenticationPrincipal Jwt jwt) {
        try {
            return ResponseEntity.ok(publicationImportService.importWorkbook(file, snapshotDate, jwt.getSubject()));
        } catch (RuntimeException ex) {
            if (snapshotDate != null) {
                String filename = file == null
                        ? null
                        : file.getOriginalFilename();

                String message = ex.getMessage() == null
                        ? "Неизвестная ошибка импорта"
                        : ex.getMessage();

                if (message.length() > 1800) {
                    message = message.substring(0, 1800);
                }

                try {
                    importBatchService.recordFailure(
                            snapshotDate,
                            filename,
                            message,
                            jwt == null ? null : jwt.getSubject(),
                            ImportType.PUBLICATIONS
                    );
                } catch (RuntimeException loggingException) {
                    ex.addSuppressed(loggingException);
                }
            }

            throw ex;
        }
    }

    @GetMapping("/admin/imports")
    public Object importHistory(@AuthenticationPrincipal Jwt jwt) {
        if (jwt == null) {
            throw new IllegalArgumentException("Требуется авторизация администратора.");
        }
        return importBatchService.getHistory(jwt.getSubject(), jwt.getClaimAsString("role"));
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "UP");
    }


    @GetMapping("/spo/organizations")
    public Object spoOrganizations(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return dashboardService.getSpoOrganizations(date);
    }

    @GetMapping("/spo/statistics")
    public Object spoStatistics(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date, @RequestParam(required = false) Long organizationId) {
        return dashboardService.getSpoStatistics(date, organizationId);
    }

    @GetMapping("/publications/msu")
    public Object publicationMsu() {
        return publicationDashboardService.getMsuOptions();
    }
}
