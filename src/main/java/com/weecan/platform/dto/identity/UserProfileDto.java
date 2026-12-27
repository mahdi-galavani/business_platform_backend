package com.weecan.platform.dto.identity;

import java.time.LocalDate;

public record UserProfileDto(String firstName, String lastName, String address, String phoneNumber,
        LocalDate birthDate, String nationalId, String description, String profileImageUrl, boolean enabled) { }
