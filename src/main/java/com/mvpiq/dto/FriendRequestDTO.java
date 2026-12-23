package com.mvpiq.dto;

import lombok.*;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FriendRequestDTO {
    private UUID requestId;
    private UUID userId;
    private String username;
    private String displayName;
    private String avatarUrl;
    private OffsetDateTime createdAt;
}
