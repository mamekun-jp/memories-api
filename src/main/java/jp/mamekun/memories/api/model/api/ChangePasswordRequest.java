package jp.mamekun.memories.api.model.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ChangePasswordRequest {

    @NotBlank
    private String currentPassword;

    /** Same rules as a password reset. */
    @NotBlank
    @Size(min = 8, max = 128)
    private String newPassword;
}
