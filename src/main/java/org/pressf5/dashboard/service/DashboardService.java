package org.pressf5.dashboard.service;

import lombok.AllArgsConstructor;
import org.pressf5.dashboard.entity.*;
import org.pressf5.dashboard.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

@Service
@AllArgsConstructor
@Transactional(readOnly = true)
public class DashboardService {

    private static final String REGION_TOTAL_NAME = "Итого по ДНР (Школы)";
    private static final String SPO_TOTAL_NAME = "Итого по ДНР (СПО)";

    private static final String SPO_JOURNAL_CATEGORY = "group_заполнение_журнала";
    private static final String SPO_FOOD_CATEGORY = "group_питание";

    private final StatisticsSnapshotRepository statisticsSnapshotRepository;
    private final SchoolStatisticsRepository schoolStatisticsRepository;
    private final MsuStatisticsRepository msuStatisticsRepository;
    private final DashboardMetricRepository dashboardMetricRepository;
    private final RegionStatisticsRepository regionStatisticsRepository;
    private final SpoOrganizationRepository spoOrganizationRepository;
    private final SpoStatisticsRepository spoStatisticsRepository;

    public List<Map<String, Object>> getDates() {
        return statisticsSnapshotRepository.findAllByOrderBySnapshotDateDesc()
                .stream()
                .map(snapshot -> Map.<String, Object>of("date", snapshot.getSnapshotDate().toString()))
                .toList();
    }

    /**
     * Список МСУ, по которым есть статистика в выбранном снимке.
     * Если дата не передана — используется последний снимок.
     */
    public List<Map<String, Object>> getMsu(LocalDate requestedDate) {
        Optional<StatisticsSnapshot> snapshotOptional = resolveSnapshot(requestedDate);

        if (snapshotOptional.isEmpty()) {
            return List.of();
        }

        Long snapshotId = snapshotOptional.get().getId();

        return msuStatisticsRepository.findAllBySnapshot_Id(snapshotId)
                .stream()
                .map(MsuStatistics::getMsu)
                .sorted(Comparator.comparing(Msu::getName, String.CASE_INSENSITIVE_ORDER))
                .map(msu -> Map.<String, Object>of(
                        "id", msu.getId(),
                        "name", msu.getName()))
                .toList();
    }

    /**
     * Список школ, по которым есть статистика в выбранном снимке.
     * При передаче msuId возвращаются только школы этого МСУ.
     */
    public List<Map<String, Object>> getOrganizations(LocalDate requestedDate, Long msuId) {
        Optional<StatisticsSnapshot> snapshotOptional = resolveSnapshot(requestedDate);

        if (snapshotOptional.isEmpty()) {
            return List.of();
        }

        Long snapshotId = snapshotOptional.get().getId();

        List<SchoolStatistics> statistics = schoolStatisticsRepository.findAllBySnapshot_Id(snapshotId);

        return statistics.stream()
                .map(SchoolStatistics::getOrganization)
                .filter(organization -> msuId == null
                        || organization.getMsu().getId().equals(msuId))
                .sorted(Comparator.comparing(
                        EducationalOrganization::getName,
                        String.CASE_INSENSITIVE_ORDER))
                .map(organization -> Map.<String, Object>of(
                        "id", organization.getId(),
                        "msuId", organization.getMsu().getId(),
                        "name", organization.getName()))
                .toList();
    }

    /**
     * Школьная статистика:
     * - без фильтров: региональный итог;
     * - только МСУ: итог выбранного МСУ;
     * - МСУ + ОО: статистика выбранной школы.
     */
    public Map<String, Object> getStatistics(LocalDate requestedDate, Long msuId, Long organizationId) {
        Optional<StatisticsSnapshot> snapshotOptional = resolveSnapshot(requestedDate);

        if (snapshotOptional.isEmpty()) {
            return emptyResponse(
                    requestedDate == null ? "" : requestedDate.toString(), "empty",
                    requestedDate == null
                            ? "Нет загруженной статистики"
                            : "Нет данных за выбранную дату"
            );
        }

        StatisticsSnapshot snapshot = snapshotOptional.get();

        String title;
        String scope;
        Map<String, Object> values;

        if (organizationId != null) {
            Optional<SchoolStatistics> statistics;

            if (msuId != null) {
                statistics = schoolStatisticsRepository
                        .findBySnapshot_IdAndOrganization_IdAndOrganization_Msu_Id(snapshot.getId(), organizationId, msuId);
            } else {
                statistics = schoolStatisticsRepository.findBySnapshot_IdAndOrganization_Id(snapshot.getId(), organizationId);
            }

            if (statistics.isEmpty()) {
                return emptyResponse(snapshot.getSnapshotDate().toString(), "organization", "Нет данных для выбранной ОО за эту дату или ОО не относится к выбранному МСУ");
            }

            SchoolStatistics schoolStatistics = statistics.get();

            title = schoolStatistics.getOrganization().getName();
            values = schoolStatistics.getMetrics();
            scope = "organization";

        } else if (msuId != null) {
            Optional<MsuStatistics> statistics = msuStatisticsRepository.findBySnapshot_IdAndMsu_Id(snapshot.getId(), msuId);

            if (statistics.isEmpty()) {
                return emptyResponse(snapshot.getSnapshotDate().toString(), "msu", "Нет данных для выбранного МСУ за эту дату");
            }

            MsuStatistics msuStatistics = statistics.get();

            title = msuStatistics.getMsu().getName();
            values = msuStatistics.getMetrics();
            scope = "msu";

        } else {
            Optional<RegionStatistics> statistics = regionStatisticsRepository.findBySnapshot_Id(snapshot.getId());

            if (statistics.isEmpty()) {
                return emptyResponse(snapshot.getSnapshotDate().toString(), "region", "Региональный итог отсутствует за выбранную дату");
            }

            RegionStatistics regionStatistics = statistics.get();

            title = REGION_TOTAL_NAME;
            values = regionStatistics.getMetrics();
            scope = "region";
        }

        List<DashboardMetric> definitions =
                dashboardMetricRepository.findAllByMetricKeyStartingWithOrderByMetricOrderAsc("metric_");

        List<Map<String, Object>> metrics = definitions.stream()
                .map(definition -> toMetricResponse(
                        definition.getMetricKey(),
                        definition.getLabel(),
                        definition.getMetricOrder(),
                        definition.getCategoryKey(),
                        definition.getCategoryLabel(),
                        definition.getUnit(),
                        definition.isPercentage(),
                        values
                ))
                .toList();

        Map<String, Object> response = new LinkedHashMap<>();

        response.put("date", snapshot.getSnapshotDate().toString());
        response.put("scope", scope);
        response.put("title", title);
        response.put("metrics", metrics);

        return response;
    }

    /**
     * Список организаций СПО из последнего загруженного снимка.
     * Итог по ДНР всегда находится первым.
     */
    public List<Map<String, Object>> getSpoOrganizations() {
        Optional<StatisticsSnapshot> snapshotOptional = statisticsSnapshotRepository.findTopByOrderBySnapshotDateDesc();

        if (snapshotOptional.isEmpty()) {
            return List.of();
        }

        Long snapshotId = snapshotOptional.get().getId();

        List<SpoOrganization> organizations = spoStatisticsRepository
                .findAllBySnapshot_Id(snapshotId)
                .stream()
                .map(SpoStatistics::getOrganization)
                .sorted(Comparator
                                .comparing((SpoOrganization organization) ->
                                        !organization.getName().equalsIgnoreCase(SPO_TOTAL_NAME))
                                .thenComparing(SpoOrganization::getName, String.CASE_INSENSITIVE_ORDER))
                .toList();

        return organizations.stream()
                .map(organization -> Map.<String, Object>of(
                        "id", organization.getId(),
                        "name", organization.getName(),
                        "total", organization.getName().equalsIgnoreCase(SPO_TOTAL_NAME)
                ))
                .toList();
    }


    /**
     * Статистика СПО.
     *
     * Если organizationId не передан,
     * возвращается итог по ДНР.
     */
    public Map<String, Object> getSpoStatistics(LocalDate requestedDate, Long organizationId) {
        Optional<StatisticsSnapshot> snapshotOptional = resolveSnapshot(requestedDate);

        if (snapshotOptional.isEmpty()) {
            return emptyResponse(requestedDate == null ? "" : requestedDate.toString(), "empty",
                    requestedDate == null
                            ? "Нет загруженной статистики"
                            : "Нет данных за выбранную дату"
            );
        }

        StatisticsSnapshot snapshot = snapshotOptional.get();

        Optional<SpoOrganization> organizationOptional;

        if (organizationId == null) {
            organizationOptional = spoOrganizationRepository.findByNameIgnoreCase(SPO_TOTAL_NAME);
        } else {
            organizationOptional = spoOrganizationRepository.findById(organizationId);
        }

        if (organizationOptional.isEmpty()) {
            return emptyResponse(snapshot.getSnapshotDate().toString(),
                    "spo",
                    organizationId == null
                            ? "Не найден региональный итог СПО"
                            : "Не найдена выбранная организация СПО"
            );
        }

        SpoOrganization organization = organizationOptional.get();

        Optional<SpoStatistics> statisticsOptional = spoStatisticsRepository.findBySnapshot_IdAndOrganization_Id(
                        snapshot.getId(),
                        organization.getId());

        if (statisticsOptional.isEmpty()) {
            return emptyResponse(snapshot.getSnapshotDate().toString(),
                    "spo",
                    "Нет данных для выбранной организации СПО за эту дату");
        }

        Map<String, Object> values = statisticsOptional.get().getMetrics();

        List<Map<String, Object>> metrics = getSpoMetricDefinitions()
                .stream()
                .map(definition -> toMetricResponse(
                        definition.key(),
                        definition.label(),
                        definition.order(),
                        definition.categoryKey(),
                        definition.categoryLabel(),
                        definition.unit(),
                        definition.percentage(),
                        values
                ))
                .toList();

        Map<String, Object> response = new LinkedHashMap<>();

        response.put("date", snapshot.getSnapshotDate().toString());
        response.put("scope", "spo");
        response.put("title", organization.getName());
        response.put("organizationId", organization.getId());
        response.put("total", organization.getName().equalsIgnoreCase(SPO_TOTAL_NAME));
        response.put("metrics", metrics);

        return response;
    }

    private Optional<StatisticsSnapshot> resolveSnapshot(LocalDate requestedDate) {
        if (requestedDate == null) {
            return statisticsSnapshotRepository.findTopByOrderBySnapshotDateDesc();
        }

        return statisticsSnapshotRepository.findBySnapshotDate(requestedDate);
    }

    private Map<String, Object> toMetricResponse(
            String key,
            String label,
            Integer order,
            String categoryKey,
            String categoryLabel,
            String unit,
            boolean percentage,
            Map<String, Object> values
    ) {
        Object value = values.get(key);

        Map<String, Object> metric = new LinkedHashMap<>();

        metric.put("key", key);
        metric.put("label", label);
        metric.put("order", order);
        metric.put("categoryKey", categoryKey);
        metric.put("categoryLabel", categoryLabel);
        metric.put("unit", unit);
        metric.put("percentage", percentage);
        metric.put("value", value);
        metric.put("hasData", value != null);

        return metric;
    }

    private List<SpoMetricDefinition> getSpoMetricDefinitions() {
        return List.of(
                new SpoMetricDefinition(
                        "spo_metric_1",
                        "Наличие расписания",
                        1,
                        SPO_JOURNAL_CATEGORY,
                        "Заполнение журнала",
                        null,
                        false
                ),
                new SpoMetricDefinition(
                        "spo_metric_2",
                        "Ведение планирования",
                        2,
                        SPO_JOURNAL_CATEGORY,
                        "Заполнение журнала",
                        null,
                        false
                ),
                new SpoMetricDefinition(
                        "spo_metric_3",
                        "Ведение журнала",
                        3,
                        SPO_JOURNAL_CATEGORY,
                        "Заполнение журнала",
                        null,
                        false
                ),
                new SpoMetricDefinition(
                        "spo_metric_4",
                        "Оценки за работу на уроке",
                        4,
                        SPO_JOURNAL_CATEGORY,
                        "Заполнение журнала",
                        null,
                        false
                ),
                new SpoMetricDefinition(
                        "spo_metric_5",
                        "Классов",
                        5,
                        SPO_FOOD_CATEGORY,
                        "Питание",
                        null,
                        false
                ),
                new SpoMetricDefinition(
                        "spo_metric_6",
                        "Всего обучающихся с питанием",
                        6,
                        SPO_FOOD_CATEGORY,
                        "Питание",
                        null,
                        false
                ),
                new SpoMetricDefinition(
                        "spo_metric_7",
                        "Охвачено детей питанием",
                        7,
                        SPO_FOOD_CATEGORY,
                        "Питание",
                        null,
                        false
                ),
                new SpoMetricDefinition(
                        "spo_metric_8",
                        "%",
                        8,
                        SPO_FOOD_CATEGORY,
                        "Питание",
                        "%",
                        true
                ),
                new SpoMetricDefinition(
                        "spo_metric_9",
                        "Нет данных",
                        9,
                        SPO_FOOD_CATEGORY,
                        "Питание",
                        null,
                        false
                )
        );
    }

    private Map<String, Object> emptyResponse(
            String date,
            String scope,
            String message
    ) {
        Map<String, Object> response = new LinkedHashMap<>();

        response.put("date", date);
        response.put("scope", scope);
        response.put("metrics", List.of());
        response.put("message", message);

        return response;
    }

    private record SpoMetricDefinition(
            String key,
            String label,
            Integer order,
            String categoryKey,
            String categoryLabel,
            String unit,
            boolean percentage
    ) {
    }
}
