package com.weecan.platform.model.access;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** کاتالوگ ماژول‌های شناخته‌شده پلتفرم، نسخه قرارداد و وضعیت فعال‌بودن آن‌ها را نگه می‌دارد. */
@Entity(name = "PlatformModuleEntity")
@Table(name = "platform_module")
public class PlatformModuleEntity {
    @Id @Column(name = "module_key", length = 100)
    private String moduleKey;
    @Column(name = "contract_version", nullable = false, length = 32)
    private String contractVersion;
    @Column(name = "status", nullable = false, length = 20)
    private String status;
    @Column(name = "description", nullable = false, length = 500)
    private String description;
    protected PlatformModuleEntity() { }
}
