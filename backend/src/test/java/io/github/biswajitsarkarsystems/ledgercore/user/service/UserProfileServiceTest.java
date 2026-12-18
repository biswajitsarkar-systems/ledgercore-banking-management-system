package io.github.biswajitsarkarsystems.ledgercore.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import io.github.biswajitsarkarsystems.ledgercore.common.exception.ConflictException;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import io.github.biswajitsarkarsystems.ledgercore.user.dto.UserProfileDtos.UpdateProfileRequest;
import io.github.biswajitsarkarsystems.ledgercore.user.dto.UserProfileDtos.UserProfileResponse;
import io.github.biswajitsarkarsystems.ledgercore.user.repository.UserRepository;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class UserProfileServiceTest {

    @Mock
    private UserRepository userRepository;

    private UserProfileService userProfileService;
    private User activeUser;

    @BeforeEach
    void setUp() {
        userProfileService = new UserProfileService(userRepository);
        activeUser = new User("biswajit", "old@example.com", "hash", "Old Name", UserRole.CUSTOMER, true);
        ReflectionTestUtils.setField(activeUser, "id", 10L);
    }

    @Test
    void updatesFullNameAndEmailSuccessfully() {
        when(userRepository.findById(10L)).thenReturn(Optional.of(activeUser));
        when(userRepository.existsByEmailIgnoreCase("new@example.com")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        UserProfileResponse response = userProfileService.updateProfile(
                10L, new UpdateProfileRequest("  Biswajit Sarkar ", " NEW@Example.com "));

        assertThat(response.fullName()).isEqualTo("Biswajit Sarkar");
        assertThat(response.email()).isEqualTo("new@example.com");
        assertThat(response.role()).isEqualTo(UserRole.CUSTOMER);
    }

    @Test
    void rejectsDuplicateEmailOnProfileUpdate() {
        when(userRepository.findById(10L)).thenReturn(Optional.of(activeUser));
        when(userRepository.existsByEmailIgnoreCase("taken@example.com")).thenReturn(true);

        assertThatThrownBy(() -> userProfileService.updateProfile(
                10L, new UpdateProfileRequest(null, "taken@example.com")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Email");
    }

    @Test
    void rejectsEmptyUpdatePayload() {
        assertThatThrownBy(() -> userProfileService.updateProfile(
                10L, new UpdateProfileRequest(null, null)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}