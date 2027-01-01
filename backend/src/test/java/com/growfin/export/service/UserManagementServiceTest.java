package com.growfin.export.service;

import com.growfin.export.api.ApiException;
import com.growfin.export.dto.CreateUserRequest;
import com.growfin.export.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserManagementServiceTest {

    @Mock
    private AppUserRepository userRepository;

    private UserManagementService service;

    @BeforeEach
    void setUp() {
        service = new UserManagementService(userRepository, new BCryptPasswordEncoder());
    }

    @Test
    void listAndCreateUsersWork() {
        var now = OffsetDateTime.now();
        when(userRepository.listAll()).thenReturn(List.of(
                new AppUserRepository.Row(1L, "demo-user", "hash", "ADMIN", now),
                new AppUserRepository.Row(2L, "emp-1", "hash", "VIEWER", now)
        ));
        assertThat(service.listUsers()).hasSize(2);

        when(userRepository.insert(eq("emp-2"), anyString(), eq("VIEWER")))
                .thenReturn(new AppUserRepository.Row(3L, "emp-2", "hash", "VIEWER", now));

        var created = service.createUser(new CreateUserRequest(" emp-2 ", "secret123", "VIEWER"));
        assertThat(created.username()).isEqualTo("emp-2");
        assertThat(created.role()).isEqualTo("VIEWER");
    }

    @Test
    void createRejectsDuplicateUsernameWith409() {
        when(userRepository.insert(eq("dup"), anyString(), eq("VIEWER")))
                .thenThrow(new DuplicateKeyException("duplicate"));

        assertThatThrownBy(() -> service.createUser(new CreateUserRequest("dup", "secret123", "VIEWER")))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getStatus())
                .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void deleteRejectsSelfOrMissingUserAndDeletesOthers() {
        assertThatThrownBy(() -> service.deleteUser("demo-user", "demo-user"))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getStatus())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        when(userRepository.deleteByUsername("missing")).thenReturn(false);
        assertThatThrownBy(() -> service.deleteUser("missing", "demo-user"))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getStatus())
                .isEqualTo(HttpStatus.NOT_FOUND);

        when(userRepository.deleteByUsername("emp-1")).thenReturn(true);
        service.deleteUser("emp-1", "demo-user");
        verify(userRepository).deleteByUsername("emp-1");
    }
}
