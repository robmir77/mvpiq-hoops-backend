package com.mvpiq.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;

class UserSerializationTest {
    @Test
    void passwordHashIsNeverSerialized() throws Exception {
        User user = User.builder()
                .username("serialization-test")
                .email("serialization@example.invalid")
                .passwordHash("not-a-real-password-hash")
                .displayName("Serialization Test")
                .build();

        String json = new ObjectMapper().writeValueAsString(user);

        assertFalse(json.contains("passwordHash"));
        assertFalse(json.contains("password_hash"));
        assertFalse(json.contains("not-a-real-password-hash"));
        assertFalse(json.contains("serialization@example.invalid"));
        assertFalse(user.toString().contains("not-a-real-password-hash"));
        assertFalse(user.toString().contains("serialization@example.invalid"));
    }
}
