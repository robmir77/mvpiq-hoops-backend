package com.mvpiq.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.mvpiq.enums.UserRole;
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
@Table(name = "users")
@Inheritance(strategy = InheritanceType.JOINED)
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@ToString
public class User {

    @Id
    @GeneratedValue
    @EqualsAndHashCode.Include
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "username", length = 50, nullable = false, unique = true)
    private String username;

    @JsonIgnore
    @ToString.Exclude
    @Column(name = "email", length = 100, nullable = false, unique = true)
    private String email;

    @JsonIgnore
    @ToString.Exclude
    @Column(name = "password_hash", length = 255)
    private String passwordHash;

    @Column(name = "display_name", length = 100)
    private String displayName;

    @Column(name = "avatar_url", columnDefinition = "TEXT")
    private String avatarUrl;

    @Column(name = "created_at", updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "verified")
    private Boolean verified = false;

    @JsonIgnore
    @ToString.Exclude
    @Column(name = "verified_by")
    private UUID verifiedBy;

    @JsonIgnore
    @ToString.Exclude
    @Column(name = "verified_at")
    private OffsetDateTime verifiedAt;

    @Builder.Default
    @Column(name = "public_profile")
    private Boolean publicProfile = false;

    @Column(name = "bio", columnDefinition = "TEXT")
    private String bio;

    @Column(name = "updated_at")
    private OffsetDateTime updatedAt;

    @JsonIgnore
    @ToString.Exclude
    @Column(name = "deleted_at")
    private OffsetDateTime deletedAt;

    @JsonIgnore
    @ToString.Exclude
    @Column(name = "status", length = 20)
    private String status = "ACTIVE";

    @JsonIgnore
    @OneToMany(mappedBy = "user", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private java.util.Set<com.mvpiq.model.UserRoleAssignment> userRoles = new java.util.HashSet<>();

    @PrePersist
    protected void onCreate() {
        this.createdAt = OffsetDateTime.now();
        this.updatedAt = OffsetDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = OffsetDateTime.now();
    }
}