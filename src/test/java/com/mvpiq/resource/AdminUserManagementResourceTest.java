package com.mvpiq.resource;

import com.mvpiq.enums.UserRole;
import com.mvpiq.model.User;
import com.mvpiq.repositories.UserRepository;
import com.mvpiq.repositories.UserRoleRepository;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.AdminUserManagementService;
import io.quarkus.hibernate.orm.panache.PanacheQuery;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdminUserManagementResourceTest {

    @Test
    @SuppressWarnings("unchecked")
    void roleFilterIsAppliedInDatabaseQueryBeforePagination() {
        AdminUserManagementResource resource = new AdminUserManagementResource();
        resource.service = mock(AdminUserManagementService.class);
        resource.security = mock(RoleBasedSecurityService.class);
        resource.users = mock(UserRepository.class);
        resource.assignments = mock(UserRoleRepository.class);

        PanacheQuery<User> query = mock(PanacheQuery.class);
        when(resource.security.hasRole(UserRole.ADMIN)).thenReturn(true);
        when(resource.users.find(anyString(), any(Object[].class))).thenReturn(query);
        when(query.page(0, 100)).thenReturn(query);
        when(query.list()).thenReturn(List.of());

        resource.listUsers("bob", "ACTIVE", "TRAINER", 100);

        org.mockito.ArgumentCaptor<String> jpql = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.ArgumentCaptor<Object[]> parameters = org.mockito.ArgumentCaptor.forClass(Object[].class);
        verify(resource.users).find(jpql.capture(), parameters.capture());
        assertTrue(jpql.getValue().contains("exists (select assignment.id"));
        assertTrue(jpql.getValue().contains("assignedRole.code) = ?3"));
        org.junit.jupiter.api.Assertions.assertArrayEquals(
                new Object[]{"ACTIVE", "%bob%", "TRAINER"}, parameters.getValue());
    }
}
