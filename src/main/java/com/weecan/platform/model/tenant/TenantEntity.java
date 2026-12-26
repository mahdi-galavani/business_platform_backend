package com.weecan.platform.model.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** مرز پایدار هر مشتری را با شناسه و وضعیت tenant مدل می‌کند. */
@Entity(name = "TenantEntity")
@Table(name = "tenant")
public class TenantEntity {
    @Id
    @Column(name = "id", length = 36, columnDefinition = "char(36)")
    private String id;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    protected TenantEntity() { }
}
