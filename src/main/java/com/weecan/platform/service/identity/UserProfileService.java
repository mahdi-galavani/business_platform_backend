package com.weecan.platform.service.identity;

import com.weecan.platform.dao.identity.AppUserRepository;
import com.weecan.platform.dto.identity.UserProfileDto;
import com.weecan.platform.model.identity.AppUserEntity;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserProfileService {
    private final AppUserRepository users;

    public UserProfileService(AppUserRepository users) {
        this.users = users;
    }

    @Transactional(readOnly = true)
    public UserProfileDto read(UUID userId) {
        return toDto(find(userId));
    }

    @Transactional
    public UserProfileDto update(UUID userId, UserProfileDto profile, String clientIp) {
        if (profile == null || blank(profile.firstName()) || blank(profile.lastName())
                || profile.firstName().length() > 100 || profile.lastName().length() > 100
                || length(profile.address()) > 500 || length(profile.phoneNumber()) > 32
                || length(profile.description()) > 1000 || length(profile.profileImageUrl()) > 1000
                || profile.birthDate() != null && profile.birthDate().isAfter(LocalDate.now())
                || profile.nationalId() != null && !profile.nationalId().matches("[0-9]{10}")) {
            throw new IllegalArgumentException("Invalid user profile");
        }
        AppUserEntity user = find(userId);
        user.updateProfile(profile.firstName().trim(), profile.lastName().trim(), trim(profile.address()),
                trim(profile.phoneNumber()), profile.birthDate(), trim(profile.nationalId()),
                trim(profile.description()), trim(profile.profileImageUrl()), userId.toString(), clientIp);
        return toDto(users.save(user));
    }

    private AppUserEntity find(UUID id) {
        return users.findById(id.toString()).orElseThrow(() -> new IllegalArgumentException("User not found"));
    }

    private static UserProfileDto toDto(AppUserEntity user) {
        return new UserProfileDto(user.getFirstName(), user.getLastName(), user.getAddress(),
                user.getPhoneNumber(), user.getBirthDate(), user.getNationalId(), user.getDescription(),
                user.getProfileImageUrl(), user.isEnabled());
    }

    private static boolean blank(String value) { return value == null || value.isBlank(); }
    private static int length(String value) { return value == null ? 0 : value.length(); }
    private static String trim(String value) { return value == null ? null : value.trim(); }
}
