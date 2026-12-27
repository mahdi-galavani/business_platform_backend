package com.weecan.platform.model.identity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import com.weecan.platform.model.BaseEntity;
import java.time.LocalDate;

/** حساب کاربری سراسری را با نام ورود، هش گذرواژه و وضعیت فعال‌بودن مدل می‌کند. */
@Entity(name = "AppUserEntity")
@Table(name = "app_user", indexes = @Index(name = "uq_app_user_national_id", columnList = "national_id", unique = true))
public class AppUserEntity extends BaseEntity {
    @Id
    @Column(name = "id", length = 36, columnDefinition = "char(36)")
    private String id;

    @Column(name = "username", nullable = false, unique = true, length = 200)
    private String username;

    @Column(name = "first_name", length = 100)
    private String firstName;

    @Column(name = "last_name", length = 100)
    private String lastName;

    @Column(name = "address", length = 500)
    private String address;

    @Column(name = "phone_number", length = 32)
    private String phoneNumber;

    @Column(name = "birth_date")
    private LocalDate birthDate;

    @Column(name = "national_id", length = 10)
    private String nationalId;

    @Column(name = "description", length = 1000)
    private String description;

    @Column(name = "profile_image_url", length = 1000)
    private String profileImageUrl;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    protected AppUserEntity() { }

    public String getId() { return id; }
    public String getUsername() { return username; }
    public String getFirstName() { return firstName; }
    public String getLastName() { return lastName; }
    public String getAddress() { return address; }
    public String getPhoneNumber() { return phoneNumber; }
    public LocalDate getBirthDate() { return birthDate; }
    public String getNationalId() { return nationalId; }
    public String getDescription() { return description; }
    public String getProfileImageUrl() { return profileImageUrl; }
    public boolean isEnabled() { return enabled; }

    public void updateProfile(String firstName, String lastName, String address, String phoneNumber,
            LocalDate birthDate, String nationalId, String description, String profileImageUrl,
            String actorId, String clientIp) {
        this.firstName = firstName;
        this.lastName = lastName;
        this.address = address;
        this.phoneNumber = phoneNumber;
        this.birthDate = birthDate;
        this.nationalId = nationalId;
        this.description = description;
        this.profileImageUrl = profileImageUrl;
        markUpdated(actorId, clientIp);
    }
}
