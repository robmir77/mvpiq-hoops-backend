package com.mvpiq.dto;

import lombok.Data;

@Data
public class MediaUpdateRequestDTO {
    private String title;
    private String description;
    private String visibility;
}
