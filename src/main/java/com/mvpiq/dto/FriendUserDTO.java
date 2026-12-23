package com.mvpiq.dto;

import lombok.*;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FriendUserDTO {
    private UUID id;
    private String username;
    private String displayName;
    private String avatarUrl;
    private String bio;
    private boolean publicProfile;
    private String relationshipStatus;
    private OffsetDateTime since;
}
