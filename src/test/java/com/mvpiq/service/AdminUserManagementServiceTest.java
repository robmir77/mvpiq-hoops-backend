package com.mvpiq.service;

import com.mvpiq.enums.UserRole;
import com.mvpiq.model.AdminAuditLog;
import com.mvpiq.model.Role;
import com.mvpiq.model.User;
import com.mvpiq.model.UserRoleAssignment;
import com.mvpiq.repositories.AdminAuditLogRepository;
import com.mvpiq.repositories.RoleRepository;
import com.mvpiq.repositories.UserRepository;
import com.mvpiq.repositories.UserRoleRepository;
import io.quarkus.hibernate.orm.panache.PanacheQuery;
import jakarta.persistence.LockModeType;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ClientErrorException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AdminUserManagementServiceTest {

    @Test
    void rejectsInvalidReasonBeforeAccessingRepositories() {
        AdminUserManagementService service = service();

        assertThrows(BadRequestException.class,
                () -> service.changeStatus(UUID.randomUUID(), UUID.randomUUID(), "SUSPENDED", "no"));

        verifyNoInteractions(service.users, service.roles, service.assignments, service.audit);
    }

    @Test
    void suspendsActiveUserAndWritesAuditRecord() {
        AdminUserManagementService service = service();
        UUID actorId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        User actor = activeUser(actorId);
        User target = activeUser(targetId);
        stubAdmin(service, actor);

        when(service.assignments.findByUserId(targetId)).thenReturn(List.of());
        when(service.users.findById(targetId, LockModeType.PESSIMISTIC_WRITE)).thenReturn(target);

        User changed = service.changeStatus(actorId, targetId, "SUSPENDED", "Support requested suspension");

        assertSame(target, changed);
        assertEquals("SUSPENDED", target.getStatus());

        ArgumentCaptor<AdminAuditLog> audit = ArgumentCaptor.forClass(AdminAuditLog.class);
        verify(service.audit).persist(audit.capture());
        assertEquals("USER_STATUS_CHANGED", audit.getValue().getActionCode());
        assertEquals("ACTIVE", audit.getValue().getPreviousValue());
        assertEquals("SUSPENDED", audit.getValue().getNewValue());
        assertEquals("Support requested suspension", audit.getValue().getReason());
        assertSame(actor, audit.getValue().getActor());
        assertSame(target, audit.getValue().getTarget());
    }

    @Test
    void ordinaryAdminApiCannotAssignAdminRole() {
        AdminUserManagementService service = service();
        UUID actorId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        User actor = activeUser(actorId);
        User target = activeUser(targetId);
        stubAdmin(service, actor);
        when(service.users.findById(targetId, LockModeType.PESSIMISTIC_WRITE)).thenReturn(target);

        assertThrows(BadRequestException.class,
                () -> service.assignRole(actorId, targetId, "ADMIN", "Role assignment test"));

        verify(service.roles, never()).findByCode("ADMIN");
        verify(service.audit, never()).persist(any(AdminAuditLog.class));
    }

    @Test
    void cannotRevokeTheOnlyRoleAssignedToAnAccount() {
        AdminUserManagementService service = service();
        UUID actorId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        User actor = activeUser(actorId);
        User target = activeUser(targetId);
        stubAdmin(service, actor);

        Role trainer = Role.builder().id(UUID.randomUUID()).code(UserRole.TRAINER.name()).name("Trainer").build();
        UserRoleAssignment assignment = UserRoleAssignment.builder().user(target).role(trainer).build();
        when(service.users.findById(targetId, LockModeType.PESSIMISTIC_WRITE)).thenReturn(target);
        when(service.roles.findByCode("TRAINER")).thenReturn(Optional.of(trainer));
        when(service.assignments.findByUserIdAndRoleId(targetId, trainer.getId())).thenReturn(assignment);
        when(service.assignments.findByUserId(targetId)).thenReturn(List.of(assignment));

        assertThrows(ClientErrorException.class,
                () -> service.revokeRole(actorId, targetId, "TRAINER", "Last role protection test"));

        verify(service.assignments, never()).delete(assignment);
        verify(service.audit, never()).persist(any(AdminAuditLog.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void activeAdminLockQueryUsesDeterministicOrderWithoutDistinct() {
        AdminUserManagementService service = service();
        UUID actorId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        User actor = activeUser(actorId);
        User target = activeUser(targetId);
        stubAdmin(service, actor);

        Role adminRole = Role.builder().id(UUID.randomUUID()).code(UserRole.ADMIN.name()).name("Admin").build();
        UserRoleAssignment targetAdminAssignment = UserRoleAssignment.builder().user(target).role(adminRole).build();
        when(service.assignments.findByUserId(targetId)).thenReturn(List.of(targetAdminAssignment));
        when(service.users.findById(targetId, LockModeType.PESSIMISTIC_WRITE)).thenReturn(target);

        PanacheQuery<User> query = mock(PanacheQuery.class);
        when(service.users.find(anyString(), any(Object[].class))).thenReturn(query);
        when(query.withLock(LockModeType.PESSIMISTIC_WRITE)).thenReturn(query);
        when(query.list()).thenReturn(List.of(actor, target));

        service.changeStatus(actorId, targetId, "SUSPENDED", "Concurrent admin lock test");

        ArgumentCaptor<String> jpql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> parameters = ArgumentCaptor.forClass(Object[].class);
        verify(service.users).find(jpql.capture(), parameters.capture());
        assertArrayEquals(new Object[]{"ADMIN", "ACTIVE"}, parameters.getValue());
        assertFalse(jpql.getValue().toLowerCase().contains("distinct"));
        assertTrue(jpql.getValue().contains("order by u.id"));
        assertEquals("SUSPENDED", target.getStatus());
    }

    private AdminUserManagementService service() {
        AdminUserManagementService service = new AdminUserManagementService();
        service.users = mock(UserRepository.class);
        service.roles = mock(RoleRepository.class);
        service.assignments = mock(UserRoleRepository.class);
        service.audit = mock(AdminAuditLogRepository.class);
        return service;
    }

    private User activeUser(UUID id) {
        return User.builder().id(id).username("test-user").email("test@example.invalid").status("ACTIVE").build();
    }

    private void stubAdmin(AdminUserManagementService service, User actor) {
        Role adminRole = Role.builder().id(UUID.randomUUID()).code(UserRole.ADMIN.name()).name("Admin").build();
        UserRoleAssignment adminAssignment = UserRoleAssignment.builder().user(actor).role(adminRole).build();
        when(service.users.findById(actor.getId())).thenReturn(actor);
        when(service.assignments.findByUserId(actor.getId())).thenReturn(List.of(adminAssignment));
    }
}
