package com.weecan.platform.service.tenant;

import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.dao.JpaQueries;
import com.weecan.platform.model.audit.AuditEvent;
import com.weecan.platform.service.audit.AuditWriter;
import com.weecan.platform.service.identity.AuthService;
import com.weecan.platform.service.storefront.StorefrontCatalogService;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Public customer self-registration. Creates an account and a tenant membership with only the
 * {@code customer} role, which carries just the self-service profile permissions.
 */
@Service
@ConditionalOnProperty(name = "platform.identity.enabled", havingValue = "true")
public class CustomerRegistrationService {
    private static final Pattern USERNAME_PATTERN = Pattern.compile("[a-zA-Z0-9._@+\\-]{1,200}");
    private static final Pattern NATIONAL_ID_PATTERN = Pattern.compile("[0-9]{10}");
    private static final List<String> CUSTOMER_PERMISSIONS =
            List.of("identity.profile.read", "identity.profile.update");
    private static final String CUSTOMER_ROLE = "customer";
    private static final BCryptPasswordEncoder PASSWORD_ENCODER = new BCryptPasswordEncoder(12);

    private final JpaQueries queries;
    private final AuditWriter audit;
    private final AuthService authService;
    private final StorefrontCatalogService catalog;
    private final TransactionTemplate transaction;

    /**
     * Registration writes user, membership, role and audit rows in the primary database, so it must
     * bind to the primary JPA transaction manager, not the identity or provisioning managers.
     */
    public CustomerRegistrationService(JpaQueries queries, AuditWriter audit, AuthService authService,
            StorefrontCatalogService catalog,
            @Qualifier("transactionManager") PlatformTransactionManager manager) {
        this.queries = Objects.requireNonNull(queries);
        this.audit = Objects.requireNonNull(audit);
        this.authService = Objects.requireNonNull(authService);
        this.catalog = Objects.requireNonNull(catalog);
        this.transaction = new TransactionTemplate(Objects.requireNonNull(manager));
    }

    public AuthService.LoginResult register(RegistrationInput input, UUID correlationId) {
        if (input == null) {
            throw UserManagementException.badRequest("invalid_registration",
                    "اطلاعات ثبت‌نام کامل نیست.");
        }
        UUID requestId = correlationId == null ? UUID.randomUUID() : correlationId;
        String username = requireUsername(input.username());
        String password = requirePassword(input.password());
        String passwordHash = PASSWORD_ENCODER.encode(password);
        Profile profile = validateProfile(input);
        String slug = trimToNull(input.slug());
        String tenantKey = catalog.defaultTenantId(slug);
        UUID tenantId = parseTenantId(tenantKey);
        if (!catalog.moduleEnabled(tenantKey, "identity")) {
            throw UserManagementException.badRequest("registration_unavailable",
                    "ثبت‌نام در این فروشگاه در حال حاضر فعال نیست.");
        }
        UUID userId = UuidCreator.getTimeOrderedEpoch();
        try {
            transaction.executeWithoutResult(status -> {
                lockTenant(tenantId);
                ensureUsernameAvailable(username);
                ensureNationalIdAvailable(profile.nationalId());
                UUID customerRoleId = ensureCustomerRole(tenantId);
                queries.update("""
                        INSERT INTO app_user
                            (id, username, password_hash, enabled, first_name, last_name, address,
                             phone_number, national_id)
                        VALUES (?, ?, ?, TRUE, ?, ?, ?, ?, ?)
                        """, userId.toString(), username, passwordHash, profile.firstName(),
                        profile.lastName(), profile.address(), profile.phoneNumber(), profile.nationalId());
                queries.update("""
                        INSERT INTO tenant_membership (tenant_id, user_id, active) VALUES (?, ?, TRUE)
                        """, tenantKey, userId.toString());
                queries.update("""
                        INSERT INTO membership_role (tenant_id, user_id, role_id) VALUES (?, ?, ?)
                        """, tenantKey, userId.toString(), customerRoleId.toString());
                queries.update("""
                        UPDATE app_user SET created_by = ?, updated_by = ? WHERE id = ?
                        """, userId.toString(), userId.toString(), userId.toString());
                queries.update("""
                        UPDATE tenant_invitation
                        SET revoked_at = CURRENT_TIMESTAMP(6), revoked_by = ?
                        WHERE tenant_id = ? AND username = ? AND consumed_at IS NULL AND revoked_at IS NULL
                        """, userId.toString(), tenantKey, username);
                audit.append(new AuditEvent(tenantId, userId, AuditEvent.Action.USER_CREATED,
                        AuditEvent.Outcome.SUCCESS, AuditEvent.ResourceType.USER, userId, requestId));
            });
        } catch (RuntimeException failure) {
            if (!(failure instanceof UserManagementException) && isUniqueViolation(failure)) {
                String message = messageChain(failure).toLowerCase(Locale.ROOT);
                if (message.contains("national_id")) {
                    throw UserManagementException.conflict("national_id_taken",
                            "این کد ملی قبلاً برای حساب دیگری ثبت شده است.");
                }
                throw UserManagementException.conflict("username_taken",
                        "این نام کاربری قبلاً استفاده شده است. نام کاربری دیگری انتخاب کنید.");
            }
            throw failure;
        }
        String accessToken = authService.login(username, password, tenantId);
        return new AuthService.LoginResult(accessToken, tenantId);
    }

    /**
     * JpaQueries works through a shared EntityManager, so a duplicate key may surface as a Hibernate/JPA
     * exception rather than a Spring DataIntegrityViolationException. Inspect the whole cause chain.
     */
    private static boolean isUniqueViolation(Throwable failure) {
        for (Throwable current = failure; current != null; current = current.getCause()) {
            if (current instanceof DataIntegrityViolationException
                    || current instanceof java.sql.SQLIntegrityConstraintViolationException
                    || current.getClass().getName().endsWith("ConstraintViolationException")) {
                return true;
            }
        }
        return false;
    }

    private static String messageChain(Throwable failure) {
        StringBuilder messages = new StringBuilder();
        for (Throwable current = failure; current != null; current = current.getCause()) {
            if (current.getMessage() != null) {
                messages.append(current.getMessage()).append(' ');
            }
        }
        return messages.toString();
    }

    private UUID parseTenantId(String tenantKey) {
        try {
            return UUID.fromString(tenantKey);
        } catch (IllegalArgumentException invalid) {
            throw UserManagementException.badRequest("registration_unavailable",
                    "ثبت‌نام در این فروشگاه در حال حاضر فعال نیست.");
        }
    }

    private void lockTenant(UUID tenantId) {
        List<String> statuses = queries.list("SELECT status FROM tenant WHERE id = ? FOR UPDATE",
                row -> (String) row[0], tenantId.toString());
        if (statuses.isEmpty() || !"ACTIVE".equals(statuses.getFirst())) {
            throw UserManagementException.badRequest("registration_unavailable",
                    "ثبت‌نام در این فروشگاه در حال حاضر فعال نیست.");
        }
    }

    private void ensureUsernameAvailable(String username) {
        long taken = queries.count("SELECT COUNT(*) FROM app_user WHERE username = ?", username);
        if (taken > 0) {
            throw UserManagementException.conflict("username_taken",
                    "این نام کاربری قبلاً استفاده شده است. نام کاربری دیگری انتخاب کنید.");
        }
    }

    private void ensureNationalIdAvailable(String nationalId) {
        if (nationalId == null) {
            return;
        }
        long taken = queries.count("SELECT COUNT(*) FROM app_user WHERE national_id = ?", nationalId);
        if (taken > 0) {
            throw UserManagementException.conflict("national_id_taken",
                    "این کد ملی قبلاً برای حساب دیگری ثبت شده است.");
        }
    }

    private UUID ensureCustomerRole(UUID tenantId) {
        String tenantKey = tenantId.toString();
        List<UUID> roles = queries.list(
                "SELECT id FROM tenant_role WHERE tenant_id = ? AND role_key = ?",
                row -> UUID.fromString((String) row[0]), tenantKey, CUSTOMER_ROLE);
        UUID roleId;
        if (roles.isEmpty()) {
            roleId = UuidCreator.getTimeOrderedEpoch();
            queries.update("INSERT INTO tenant_role (tenant_id, id, role_key) VALUES (?, ?, ?)",
                    tenantKey, roleId.toString(), CUSTOMER_ROLE);
        } else {
            roleId = roles.getFirst();
        }
        for (String permission : CUSTOMER_PERMISSIONS) {
            queries.update("""
                    INSERT IGNORE INTO role_permission (tenant_id, role_id, permission_key, scope)
                    SELECT ?, ?, ?, 'ALL'
                    WHERE EXISTS (
                        SELECT 1 FROM platform_permission
                        WHERE permission_key = ? AND status = 'ACTIVE'
                    )
                    """, tenantKey, roleId.toString(), permission, permission);
        }
        return roleId;
    }

    private static String requireUsername(String raw) {
        String username = raw == null ? "" : raw.strip();
        if (!USERNAME_PATTERN.matcher(username).matches()) {
            throw UserManagementException.badRequest("invalid_username",
                    "نام کاربری نامعتبر است. فقط حروف لاتین، عدد و نویسه‌های . _ @ + - مجاز است.");
        }
        return username;
    }

    private static String requirePassword(String password) {
        if (password == null || password.isBlank()) {
            throw UserManagementException.badRequest("invalid_password",
                    "رمز عبور الزامی است.");
        }
        if (password.length() < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw UserManagementException.badRequest("invalid_password",
                    "رمز عبور باید حداقل ۱۲ نویسه و حداکثر ۷۲ بایت باشد.");
        }
        return password;
    }

    private static Profile validateProfile(RegistrationInput input) {
        String firstName = requireText("نام", input.firstName(), 100);
        String lastName = requireText("نام خانوادگی", input.lastName(), 100);
        String phoneNumber = limit("شماره تماس", input.phoneNumber(), 32);
        String address = limit("نشانی", input.address(), 500);
        String nationalId = trimToNull(input.nationalId());
        if (nationalId != null && !NATIONAL_ID_PATTERN.matcher(nationalId).matches()) {
            throw UserManagementException.badRequest("invalid_national_id",
                    "کد ملی باید ۱۰ رقم باشد.");
        }
        return new Profile(firstName, lastName, phoneNumber, address, nationalId);
    }

    private static String requireText(String label, String raw, int maxLength) {
        String value = trimToNull(raw);
        if (value == null) {
            throw UserManagementException.badRequest("invalid_profile",
                    label + " الزامی است.");
        }
        if (value.length() > maxLength) {
            throw UserManagementException.badRequest("invalid_profile",
                    label + " نمی‌تواند بیشتر از " + maxLength + " نویسه باشد.");
        }
        return value;
    }

    private static String limit(String label, String raw, int maxLength) {
        String value = trimToNull(raw);
        if (value != null && value.length() > maxLength) {
            throw UserManagementException.badRequest("invalid_profile",
                    label + " نمی‌تواند بیشتر از " + maxLength + " نویسه باشد.");
        }
        return value;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public record RegistrationInput(String username, String password, String firstName, String lastName,
            String phoneNumber, String address, String nationalId, String slug) { }

    private record Profile(String firstName, String lastName, String phoneNumber, String address,
            String nationalId) { }
}
