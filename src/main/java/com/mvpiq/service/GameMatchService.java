package com.mvpiq.service;
import com.mvpiq.dto.*;
import com.mvpiq.exception.ResourceNotFoundException;
import com.mvpiq.model.*;
import com.mvpiq.repositories.*;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.time.*;
import java.util.*;
@ApplicationScoped
public class GameMatchService {
 @Inject GameMatchRepository matches;
 @Inject PlayerRepository players;
 @Transactional public GameMatch create(UUID playerId,GameMatchRequest r){
  Player p=players.findByIdOptional(playerId).orElseThrow(()->new ResourceNotFoundException("Player not found"));
  int seconds=r.getPeriodSeconds()==null?600:r.getPeriodSeconds();
  GameMatch m=GameMatch.builder().player(p).homeTeam(r.getHomeTeam().trim()).awayTeam(r.getAwayTeam().trim()).periodSeconds(seconds).remainingSeconds(seconds).build();
  matches.persist(m);return m;
 }
 @Transactional public List<GameMatch> list(UUID playerId){
  List<GameMatch> playerMatches=matches.findByPlayer(playerId);
  playerMatches.forEach(this::syncClock);
  return playerMatches;
 }
 @Transactional public GameMatch get(UUID id,UUID playerId){GameMatch m=owned(id,playerId);syncClock(m);return m;}
 @Transactional public GameMatch update(UUID id,UUID playerId,GameMatchUpdateRequest r){
  GameMatch m=owned(id,playerId);syncClock(m);
  m.setHomeTeam(r.getHomeTeam().trim());m.setAwayTeam(r.getAwayTeam().trim());
  m.setHomeScore(r.getHomeScore());m.setAwayScore(r.getAwayScore());m.setPeriod(r.getPeriod());
  m.setPeriodSeconds(r.getPeriodSeconds());m.setRemainingSeconds(r.getRemainingSeconds());
  m.setHomeFoulsQ1(r.getHomeFoulsQ1());m.setHomeFoulsQ2(r.getHomeFoulsQ2());m.setHomeFoulsQ3(r.getHomeFoulsQ3());m.setHomeFoulsQ4(r.getHomeFoulsQ4());
  m.setAwayFoulsQ1(r.getAwayFoulsQ1());m.setAwayFoulsQ2(r.getAwayFoulsQ2());m.setAwayFoulsQ3(r.getAwayFoulsQ3());m.setAwayFoulsQ4(r.getAwayFoulsQ4());
  m.setStatus(r.getStatus());return m;
 }
 @Transactional public GameMatch startClock(UUID id,UUID playerId){GameMatch m=owned(id,playerId);syncClock(m);if(!Boolean.TRUE.equals(m.getClockRunning())&&m.getRemainingSeconds()>0){m.setClockRunning(true);m.setClockStartedAt(OffsetDateTime.now());}return m;}
 @Transactional public GameMatch stopClock(UUID id,UUID playerId){GameMatch m=owned(id,playerId);syncClock(m);m.setClockRunning(false);m.setClockStartedAt(null);return m;}
 @Transactional public void delete(UUID id,UUID playerId){matches.delete(owned(id,playerId));}
 private GameMatch owned(UUID id,UUID playerId){return matches.findByIdAndPlayer(id,playerId).orElseThrow(()->new ResourceNotFoundException("Match not found"));}
 private void syncClock(GameMatch m){
  if(Boolean.TRUE.equals(m.getClockRunning())&&m.getClockStartedAt()!=null){
   long elapsed=Math.max(0,Duration.between(m.getClockStartedAt(),OffsetDateTime.now()).getSeconds());
   int remaining=(int)Math.max(0,m.getRemainingSeconds()-elapsed);m.setRemainingSeconds(remaining);
   m.setClockStartedAt(OffsetDateTime.now());
   if(remaining==0){m.setClockRunning(false);m.setClockStartedAt(null);}
  }
 }
}