package com.weecan.platform.service.tenant;

import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.dao.JpaQueries;
import com.weecan.platform.model.audit.AuditEvent;
import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.audit.AuditWriter;
import com.weecan.platform.service.identity.AuthService;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * مدیریت مستقیم کاربران یک سازمان: فهرست، ایجاد، ویرایش و حذف عضویت.
 * همه عملیات با مجوز {@code tenant.access.manage} در دسترس است و تغییرات با رویداد ممیزی ثبت می‌شود.
 */
@Service
@ConditionalOnProperty(name = "platform.identity.enabled", havingValue = "true")
public class TenantUserService {
    private static final Pattern USERNAME_PATTERN = Pattern.compile("[a-zA-Z0-9._@+\\-]{1,200}");
    private static final Pattern NATIONAL_ID_PATTERN = Pattern.compile("[0-9]{10}");
    private static final String TENANT_ADMIN_ROLE = "tenant_admin";
    private static final BCryptPasswordEncoder PASSWORD_ENCODER = new BCryptPasswordEncoder(12);

    private final JpaQueries queries;
    private final AuditWriter audit;
    private final AuthService authService;
    private final TransactionTemplate transaction;

    public TenantUserService(JpaQueries queries, AuditWriter audit, AuthService authService,
            @Qualifier("transactionManager") PlatformTransactionManager manager) {
        this.queries = queries;
        this.audit = audit;
        this.authService = authService;
        this.transaction = new TransactionTemplate(manager);
    }

    public List<UserView> list(TenantContext context, String search) {
        Objects.requireNonNull(context);
        String tenantId = context.tenantId().toString();
        Map<UUID, List<RoleOption>> rolesByUser = rolesByUser(tenantId);
        String needle = search == null ? "" : search.strip().toLowerCase();
        return queries.list("""
                SELECT user.id, user.username, user.first_name, user.last_name, user.phone_number,
                       user.address, user.national_id, user.description, user.enabled,
                       membership.active, user.created_at
                FROM tenant_membership membership
                JOIN app_user user ON user.id = membership.user_id
                WHERE membership.tenant_id = ? AND membership.removed_at IS NULL
                ORDER BY user.username
                """, row -> {
            UUID id = UUID.fromString((String) row[0]);
            List<RoleOption> roles = rolesByUser.getOrDefault(id, List.of());
            return new UserView(id, (String) row[1], text(row[2]), text(row[3]), text(row[4]), text(row[5]),
                    text(row[6]), text(row[7]), bool(row[8]), bool(row[9]), instant(row[10]), roles);
        }, tenantId).stream().filter(user -> matches(user, needle)).toList();
    }

    public List<RoleOption> roles(TenantContext context) {
        Objects.requireNonNull(context);
        return queries.list("""
                SELECT id, role_key FROM tenant_role WHERE tenant_id = ? ORDER BY role_key
                """, row -> new RoleOption(UUID.fromString((String) row[0]), (String) row[1]),
                context.tenantId().toString());
    }

    public UserView create(TenantContext context, UserInput input, UUID correlationId) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(correlationId);
        if (input == null) {
            throw UserManagementException.badRequest("invalid_user", "اطلاعات کاربر نامعتبر است.");
        }
        String username = requireUsername(input.username());
        String passwordHash = PASSWORD_ENCODER.encode(requirePassword(input.password(), true));
        Profile profile = validateProfile(input);
        boolean enabled = input.enabled() == null || input.enabled();
        boolean active = input.active() == null || input.active();
        if (input.roleIds() == null || input.roleIds().isEmpty()) {
            throw UserManagementException.badRequest("roles_required", "حداقل یک نقش برای کاربر انتخاب کنید.");
        }
        UUID userId = UuidCreator.getTimeOrderedEpoch();
        transaction.executeWithoutResult(status -> {
            lockTenant(context.tenantId());
            ensureUsernameAvailable(username, null);
            ensureNationalIdAvailable(profile.nationalId(), null);
            Set<UUID> roleIds = validateRoles(context.tenantId(), input.roleIds());
            queries.update("""
                    INSERT INTO app_user
                        (id, username, password_hash, enabled, first_name, last_name, address,
                         phone_number, national_id, description, created_by, updated_by)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, userId.toString(), username, passwordHash, enabled, profile.firstName(),
                    profile.lastName(), profile.address(), profile.phoneNumber(), profile.nationalId(),
                    profile.description(), context.actorId().toString(), context.actorId().toString());
            queries.update("""
                    INSERT INTO tenant_membership (tenant_id, user_id, active) VALUES (?, ?, ?)
                    """, context.tenantId().toString(), userId.toString(), active);
            for (UUID roleId : roleIds) {
                queries.update("""
                        INSERT INTO membership_role (tenant_id, user_id, role_id) VALUES (?, ?, ?)
                        """, context.tenantId().toString(), userId.toString(), roleId.toString());
            }
            revokePendingInvitations(context.tenantId(), username, context.actorId());
            audit.append(new AuditEvent(context.tenantId(), context.actorId(), AuditEvent.Action.USER_CREATED,
                    AuditEvent.Outcome.SUCCESS, AuditEvent.ResourceType.USER, userId, correlationId));
        });
        return findView(context.tenantId(), userId);
    }

    public UserView update(TenantContext context, UUID userId, UserInput input, UUID correlationId) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(userId);
        Objects.requireNonNull(correlationId);
        if (input == null) {
            throw UserManagementException.badRequest("invalid_user", "اطلاعات کاربر نامعتبر است.");
        }
        String newPasswordHash = input.password() == null || input.password().isBlank()
                ? null
                : PASSWORD_ENCODER.encode(requirePassword(input.password(), false));
        Profile profile = validateProfile(input);
        boolean self = userId.equals(context.actorId());
        boolean[] revokeSessions = {false};
        transaction.executeWithoutResult(status -> {
            String tenantId = context.tenantId().toString();
            lockTenant(context.tenantId());
            MemberRow current = loadMember(tenantId, userId);
            String username = input.username() == null ? current.username() : requireUsername(input.username());
            boolean enabled = input.enabled() == null ? current.enabled() : input.enabled();
            boolean active = input.active() == null ? current.active() : input.active();
            if (self && (!enabled || !active)) {
                throw UserManagementException.badRequest("cannot_disable_self",
                        "نمی‌توانید حساب خودتان را غیرفعال کنید.");
            }
            Set<UUID> currentRoles = currentRoleIds(tenantId, userId);
            Set<UUID> targetRoles = input.roleIds() == null
                    ? currentRoles
                    : validateRoles(context.tenantId(), input.roleIds());
            if (self && !targetRoles.equals(currentRoles)) {
                throw UserManagementException.badRequest("cannot_change_own_roles",
                        "نقش‌های کاربری خودتان را نمی‌توانید تغییر دهید.");
            }
            UUID adminRoleId = tenantAdminRoleId(tenantId);
            boolean wasActiveAdmin = current.enabled() && current.active()
                    && adminRoleId != null && currentRoles.contains(adminRoleId);
            boolean staysActiveAdmin = enabled && active && adminRoleId != null && targetRoles.contains(adminRoleId);
            if (wasActiveAdmin && !staysActiveAdmin && activeAdminCount(tenantId, userId) == 0) {
                throw UserManagementException.badRequest("last_admin",
                        "حداقل یک مدیر فعال باید در سازمان باقی بماند.");
            }
            if (!username.equals(current.username())) {
                ensureUsernameAvailable(username, userId);
                revokePendingInvitations(context.tenantId(), username, context.actorId());
            }
            ensureNationalIdAvailable(profile.nationalId(), userId);
            queries.update("""
                    UPDATE app_user
                    SET username = ?, first_name = ?, last_name = ?, address = ?, phone_number = ?,
                        national_id = ?, description = ?, enabled = ?, updated_by = ?,
                        updated_at = CURRENT_TIMESTAMP(6)
                    WHERE id = ?
                    """, username, profile.firstName(), profile.lastName(), profile.address(),
                    profile.phoneNumber(), profile.nationalId(), profile.description(), enabled,
                    context.actorId().toString(), userId.toString());
            if (newPasswordHash != null) {
                queries.update("UPDATE app_user SET password_hash = ? WHERE id = ?",
                        newPasswordHash, userId.toString());
            }
            queries.update("""
                    UPDATE tenant_membership SET active = ?
                    WHERE tenant_id = ? AND user_id = ? AND removed_at IS NULL
                    """, active, tenantId, userId.toString());
            Set<UUID> removed = new LinkedHashSet<>(currentRoles);
            removed.removeAll(targetRoles);
            Set<UUID> added = new LinkedHashSet<>(targetRoles);
            added.removeAll(currentRoles);
            for (UUID roleId : removed) {
                queries.update("""
                        DELETE FROM membership_role WHERE tenant_id = ? AND user_id = ? AND role_id = ?
                        """, tenantId, userId.toString(), roleId.toString());
            }
            for (UUID roleId : added) {
                queries.update("""
                        INSERT INTO membership_role (tenant_id, user_id, role_id) VALUES (?, ?, ?)
                        """, tenantId, userId.toString(), roleId.toString());
            }
            audit.append(new AuditEvent(context.tenantId(), context.actorId(), AuditEvent.Action.USER_UPDATED,
                    AuditEvent.Outcome.SUCCESS, AuditEvent.ResourceType.USER, userId, correlationId));
            for (UUID roleId : added) {
                audit.append(new AuditEvent(context.tenantId(), context.actorId(), AuditEvent.Action.ROLE_GRANTED,
                        AuditEvent.Outcome.SUCCESS, AuditEvent.ResourceType.ROLE, roleId, correlationId));
            }
            for (UUID roleId : removed) {
                audit.append(new AuditEvent(context.tenantId(), context.actorId(), AuditEvent.Action.ROLE_REVOKED,
                        AuditEvent.Outcome.SUCCESS, AuditEvent.ResourceType.ROLE, roleId, correlationId));
            }
            revokeSessions[0] = !self && (newPasswordHash != null || !enabled || !active);
        });
        if (revokeSessions[0]) {
            authService.revokeAll(context.tenantId(), userId);
        }
        return findView(context.tenantId(), userId);
    }

    public void delete(TenantContext context, UUID userId, UUID correlationId) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(userId);
        Objects.requireNonNull(correlationId);
        if (userId.equals(context.actorId())) {
            throw UserManagementException.badRequest("cannot_delete_self", "نمی‌توانید حساب خودتان را حذف کنید.");
        }
        transaction.executeWithoutResult(status -> {
            String tenantId = context.tenantId().toString();
            lockTenant(context.tenantId());
            MemberRow current = loadMember(tenantId, userId);
            Set<UUID> currentRoles = currentRoleIds(tenantId, userId);
            UUID adminRoleId = tenantAdminRoleId(tenantId);
            if (current.enabled() && current.active() && adminRoleId != null
                    && currentRoles.contains(adminRoleId) && activeAdminCount(tenantId, userId) == 0) {
                throw UserManagementException.badRequest("last_admin",
                        "حداقل یک مدیر فعال باید در سازمان باقی بماند.");
            }
            queries.update("DELETE FROM membership_role WHERE tenant_id = ? AND user_id = ?",
                    tenantId, userId.toString());
            queries.update("""
                    UPDATE tenant_membership
                    SET active = FALSE, removed_at = CURRENT_TIMESTAMP(6)
                    WHERE tenant_id = ? AND user_id = ? AND removed_at IS NULL
                    """, tenantId, userId.toString());
            long otherMemberships = queries.count("""
                    SELECT COUNT(*) FROM tenant_membership WHERE user_id = ? AND removed_at IS NULL
                    """, userId.toString());
            if (otherMemberships == 0) {
                // Keep the row for audit/created_by foreign keys, but free the login name and national id for reuse.
                queries.update("""
                        UPDATE app_user
                        SET enabled = FALSE, username = ?, national_id = NULL, updated_by = ?,
                            updated_at = CURRENT_TIMESTAMP(6)
                        WHERE id = ?
                        """, "!removed:" + userId, context.actorId().toString(), userId.toString());
            }
            audit.append(new AuditEvent(context.tenantId(), context.actorId(), AuditEvent.Action.USER_DELETED,
                    AuditEvent.Outcome.SUCCESS, AuditEvent.ResourceType.USER, userId, correlationId));
        });
        authService.revokeAll(context.tenantId(), userId);
    }

    private UserView findView(UUID tenantId, UUID userId) {
        Map<UUID, List<RoleOption>> roles = rolesByUser(tenantId.toString());
        return queries.list("""
                SELECT user.id, user.username, user.first_name, user.last_name, user.phone_number,
                       user.address, user.national_id, user.description, user.enabled,
                       membership.active, user.created_at
                FROM tenant_membership membership
                JOIN app_user user ON user.id = membership.user_id
                WHERE membership.tenant_id = ? AND membership.user_id = ? AND membership.removed_at IS NULL
                """, row -> new UserView(UUID.fromString((String) row[0]), (String) row[1], text(row[2]),
                text(row[3]), text(row[4]), text(row[5]), text(row[6]), text(row[7]), bool(row[8]),
                bool(row[9]), instant(row[10]), roles.getOrDefault(userId, List.of())),
                tenantId.toString(), userId.toString()).stream().findFirst()
                .orElseThrow(() -> UserManagementException.notFound("user_not_found", "کاربر مورد نظر پیدا نشد."));
    }

    private MemberRow loadMember(String tenantId, UUID userId) {
        return queries.list("""
                SELECT user.id, user.username, user.enabled, membership.active
                FROM tenant_membership membership
                JOIN app_user user ON user.id = membership.user_id
                WHERE membership.tenant_id = ? AND membership.user_id = ? AND membership.removed_at IS NULL
                """, row -> new MemberRow(UUID.fromString((String) row[0]), (String) row[1], bool(row[2]),
                bool(row[3])), tenantId, userId.toString()).stream().findFirst()
                .orElseThrow(() -> UserManagementException.notFound("user_not_found", "کاربر مورد نظر پیدا نشد."));
    }

    private Map<UUID, List<RoleOption>> rolesByUser(String tenantId) {
        Map<UUID, List<RoleOption>> result = new HashMap<>();
        queries.list("""
                SELECT assignment.user_id, role.id, role.role_key
                FROM membership_role assignment
                JOIN tenant_role role ON role.tenant_id = assignment.tenant_id AND role.id = assignment.role_id
                WHERE assignment.tenant_id = ?
                ORDER BY role.role_key
                """, row -> {
            UUID userId = UUID.fromString((String) row[0]);
            result.computeIfAbsent(userId, ignored -> new ArrayList<>())
                    .add(new RoleOption(UUID.fromString((String) row[1]), (String) row[2]));
            return null;
        }, tenantId);
        return result;
    }

    private Set<UUID> currentRoleIds(String tenantId, UUID userId) {
        return new LinkedHashSet<>(queries.list("""
                SELECT role_id FROM membership_role WHERE tenant_id = ? AND user_id = ?
                """, row -> UUID.fromString((String) row[0]), tenantId, userId.toString()));
    }

    private Set<UUID> validateRoles(UUID tenantId, List<UUID> roleIds) {
        if (roleIds == null || roleIds.isEmpty() || roleIds.size() > 50
                || roleIds.stream().anyMatch(Objects::isNull)) {
            throw UserManagementException.badRequest("roles_required", "حداقل یک نقش برای کاربر انتخاب کنید.");
        }
        Set<UUID> unique = new LinkedHashSet<>(roleIds);
        for (UUID roleId : unique) {
            long exists = queries.count("SELECT COUNT(*) FROM tenant_role WHERE tenant_id = ? AND id = ?",
                    tenantId.toString(), roleId.toString());
            if (exists != 1) {
                throw UserManagementException.badRequest("role_not_found",
                        "نقش انتخاب‌شده در این سازمان وجود ندارد.");
            }
        }
        return unique;
    }

    private void ensureUsernameAvailable(String username, UUID excludedUserId) {
        long taken = excludedUserId == null
                ? queries.count("SELECT COUNT(*) FROM app_user WHERE username = ?", username)
                : queries.count("SELECT COUNT(*) FROM app_user WHERE username = ? AND id <> ?",
                        username, excludedUserId.toString());
        if (taken > 0) {
            throw UserManagementException.conflict("username_taken",
                    "این نام کاربری قبلاً در سامانه ثبت شده است؛ نام دیگری انتخاب کنید.");
        }
    }

    private void ensureNationalIdAvailable(String nationalId, UUID excludedUserId) {
        if (nationalId == null) {
            return;
        }
        long taken = excludedUserId == null
                ? queries.count("SELECT COUNT(*) FROM app_user WHERE national_id = ?", nationalId)
                : queries.count("SELECT COUNT(*) FROM app_user WHERE national_id = ? AND id <> ?",
                        nationalId, excludedUserId.toString());
        if (taken > 0) {
            throw UserManagementException.conflict("national_id_taken",
                    "این کد ملی قبلاً برای کاربر دیگری ثبت شده است.");
        }
    }

    private void revokePendingInvitations(UUID tenantId, String username, UUID actorId) {
        queries.update("""
                UPDATE tenant_invitation
                SET revoked_at = CURRENT_TIMESTAMP(6), revoked_by = ?
                WHERE tenant_id = ? AND username = ? AND consumed_at IS NULL AND revoked_at IS NULL
                """, actorId.toString(), tenantId.toString(), username);
    }

    private UUID tenantAdminRoleId(String tenantId) {
        return queries.list("SELECT id FROM tenant_role WHERE tenant_id = ? AND role_key = ?",
                row -> UUID.fromString((String) row[0]), tenantId, TENANT_ADMIN_ROLE)
                .stream().findFirst().orElse(null);
    }

    private int activeAdminCount(String tenantId, UUID excludedUserId) {
        return (int) queries.count("""
                SELECT COUNT(DISTINCT membership.user_id)
                FROM tenant_membership membership
                JOIN app_user user ON user.id = membership.user_id AND user.enabled = TRUE
                JOIN membership_role assignment ON assignment.tenant_id = membership.tenant_id
                  AND assignment.user_id = membership.user_id
                JOIN tenant_role role ON role.tenant_id = assignment.tenant_id AND role.id = assignment.role_id
                  AND role.role_key = ?
                WHERE membership.tenant_id = ? AND membership.active = TRUE
                  AND membership.removed_at IS NULL AND membership.user_id <> ?
                """, TENANT_ADMIN_ROLE, tenantId, excludedUserId.toString());
    }

    private void lockTenant(UUID tenantId) {
        queries.scalar("SELECT id FROM tenant WHERE id = ? FOR UPDATE", tenantId.toString());
    }

    private static String requireUsername(String raw) {
        String username = raw == null ? "" : raw.strip();
        if (!USERNAME_PATTERN.matcher(username).matches()) {
            throw UserManagementException.badRequest("invalid_username",
                    "نام کاربری باید ۱ تا ۲۰۰ نویسه لاتین (حروف، عدد یا . _ @ + -) باشد.");
        }
        return username;
    }

    private static String requirePassword(String password, boolean required) {
        if (password == null || password.isBlank()) {
            if (required) {
                throw UserManagementException.badRequest("invalid_password",
                        "گذرواژه باید حداقل ۱۲ کاراکتر باشد.");
            }
            return null;
        }
        if (password.length() < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw UserManagementException.badRequest("invalid_password",
                    "گذرواژه باید حداقل ۱۲ کاراکتر و حداکثر ۷۲ بایت باشد.");
        }
        return password;
    }

    private static Profile validateProfile(UserInput input) {
        String firstName = limit("نام", input.firstName(), 100);
        String lastName = limit("نام خانوادگی", input.lastName(), 100);
        String phoneNumber = limit("شماره تماس", input.phoneNumber(), 32);
        String address = limit("نشانی", input.address(), 500);
        String description = limit("توضیحات", input.description(), 1000);
        String nationalId = trimToNull(input.nationalId());
        if (nationalId != null && !NATIONAL_ID_PATTERN.matcher(nationalId).matches()) {
            throw UserManagementException.badRequest("invalid_national_id", "کد ملی باید ۱۰ رقم باشد.");
        }
        return new Profile(firstName, lastName, phoneNumber, address, description, nationalId);
    }

    private static String limit(String label, String raw, int maxLength) {
        String value = trimToNull(raw);
        if (value != null && value.length() > maxLength) {
            throw UserManagementException.badRequest("invalid_profile",
                    label + " نمی‌تواند بیشتر از " + maxLength + " نویسه باشد.");
        }
        return value;
    }

    private static boolean matches(UserView user, String needle) {
        if (needle.isEmpty()) {
            return true;
        }
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("username", user.username());
        fields.put("firstName", user.firstName());
        fields.put("lastName", user.lastName());
        fields.put("phoneNumber", user.phoneNumber());
        for (String value : fields.values()) {
            if (value != null && value.toLowerCase().contains(needle)) {
                return true;
            }
        }
        return user.roles().stream().anyMatch(role -> role.roleKey().toLowerCase().contains(needle));
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static boolean bool(Object value) {
        if (value instanceof Boolean flag) {
            return flag;
        }
        if (value instanceof Number number) {
            return number.intValue() != 0;
        }
        return Boolean.parseBoolean(String.valueOf(value));
    }

    private static Instant instant(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toInstant();
        }
        if (value instanceof LocalDateTime local) {
            return local.toInstant(ZoneOffset.UTC);
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        return null;
    }

    public record UserView(UUID id, String username, String firstName, String lastName, String phoneNumber,
            String address, String nationalId, String description, boolean enabled, boolean active,
            Instant createdAt, List<RoleOption> roles) { }

    public record RoleOption(UUID id, String roleKey) { }

    public record UserInput(String username, String password, String firstName, String lastName,
            String phoneNumber, String address, String nationalId, String description,
            Boolean enabled, Boolean active, List<UUID> roleIds) { }

    private record Profile(String firstName, String lastName, String phoneNumber, String address,
            String description, String nationalId) { }

    private record MemberRow(UUID id, String username, boolean enabled, boolean active) { }
}
