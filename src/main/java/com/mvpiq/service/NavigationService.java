package com.mvpiq.service;

import com.mvpiq.enums.UserRole;
import com.mvpiq.model.NavigationSection;
import com.mvpiq.repositories.RolePermissionRepository;
import com.mvpiq.security.RoleBasedSecurityService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.NotFoundException;
import lombok.extern.slf4j.Slf4j;

import java.util.*;
import java.util.stream.Collectors;

@ApplicationScoped
@Slf4j
public class NavigationService {

    @Inject
    RolePermissionRepository permissionRepository;

    @Inject
    RoleBasedSecurityService securityService;

    /** Returns only the sections belonging to the explicitly selected, assigned role. */
    public List<NavigationItem> getAccessibleSections(UserRole activeRole) {
        if (securityService.isAnonymous()) {
            return Collections.emptyList();
        }
        if (activeRole == null || !securityService.hasAssignedRole(activeRole)) {
            throw new ForbiddenException("The selected role is not assigned to the current account");
        }

        return permissionRepository.findAccessibleSectionsByRole(activeRole).stream()
                .map(section -> createNavigationItem(section, activeRole))
                .collect(Collectors.toList());
    }

    /** A section access check is evaluated only in the selected role context. */
    public boolean canAccessSection(String sectionKey, UserRole activeRole) {
        if (securityService.isAnonymous()
                || activeRole == null
                || !securityService.hasAssignedRole(activeRole)) {
            return false;
        }
        if (activeRole == UserRole.ADMIN) {
            return true;
        }
        return permissionRepository.findAccessibleSectionsByRole(activeRole).stream()
                .anyMatch(section -> section.getSectionKey().equals(sectionKey));
    }

    /** Admin-only catalogue; the resource also enforces @RolesAllowed("ADMIN"). */
    public List<NavigationItem> getAllSections() {
        List<NavigationSection> allSections = permissionRepository.findAll().stream()
                .map(rp -> rp.getSection())
                .filter(Objects::nonNull)
                .distinct()
                .sorted(Comparator.comparing(NavigationSection::getSortOrder).thenComparing(NavigationSection::getTitle))
                .collect(Collectors.toList());

        return allSections.stream()
                .map(section -> createNavigationItem(section, null))
                .collect(Collectors.toList());
    }

    private NavigationItem createNavigationItem(NavigationSection section, UserRole activeRole) {
        boolean accessible = activeRole != null && canAccessSection(section.getSectionKey(), activeRole);
        return NavigationItem.builder()
                .id(section.getSectionKey())
                .title(section.getTitle())
                .description(section.getDescription())
                .icon(section.getIcon())
                .iconColor(section.getIconColor())
                .accessible(accessible)
                .sortOrder(section.getSortOrder())
                .build();
    }

    @lombok.Builder
    @lombok.Data
    public static class NavigationItem {
        private String id;
        private String title;
        private String description;
        private String icon;
        private String iconColor;
        private Boolean accessible;
        private Integer sortOrder;
    }
}
