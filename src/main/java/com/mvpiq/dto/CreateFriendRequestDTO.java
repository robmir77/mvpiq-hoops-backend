package com.mvpiq.dto;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Data
@NoArgsConstructor
public class CreateFriendRequestDTO {
    private UUID targetUserId;
}
