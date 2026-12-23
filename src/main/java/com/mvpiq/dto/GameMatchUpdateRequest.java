package com.mvpiq.dto;
import jakarta.validation.constraints.*;
import lombok.*;
@Data @NoArgsConstructor @AllArgsConstructor
public class GameMatchUpdateRequest {
 @NotBlank @Size(max=100) private String homeTeam;
 @NotBlank @Size(max=100) private String awayTeam;
 @Min(0) private Integer homeScore;
 @Min(0) private Integer awayScore;
 @Min(1) @Max(4) private Integer period;
 @Min(60) @Max(3600) private Integer periodSeconds;
 @Min(0) private Integer remainingSeconds;
 @Min(0) private Integer homeFoulsQ1,homeFoulsQ2,homeFoulsQ3,homeFoulsQ4;
 @Min(0) private Integer awayFoulsQ1,awayFoulsQ2,awayFoulsQ3,awayFoulsQ4;
 @NotBlank private String status;
}