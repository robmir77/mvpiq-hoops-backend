package com.mvpiq.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.OffsetDateTime;
import java.util.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@Entity @Table(name = "team_match_reports")
public class TeamMatchReport {
    @Id @GeneratedValue private UUID id;
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "team_match_id", nullable = false, unique = true)
    private TeamMatch teamMatch;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "team_id", nullable = false)
    private Team team;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "created_by", nullable = false)
    private User createdBy;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "submitted_by")
    private User submittedBy;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "confirmed_by")
    private User confirmedBy;
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default private String status = "DRAFT";
    @Column(name = "home_score") private Integer homeScore;
    @Column(name = "away_score") private Integer awayScore;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "period_scores", columnDefinition = "jsonb")
    @Builder.Default private List<Map<String,Object>> periodScores = new ArrayList<>();
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "statistics", columnDefinition = "jsonb")
    @Builder.Default private Map<String,Object> statistics = new LinkedHashMap<>();
    @Column(name = "notes", columnDefinition = "text") private String notes;
    @Column(name = "official_report_url", length = 1000) private String officialReportUrl;
    @Column(name = "official_report_path", length = 500) private String officialReportPath;
    @Column(name = "official_report_file_name", length = 255) private String officialReportFileName;
    @Column(name = "official_report_mime_type", length = 100) private String officialReportMimeType;
    @Column(name = "official_report_size_bytes") private Long officialReportSizeBytes;
    @Column(name = "submitted_at") private OffsetDateTime submittedAt;
    @Column(name = "confirmed_at") private OffsetDateTime confirmedAt;
    @Column(name = "created_at", nullable = false) private OffsetDateTime createdAt;
    @Column(name = "updated_at", nullable = false) private OffsetDateTime updatedAt;
    @PrePersist protected void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }
    @PreUpdate protected void onUpdate() { updatedAt = OffsetDateTime.now(); }
}