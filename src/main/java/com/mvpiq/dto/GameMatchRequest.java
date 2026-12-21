package com.mvpiq.dto;
import jakarta.validation.constraints.*;
import lombok.*;
@Data @NoArgsConstructor @AllArgsConstructor
public class GameMatchRequest {
 @NotBlank @Size(max=100) private String homeTeam;
 @NotBlank @Size(max=100) private String awayTeam;
 @Min(60) @Max(3600) private Integer periodSeconds=600;
}