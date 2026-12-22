package com.famcura.service.settings;

import com.famcura.dto.settings.ChangePasswordRequest;
import com.famcura.dto.settings.UpdatePreferencesRequest;
import com.famcura.dto.settings.UpdateProfileRequest;
import com.famcura.dto.settings.UserSettingsResponse;
import com.famcura.entity.User;
import com.famcura.entity.UserSettings;
import com.famcura.exception.BadRequestException;
import com.famcura.exception.ResourceNotFoundException;
import com.famcura.repository.RefreshTokenRepository;
import com.famcura.repository.UserRepository;
import com.famcura.repository.UserSettingsRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Manages authenticated user profile updates, notification/theme/privacy preferences,
 * and secure BCrypt password changes.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserSettingsService {

    private final UserRepository userRepository;
    private final UserSettingsRepository userSettingsRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;

    @Transactional
    public UserSettingsResponse getSettings(Long currentUserId) {
        User user = findUser(currentUserId);
        UserSettings settings = getOrCreateSettings(user);
        return UserSettingsResponse.from(user, settings);
    }

    @Transactional
    public UserSettingsResponse updateProfile(Long currentUserId, UpdateProfileRequest request) {
        User user = findUser(currentUserId);
        user.setFullName(request.fullName().trim());
        user.setPhoneNumber(StringUtils.hasText(request.phoneNumber()) ? request.phoneNumber().trim() : null);
        user.setProfileImageUrl(StringUtils.hasText(request.profileImageUrl()) ? request.profileImageUrl().trim() : null);
        User savedUser = userRepository.save(user);

        UserSettings settings = getOrCreateSettings(savedUser);
        log.info("Updated profile for userId={}", currentUserId);
        return UserSettingsResponse.from(savedUser, settings);
    }

    @Transactional
    public UserSettingsResponse updatePreferences(Long currentUserId, UpdatePreferencesRequest request) {
        User user = findUser(currentUserId);
        UserSettings settings = getOrCreateSettings(user);

        settings.setEmailNotificationsEnabled(request.emailNotificationsEnabled());
        settings.setMedicationRemindersEnabled(request.medicationRemindersEnabled());
        settings.setAppointmentRemindersEnabled(request.appointmentRemindersEnabled());
        settings.setThemePreference(request.themePreference());
        settings.setRequireAiConfirmation(request.requireAiConfirmation());
        settings.setShareSummaryWithCaregivers(request.shareSummaryWithCaregivers());
        settings.setAnalyticsOptIn(request.analyticsOptIn());

        UserSettings saved = userSettingsRepository.save(settings);
        log.info("Updated preferences for userId={} theme={}", currentUserId, saved.getThemePreference());
        return UserSettingsResponse.from(user, saved);
    }

    @Transactional
    public void changePassword(Long currentUserId, ChangePasswordRequest request) {
        User user = findUser(currentUserId);

        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new BadRequestException("Current password is incorrect");
        }
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new BadRequestException("New password must be different from your current password");
        }

        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);

        // Invalidate existing refresh tokens so old sessions must re-authenticate.
        int revoked = refreshTokenRepository.revokeAllActiveByUser(user);
        log.info("Changed password for userId={}; revoked {} active refresh token(s)", currentUserId, revoked);
    }

    private User findUser(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Authenticated user not found"));
    }

    private UserSettings getOrCreateSettings(User user) {
        return userSettingsRepository.findByUserId(user.getId())
                .orElseGet(() -> userSettingsRepository.save(
                        UserSettings.builder()
                                .user(user)
                                .build()
                ));
    }
}
