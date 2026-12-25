package com.mvpiq.dto;

import com.mvpiq.enums.UserRole;
import lombok.*;
import java.time.LocalDate;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RegisterDTO {
    @NotBlank(message = "Username is required")
    @Size(min = 3, max = 30, message = "Username must contain 3 to 30 characters")
    @Pattern(regexp = "^[A-Za-z0-9._-]+$", message = "Username contains unsupported characters")
    private String username;

    @NotBlank(message = "Email is required")
    @Email(message = "Email address is invalid")
    @Size(max = 100, message = "Email must not exceed 100 characters")
    private String email;

    @NotBlank(message = "Password is required")
    @Size(min = 8, max = 128, message = "Password must contain 8 to 128 characters")
    private String password;

    private UserRole role; // opzionale, default a PLAYER

    @Size(max = 100, message = "Display name must not exceed 100 characters")
    private String displayName;

    @NotNull(message = "Birth date is required")
    @PastOrPresent(message = "Birth date cannot be in the future")
    private LocalDate birthDate;
}