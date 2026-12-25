package com.mvpiq.repositories;

import com.mvpiq.model.AdminAuditLog;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class AdminAuditLogRepository implements PanacheRepositoryBase<AdminAuditLog, UUID> {
    public List<AdminAuditLog> latest(int limit) {
        return find("order by createdAt desc").page(0, Math.max(1, Math.min(limit, 200))).list();
    }
}
