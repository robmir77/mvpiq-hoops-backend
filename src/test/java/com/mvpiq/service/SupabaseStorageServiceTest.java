package com.mvpiq.service;

import org.junit.jupiter.api.Test;

import java.net.http.HttpRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;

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

    private void assertRequestHeaders(String key, String expectedAuthorization) {
        SupabaseStorageService service = new SupabaseStorageService();
        service.secretKey = key;

        HttpRequest request = service.authorizedRequest("http://localhost/storage-test").build();

        assertEquals(key, request.headers().firstValue("apikey").orElse(null));
        assertEquals(expectedAuthorization, request.headers().firstValue("Authorization").orElse(null));
    }
}
