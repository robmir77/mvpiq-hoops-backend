package com.mvpiq.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class PasswordResetRequestDTO {
    @NotBlank @Email @Size(max = 100)
    private String email;

    @NotBlank @Pattern(regexp = "^\\d{8}$")
    private String code;

    @NotBlank @Size(min = 8, max = 128)
    private String newPassword;
}
