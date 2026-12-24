package com.weecan.platform.access;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** داده‌های پایه ماژول‌ها، وابستگی‌ها و مجوزها را هنگام راه‌اندازی به‌شکل تکرارپذیر آماده می‌کند. */
@Component
public class RegistryDataInitializer implements ApplicationRunner {
    @PersistenceContext
    private EntityManager entityManager;

    private static final List<String[]> MODULES = List.of(
            new String[]{"tenant", "Tenant lifecycle and profile"},
            new String[]{"identity", "Identity and access management"},
            new String[]{"audit", "Audit and security records"},
            new String[]{"settings", "Tenant localization and settings"},
            new String[]{"partner", "Business partner records"},
            new String[]{"cms", "Public website and content management"},
            new String[]{"academy", "Courses, classes and enrollments"},
            new String[]{"lms", "Private learning content"},
            new String[]{"commerce", "Catalog, cart and sales orders"},
            new String[]{"inventory", "Stock and movement management"},
            new String[]{"purchasing", "Supplier purchasing and receipts"},
            new String[]{"finance", "Payment and financial operations"},
            new String[]{"documents", "Invoices and business documents"},
            new String[]{"notifications", "Notification delivery"},
            new String[]{"crm", "Customer relationship management"},
            new String[]{"agent-discovery", "Capability discovery; disabled pending review"});

    private static final List<String[]> PERMISSIONS = List.of(
            new String[]{"tenant.profile.read", "tenant", "Read tenant profile and branding"},
            new String[]{"tenant.profile.update", "tenant", "Update tenant profile and branding"},
            new String[]{"tenant.module.read", "tenant", "Read tenant module configuration"},
            new String[]{"tenant.module.manage", "tenant", "Enable and disable tenant modules"},
            new String[]{"tenant.access.manage", "tenant", "Manage tenant roles and memberships"},
            new String[]{"cms.page.read", "cms", "Read tenant website pages"},
            new String[]{"cms.page.manage", "cms", "Manage and publish tenant website pages"},
            new String[]{"settings.read", "settings", "Read tenant settings"});

    private static final List<String[]> DEPENDENCIES = List.of(
            new String[]{"identity", "tenant", "HARD"}, new String[]{"audit", "tenant", "HARD"},
            new String[]{"settings", "tenant", "HARD"}, new String[]{"partner", "tenant", "HARD"},
            new String[]{"cms", "tenant", "HARD"}, new String[]{"academy", "tenant", "HARD"},
            new String[]{"academy", "partner", "HARD"}, new String[]{"academy", "inventory", "OPTIONAL"},
            new String[]{"academy", "finance", "OPTIONAL"}, new String[]{"lms", "academy", "HARD"},
            new String[]{"lms", "tenant", "HARD"}, new String[]{"commerce", "tenant", "HARD"},
            new String[]{"commerce", "partner", "HARD"}, new String[]{"commerce", "inventory", "OPTIONAL"},
            new String[]{"commerce", "finance", "OPTIONAL"}, new String[]{"inventory", "tenant", "HARD"},
            new String[]{"purchasing", "tenant", "HARD"}, new String[]{"purchasing", "partner", "HARD"},
            new String[]{"purchasing", "inventory", "HARD"}, new String[]{"purchasing", "finance", "OPTIONAL"},
            new String[]{"finance", "tenant", "HARD"}, new String[]{"finance", "partner", "HARD"},
            new String[]{"finance", "documents", "OPTIONAL"}, new String[]{"documents", "tenant", "HARD"},
            new String[]{"notifications", "tenant", "HARD"}, new String[]{"crm", "tenant", "HARD"},
            new String[]{"crm", "partner", "HARD"}, new String[]{"agent-discovery", "cms", "HARD"});

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        for (String[] module : MODULES) {
            String status = "agent-discovery".equals(module[0]) ? "SUSPENDED" : "ACTIVE";
            entityManager.createNativeQuery("""
                    INSERT INTO platform_module (module_key, contract_version, status, description)
                    VALUES (?, '1', ?, ?) ON DUPLICATE KEY UPDATE module_key = VALUES(module_key)
                    """).setParameter(1, module[0]).setParameter(2, status).setParameter(3, module[1]).executeUpdate();
        }
        for (String[] permission : PERMISSIONS) {
            entityManager.createNativeQuery("""
                    INSERT INTO platform_permission (permission_key, module_key, description, status)
                    VALUES (?, ?, ?, 'ACTIVE') ON DUPLICATE KEY UPDATE permission_key = VALUES(permission_key)
                    """).setParameter(1, permission[0]).setParameter(2, permission[1])
                    .setParameter(3, permission[2]).executeUpdate();
        }
        for (String[] dependency : DEPENDENCIES) {
            entityManager.createNativeQuery("""
                    INSERT INTO module_dependency (module_key, dependency_key, dependency_type)
                    VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE dependency_type = VALUES(dependency_type)
                    """).setParameter(1, dependency[0]).setParameter(2, dependency[1])
                    .setParameter(3, dependency[2]).executeUpdate();
        }
        for (String core : List.of("tenant", "identity", "audit", "settings")) {
            entityManager.createNativeQuery("""
                    INSERT INTO tenant_module (tenant_id, module_key, enabled)
                    SELECT id, ?, TRUE FROM tenant ON DUPLICATE KEY UPDATE enabled = TRUE
                    """).setParameter(1, core).executeUpdate();
        }
    }
}
