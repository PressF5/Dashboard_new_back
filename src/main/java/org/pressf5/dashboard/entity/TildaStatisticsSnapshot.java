package org.pressf5.dashboard.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "tilda_statistics_snapshot")
@Getter
@Setter
@NoArgsConstructor
public class TildaStatisticsSnapshot {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "snapshot_date", nullable = false, unique = true)
    private LocalDate snapshotDate;

    @Column(name = "original_filename", nullable = false, length = 255)
    private String originalFilename;

    @UpdateTimestamp
    @Column(name = "uploaded_at", nullable = false)
    private Instant uploadedAt;
}
