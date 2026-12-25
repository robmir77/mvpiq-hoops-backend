package com.mvpiq.service;

import jakarta.ws.rs.ServiceUnavailableException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EmailDeliveryServiceTest {

    @Test
    void deliveryRemainsDisabledUntilProviderAndVerifiedSenderAreConfigured() {
        EmailDeliveryService service = new EmailDeliveryService();
        service.enabled = false;
        service.from = "disabled@example.invalid";
        service.fromName = "MVPiQ Hoops";
        service.apiKey = "__DISABLED__";

        assertFalse(service.isEnabled());
        assertThrows(ServiceUnavailableException.class, service::requireConfigured);
    }

    @Test
    void deliveryRequiresApiKeyAndNonPlaceholderSender() {
        EmailDeliveryService service = new EmailDeliveryService();
        service.enabled = true;
        service.from = "disabled@example.invalid";
        service.fromName = "MVPiQ Hoops";
        service.apiKey = "configured";

        assertFalse(service.isEnabled());

        service.from = "sender@example.com";
        service.apiKey = "__DISABLED__";
        assertFalse(service.isEnabled());

        service.apiKey = "";
        assertFalse(service.isEnabled());
    }

    @Test
    void deliveryIsEnabledOnlyWhenAllRequiredSettingsArePresent() {
        EmailDeliveryService service = new EmailDeliveryService();
        service.enabled = true;
        service.from = "sender@example.com";
        service.fromName = "MVPiQ Hoops";
        service.apiKey = "configured";

        assertTrue(service.isEnabled());
    }
}
