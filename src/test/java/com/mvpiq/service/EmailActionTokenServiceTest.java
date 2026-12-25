package com.mvpiq.service;

import com.mvpiq.model.EmailActionToken;
import com.mvpiq.model.User;
import com.mvpiq.repositories.EmailActionTokenRepository;
import com.mvpiq.security.PasswordUtils;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EmailActionTokenServiceTest {
    @Test
    void consumesOnlyMatchingEightDigitUnexpiredCodeAndMarksItConsumed() {
        EmailActionTokenRepository repository = mock(EmailActionTokenRepository.class);
        EmailActionTokenService service = new EmailActionTokenService();
        service.repository = repository;
        User user = new User();
        user.setId(UUID.randomUUID());
        EmailActionToken token = EmailActionToken.builder()
                .user(user).purpose(EmailActionTokenService.EMAIL_VERIFICATION)
                .tokenHash(PasswordUtils.hashWithSaltString("12345678")).expiresAt(OffsetDateTime.now().plusMinutes(10)).build();
        when(repository.findValid(eq(user.getId()), eq(EmailActionTokenService.EMAIL_VERIFICATION), any())).thenReturn(token);

        assertTrue(service.consume(user, EmailActionTokenService.EMAIL_VERIFICATION, "12345678"));
        assertNotNull(token.getConsumedAt());
        verify(repository).findValid(eq(user.getId()), eq(EmailActionTokenService.EMAIL_VERIFICATION), any());
    }

    @Test
    void rejectsWellFormedButIncorrectCodeWithoutConsumingToken() {
        EmailActionTokenRepository repository = mock(EmailActionTokenRepository.class);
        EmailActionTokenService service = new EmailActionTokenService();
        service.repository = repository;
        User user = new User();
        user.setId(UUID.randomUUID());
        EmailActionToken token = EmailActionToken.builder()
                .user(user).purpose(EmailActionTokenService.EMAIL_VERIFICATION)
                .tokenHash(PasswordUtils.hashWithSaltString("12345678"))
                .expiresAt(OffsetDateTime.now().plusMinutes(10)).build();
        when(repository.findValid(eq(user.getId()), eq(EmailActionTokenService.EMAIL_VERIFICATION), any())).thenReturn(token);

        assertFalse(service.consume(user, EmailActionTokenService.EMAIL_VERIFICATION, "87654321"));
        assertNull(token.getConsumedAt());
    }

    @Test
    void rejectsMalformedCodeWithoutRepositoryLookup() {
        EmailActionTokenRepository repository = mock(EmailActionTokenRepository.class);
        EmailActionTokenService service = new EmailActionTokenService();
        service.repository = repository;
        User user = new User();
        user.setId(UUID.randomUUID());

        assertFalse(service.consume(user, EmailActionTokenService.EMAIL_VERIFICATION, "1234"));
        verifyNoInteractions(repository);
    }
}
