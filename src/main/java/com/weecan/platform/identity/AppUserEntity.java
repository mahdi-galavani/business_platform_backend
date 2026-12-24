package com.weecan.platform.identity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** حساب کاربری سراسری را با نام ورود، هش گذرواژه و وضعیت فعال‌بودن مدل می‌کند. */
@Entity(name = "AppUserEntity")
@Table(name = "app_user")
public class AppUserEntity {
    @Id
    @Column(name = "id", length = 36, columnDefinition = "char(36)")
    private String id;

    @Column(name = "username", nullable = false, unique = true, length = 200)
    private String username;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    protected AppUserEntity() { }
}
