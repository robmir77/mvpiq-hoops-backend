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
@Table(name = "organizations")
public class Organization {


    @Id @GeneratedValue @EqualsAndHashCode.Include
    @Column(name="id", updatable=false, nullable=false)
    private UUID id;
    @Column(name="name", nullable=false, length=150)
    private String name;
    @Column(name="slug", nullable=false, unique=true, length=180)
    private String slug;
    @Column(name="organization_type", nullable=false, length=30)
    @Builder.Default private String organizationType = "OTHER";
    @Column(name="status", nullable=false, length=20)
    @Builder.Default private String status = "ACTIVE";
    @ManyToOne(fetch=FetchType.LAZY)
    @JoinColumn(name="created_by")
    @JsonIgnore @ToString.Exclude private User createdBy;
    @Column(name="created_at", updatable=false) private OffsetDateTime createdAt;
    @Column(name="updated_at") private OffsetDateTime updatedAt;
    @PrePersist protected void onCreate() {
        OffsetDateTime now=OffsetDateTime.now();
        if(createdAt==null) createdAt=now;
        updatedAt=now;
    }
    @PreUpdate protected void onUpdate() { updatedAt=OffsetDateTime.now(); }

}
