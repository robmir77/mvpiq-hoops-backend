package com.mvpiq.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;

class UserPrivacyDefaultsTest {
    @Test
    void newUsersArePrivateByDefault() {
        assertFalse(User.builder().build().getPublicProfile());
        assertFalse(new User().getPublicProfile());
    }
}
