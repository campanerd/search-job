package br.com.searchjob.auth.dto;

import br.com.searchjob.user.enums.Role;
import jakarta.validation.constraints.NotNull;

public record RoleRequest(@NotNull Role role) {
}
