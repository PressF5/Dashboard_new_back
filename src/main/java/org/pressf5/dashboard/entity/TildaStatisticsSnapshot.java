package org.pressf5.dashboard.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "tilda_statistics_snapshot", uniqueConstraints = @UniqueConstraint(name = "uk_tilda_statistics_snapshot_owner_date", columnNames = {"uploaded_by", "snapshot_date"}))
@Getter
@Setter
@NoArgsConstructor
public class TildaStatisticsSnapshot {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "snapshot_date", nullable = false)
    private LocalDate snapshotDate;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "uploaded_by")
    private AdminUser uploadedBy;

    @Column(name = "original_filename", nullable = false, length = 255)
    private String originalFilename;

    @UpdateTimestamp
    @Column(name = "uploaded_at", nullable = false)
    private Instant uploadedAt;
}
