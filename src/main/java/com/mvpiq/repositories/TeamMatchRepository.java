package com.mvpiq.repositories;

import com.mvpiq.model.TeamMatch;
import io.quarkus.hibernate.orm.panache.PanacheRepository;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class TeamMatchRepository implements PanacheRepository<TeamMatch> {
}
