package com.mvpiq.model;

import jakarta.persistence.*;
import lombok.*;
import java.time.OffsetDateTime;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "team_match_callup_players",
       uniqueConstraints = @UniqueConstraint(name = "uq_callup_player_membership", columnNames = {"callup_id", "team_membership_id"}))
public class TeamMatchCallupPlayer {
    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "callup_id", nullable = false)
    private TeamMatchCallup callup;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "team_membership_id", nullable = false)
    private TeamMembership teamMembership;

    @Column(name = "lineup_role", nullable = false, length = 20)
    @Builder.Default
    private String lineupRole = "UNASSIGNED";

    @Column(name = "response_status", nullable = false, length = 20)
    @Builder.Default
    private String responseStatus = "PENDING";

    @Column(name = "response_note", length = 500)
    private String responseNote;

    @Column(name = "responded_at")
    private OffsetDateTime respondedAt;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
