package com.mvpiq.model;

import jakarta.persistence.*;
import lombok.*;
import java.time.OffsetDateTime;
import java.util.UUID;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@Entity @Table(name = "team_match_report_events")
public class TeamMatchReportEvent {
    @Id @GeneratedValue private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "report_id", nullable = false)
    private TeamMatchReport report;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "actor_id", nullable = false)
    private User actor;
    @Column(name = "event_type", nullable = false, length = 30)
    private String eventType;
    @Column(name = "details", length = 1000)
    private String details;
    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;
    @PrePersist protected void onCreate() { if (createdAt == null) createdAt = OffsetDateTime.now(); }
}