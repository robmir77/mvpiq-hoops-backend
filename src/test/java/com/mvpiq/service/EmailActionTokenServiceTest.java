package com.mvpiq.service;

import com.mvpiq.model.EmailActionToken;
import com.mvpiq.model.User;
import com.mvpiq.repositories.EmailActionTokenRepository;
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
                .tokenHash("hash").expiresAt(OffsetDateTime.now().plusMinutes(10)).build();
        when(repository.findValid(eq(user.getId()), eq(EmailActionTokenService.EMAIL_VERIFICATION),
                anyString(), any())).thenReturn(token);

        assertTrue(service.consume(user, EmailActionTokenService.EMAIL_VERIFICATION, "12345678"));
        assertNotNull(token.getConsumedAt());
        verify(repository).findValid(eq(user.getId()), eq(EmailActionTokenService.EMAIL_VERIFICATION),
                eq(EmailActionTokenService.hash("12345678")), any());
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
