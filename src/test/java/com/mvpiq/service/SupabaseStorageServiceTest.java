package com.mvpiq.service;

import org.junit.jupiter.api.Test;

import java.net.http.HttpRequest;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SupabaseStorageServiceTest {

    @Test
    void legacyServiceRoleIsSentAsApiKeyAndBearerToken() {
        assertRequestHeaders(
                "eyJlegacy-service-role-test",
                "Bearer eyJlegacy-service-role-test");
    }

    @Test
    void newSecretKeyIsSentOnlyAsApiKey() {
        assertRequestHeaders("sb_secret_test_value", null);
    }

    @Test
    void missingSecretKeyPreventsStorageRequests() {
        SupabaseStorageService service = new SupabaseStorageService();
        service.secretKey = Optional.empty();

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> service.authorizedRequest("http://localhost/storage-test"));

        assertEquals(
                "Supabase Storage is not configured. Set SUPABASE_SECRET_KEY before using Storage operations.",
                exception.getMessage());
    }

    private void assertRequestHeaders(String key, String expectedAuthorization) {
        SupabaseStorageService service = new SupabaseStorageService();
        service.secretKey = Optional.of(key);

        HttpRequest request = service.authorizedRequest("http://localhost/storage-test").build();

        assertEquals(key, request.headers().firstValue("apikey").orElse(null));
        assertEquals(expectedAuthorization, request.headers().firstValue("Authorization").orElse(null));
    }
}
