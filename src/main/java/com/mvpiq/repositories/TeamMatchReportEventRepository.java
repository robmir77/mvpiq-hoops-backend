package com.mvpiq.repositories;

import com.mvpiq.model.TeamMatchReportEvent;
import io.quarkus.hibernate.orm.panache.PanacheRepository;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class TeamMatchReportEventRepository implements PanacheRepository<TeamMatchReportEvent> {
    public List<TeamMatchReportEvent> findByReport(UUID reportId) {
        return find("report.id = ?1 order by createdAt asc", reportId).list();
    }
}