package com.mvpiq.repositories;

import com.mvpiq.model.TeamMatchCallupPlayer;
import io.quarkus.hibernate.orm.panache.PanacheRepository;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class TeamMatchCallupPlayerRepository implements PanacheRepository<TeamMatchCallupPlayer> {
}
