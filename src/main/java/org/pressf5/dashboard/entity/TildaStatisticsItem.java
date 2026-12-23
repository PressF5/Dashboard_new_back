package org.pressf5.dashboard.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(
    name = "tilda_statistics_item",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_tilda_statistics_snapshot_subject",
        columnNames = {"snapshot_id", "subject_id"}
    )
)
@Getter
@Setter
@NoArgsConstructor
public class TildaStatisticsItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "snapshot_id", nullable = false)
    private TildaStatisticsSnapshot snapshot;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "subject_id", nullable = false)
    private TildaSubject subject;

    @Column(name = "views", nullable = false)
    private Long views;
}
