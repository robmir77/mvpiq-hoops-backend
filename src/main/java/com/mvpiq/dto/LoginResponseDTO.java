package com.mvpiq.dto;

import com.mvpiq.enums.UserRole;
import lombok.*;

import java.util.List;
import java.util.UUID;

@Getter
@Setter
@AllArgsConstructor
@Builder
public class LoginResponseDTO {

    private String token;
    private UUID id;
    private String username;
    private String email;
    private String displayName;
    /** Legacy primary role retained for older clients. */
    private UserRole role;
    /** All active roles assigned to the account in the RBAC database. */
    private List<UserRole> roles;
    /** Initial UI context; changing it never grants backend permissions. */
    private UserRole activeRole;
    private Boolean verified;
    private Boolean hasGoals;
}
