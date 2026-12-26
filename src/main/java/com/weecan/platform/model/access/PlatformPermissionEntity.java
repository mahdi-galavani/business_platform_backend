package com.weecan.platform.model.access;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** نمایش مجوزهای قابل اعطای پلتفرم را نگه می‌دارد و هر مجوز را به ماژول مالک آن پیوند می‌دهد. */
@Entity(name = "PlatformPermissionEntity")
@Table(name = "platform_permission")
public class PlatformPermissionEntity {
    @Id @Column(name = "permission_key", length = 150)
    private String permissionKey;
    @Column(name = "module_key", nullable = false, length = 100)
    private String moduleKey;
    @Column(name = "description", nullable = false, length = 500)
    private String description;
    @Column(name = "status", nullable = false, length = 20)
    private String status;
    protected PlatformPermissionEntity() { }
}
