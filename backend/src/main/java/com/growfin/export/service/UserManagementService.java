package com.growfin.export.service;

import com.growfin.export.api.ApiException;
import com.growfin.export.api.FieldError;
import com.growfin.export.dto.CreateUserRequest;
import com.growfin.export.dto.UserResponse;
import com.growfin.export.repository.AppUserRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class UserManagementService {

    private final AppUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserManagementService(AppUserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public List<UserResponse> listUsers() {
        return userRepository.listAll().stream()
                .map(UserManagementService::toResponse)
                .toList();
    }

    public UserResponse createUser(CreateUserRequest request) {
        String username = request.username().trim();
        String hash = passwordEncoder.encode(request.password());
        try {
            var created = userRepository.insert(username, hash, request.role());
            return toResponse(created);
        } catch (DuplicateKeyException e) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "USER_EXISTS",
                    "Username already exists",
                    List.of(new FieldError("username", "already exists"))
            );
        }
    }

    public void deleteUser(String username, String currentAdmin) {
        String normalized = username.trim();
        if (normalized.equals(currentAdmin)) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_FAILED",
                    "Cannot delete the currently logged-in user",
                    List.of(new FieldError("username", "cannot delete self"))
            );
        }
        if (!userRepository.deleteByUsername(normalized)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "User not found");
        }
    }

    private static UserResponse toResponse(AppUserRepository.Row row) {
        return new UserResponse(row.id(), row.username(), row.role(), row.createdAt());
    }
}
