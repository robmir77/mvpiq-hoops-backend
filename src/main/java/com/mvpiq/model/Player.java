package com.mvpiq.model;

import com.fasterxml.jackson.annotation.JsonIgnore;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "players")
@PrimaryKeyJoinColumn(name = "id")
public class Player extends User {

    @Column(name = "birth_date")
    @JsonIgnore
    private LocalDate birthDate;

    @Column(name = "height_cm")
    @JsonIgnore
    private Short heightCm;

    @Column(name = "weight_kg")
    @JsonIgnore
    private Short weightKg;

    @Column(name = "level", length = 50)
    private String level;

    @Column(name = "dominant_hand", length = 10)
    @JsonIgnore
    private String dominantHand;

    @Column(name = "country", length = 50)
    @JsonIgnore
    private String country;

    @Column(name = "city", length = 50)
    @JsonIgnore
    private String city;

    @Column(name = "approximate_age")
    @JsonIgnore
    private Integer approximateAge;

    @Column(name = "gender", length = 10)
    @JsonIgnore
    private String gender;

    @Column(name = "wingspan_cm")
    @JsonIgnore
    private Short wingspanCm;

    @Column(name = "vertical_jump_cm")
    @JsonIgnore
    private Short verticalJumpCm;

    @ManyToOne
    @JoinColumn(name = "preferred_position_id")
    @JsonIgnore
    private PositionMetadata preferredPosition;

    // RELAZIONE POSITIONS
    @JsonIgnore
    @OneToMany(mappedBy = "player", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<PlayerPosition> positions = new ArrayList<>();
}