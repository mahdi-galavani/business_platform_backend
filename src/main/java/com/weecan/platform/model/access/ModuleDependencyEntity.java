package com.weecan.platform.model.access;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.Objects;

/** وابستگی یک ماژول به ماژول دیگر و نوع آن را برای کنترل فعال‌سازی و خاموش‌سازی ثبت می‌کند. */
@Entity(name = "ModuleDependencyEntity")
@Table(name = "module_dependency")
public class ModuleDependencyEntity {
    @EmbeddedId private ModuleDependencyId id;
    @Column(name = "dependency_type", nullable = false, length = 20) private String dependencyType;
    protected ModuleDependencyEntity() { }
    @jakarta.persistence.Embeddable
    public static class ModuleDependencyId implements Serializable {
        @Column(name = "module_key", length = 100) private String moduleKey;
        @Column(name = "dependency_key", length = 100) private String dependencyKey;
        protected ModuleDependencyId() { }
        @Override public boolean equals(Object other) { return other instanceof ModuleDependencyId x
                && Objects.equals(moduleKey, x.moduleKey) && Objects.equals(dependencyKey, x.dependencyKey); }
        @Override public int hashCode() { return Objects.hash(moduleKey, dependencyKey); }
    }
}
