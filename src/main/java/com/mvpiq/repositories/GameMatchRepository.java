package com.mvpiq.repositories;
import com.mvpiq.model.GameMatch;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.*;
@ApplicationScoped
public class GameMatchRepository implements PanacheRepositoryBase<GameMatch,UUID>{
 public List<GameMatch> findByPlayer(UUID playerId){return find("player.id = ?1 order by createdAt desc",playerId).list();}
 public Optional<GameMatch> findByIdAndPlayer(UUID id,UUID playerId){return find("id = ?1 and player.id = ?2",id,playerId).firstResultOptional();}
}