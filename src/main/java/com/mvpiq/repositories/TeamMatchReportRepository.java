package com.mvpiq.repositories;

import com.mvpiq.model.TeamMatchReport;
import io.quarkus.hibernate.orm.panache.PanacheRepository;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class TeamMatchReportRepository implements PanacheRepository<TeamMatchReport> {
}