package org.pressf5.dashboard.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

@Entity
@Table(name = "distance_learning_metric",
    uniqueConstraints = @UniqueConstraint(name = "uk_distance_learning_snapshot_metric",
        columnNames = {"snapshot_id", "metric_key"}))
@Getter
@Setter
@NoArgsConstructor
public class DistanceLearningMetric {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "snapshot_id", nullable = false)
    private DistanceLearningSnapshot snapshot;

    @Column(name = "metric_key", nullable = false, length = 180)
    private String metricKey;

    @Column(name = "section_code", nullable = false, length = 30)
    private String sectionCode;

    @Column(name = "parent_key", length = 180)
    private String parentKey;

    @Column(name = "label", nullable = false, length = 1000)
    private String label;

    @Column(name = "note", length = 1000)
    private String note;

    @Column(name = "metric_value", precision = 18, scale = 4)
    private BigDecimal value;

    @Column(name = "display_order", nullable = false)
    private Integer displayOrder;
}
