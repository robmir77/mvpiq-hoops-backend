package com.mvpiq.dto;
import com.mvpiq.model.GameMatch;
import java.time.OffsetDateTime;
import java.util.UUID;
public record GameMatchResponse(
 UUID id,String homeTeam,String awayTeam,Integer homeScore,Integer awayScore,Integer period,
 Integer periodSeconds,Integer remainingSeconds,Boolean clockRunning,OffsetDateTime clockStartedAt,
 Integer homeFoulsQ1,Integer homeFoulsQ2,Integer homeFoulsQ3,Integer homeFoulsQ4,
 Integer awayFoulsQ1,Integer awayFoulsQ2,Integer awayFoulsQ3,Integer awayFoulsQ4,
 String status,OffsetDateTime createdAt,OffsetDateTime updatedAt
){
 public static GameMatchResponse from(GameMatch m){return new GameMatchResponse(m.getId(),m.getHomeTeam(),m.getAwayTeam(),m.getHomeScore(),m.getAwayScore(),m.getPeriod(),m.getPeriodSeconds(),m.getRemainingSeconds(),m.getClockRunning(),m.getClockStartedAt(),m.getHomeFoulsQ1(),m.getHomeFoulsQ2(),m.getHomeFoulsQ3(),m.getHomeFoulsQ4(),m.getAwayFoulsQ1(),m.getAwayFoulsQ2(),m.getAwayFoulsQ3(),m.getAwayFoulsQ4(),m.getStatus(),m.getCreatedAt(),m.getUpdatedAt());}
}