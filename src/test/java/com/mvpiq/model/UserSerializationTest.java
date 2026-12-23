package com.mvpiq.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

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
    @Test
    void privateAthleteMeasurementsAreNotSerializedThroughNestedEntities() throws Exception {
        Player player = new Player();
        player.setUsername("private-player");
        player.setEmail("private-player@example.invalid");
        player.setBirthDate(LocalDate.of(2000, 1, 1));
        player.setHeightCm((short) 190);
        player.setWeightKg((short) 85);
        player.setCity("Private City");

        String json = new ObjectMapper().writeValueAsString(player);

        assertFalse(json.contains("private-player@example.invalid"));
        assertFalse(json.contains("birthDate"));
        assertFalse(json.contains("heightCm"));
        assertFalse(json.contains("weightKg"));
        assertFalse(json.contains("Private City"));
    }

}
