package com.mvpiq.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;
import java.time.OffsetDateTime;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@ToString
@Entity
@Table(name = "team_memberships")
public class TeamMembership {


    @Id @GeneratedValue @EqualsAndHashCode.Include
    @Column(name="id", updatable=false, nullable=false) private UUID id;
    @ManyToOne(fetch=FetchType.LAZY, optional=false) @JoinColumn(name="team_id", nullable=false)
    @JsonIgnore @ToString.Exclude private Team team;
    @ManyToOne(fetch=FetchType.LAZY, optional=false) @JoinColumn(name="user_id", nullable=false)
    @JsonIgnore @ToString.Exclude private User user;
    @Column(name="membership_role", nullable=false, length=30) @Builder.Default private String membershipRole="PLAYER";
    @Column(name="jersey_number") private Integer jerseyNumber;
    @Column(name="status", nullable=false, length=20) @Builder.Default private String status="ACTIVE";
    @Column(name="starts_at") private OffsetDateTime startsAt;
    @Column(name="ends_at") private OffsetDateTime endsAt;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="invited_by")
    @JsonIgnore @ToString.Exclude private User invitedBy;
    @Column(name="created_at", updatable=false) private OffsetDateTime createdAt;
    @Column(name="updated_at") private OffsetDateTime updatedAt;
    @PrePersist protected void onCreate() {
        OffsetDateTime now=OffsetDateTime.now();
        if(createdAt==null) createdAt=now;
        updatedAt=now;
    }
    @PreUpdate protected void onUpdate() { updatedAt=OffsetDateTime.now(); }

}
