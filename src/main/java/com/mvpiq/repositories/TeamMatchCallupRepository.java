package com.mvpiq.repositories;

import com.mvpiq.model.TeamMatchCallup;
import io.quarkus.hibernate.orm.panache.PanacheRepository;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class TeamMatchCallupRepository implements PanacheRepository<TeamMatchCallup> {
}
