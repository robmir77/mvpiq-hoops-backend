package com.mvpiq.model;
import jakarta.persistence.*;
import lombok.*;
import java.time.OffsetDateTime;
import java.util.UUID;
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
@Entity @Table(name="game_matches")
public class GameMatch {
 @Id @GeneratedValue private UUID id;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="player_id",nullable=false) private Player player;
 @Column(name="home_team",nullable=false,length=100) private String homeTeam;
 @Column(name="away_team",nullable=false,length=100) private String awayTeam;
 @Column(name="home_score",nullable=false) @Builder.Default private Integer homeScore=0;
 @Column(name="away_score",nullable=false) @Builder.Default private Integer awayScore=0;
 @Column(name="period",nullable=false) @Builder.Default private Integer period=1;
 @Column(name="period_seconds",nullable=false) @Builder.Default private Integer periodSeconds=600;
 @Column(name="remaining_seconds",nullable=false) @Builder.Default private Integer remainingSeconds=600;
 @Column(name="clock_running",nullable=false) @Builder.Default private Boolean clockRunning=false;
 @Column(name="clock_started_at") private OffsetDateTime clockStartedAt;
 @Column(name="home_fouls_q1",nullable=false) @Builder.Default private Integer homeFoulsQ1=0;
 @Column(name="home_fouls_q2",nullable=false) @Builder.Default private Integer homeFoulsQ2=0;
 @Column(name="home_fouls_q3",nullable=false) @Builder.Default private Integer homeFoulsQ3=0;
 @Column(name="home_fouls_q4",nullable=false) @Builder.Default private Integer homeFoulsQ4=0;
 @Column(name="away_fouls_q1",nullable=false) @Builder.Default private Integer awayFoulsQ1=0;
 @Column(name="away_fouls_q2",nullable=false) @Builder.Default private Integer awayFoulsQ2=0;
 @Column(name="away_fouls_q3",nullable=false) @Builder.Default private Integer awayFoulsQ3=0;
 @Column(name="away_fouls_q4",nullable=false) @Builder.Default private Integer awayFoulsQ4=0;
 @Column(name="status",nullable=false,length=20) @Builder.Default private String status="IN_PROGRESS";
 @Column(name="created_at",nullable=false) @Builder.Default private OffsetDateTime createdAt=OffsetDateTime.now();
 @Column(name="updated_at",nullable=false) @Builder.Default private OffsetDateTime updatedAt=OffsetDateTime.now();
 @PreUpdate public void touch(){updatedAt=OffsetDateTime.now();}
}