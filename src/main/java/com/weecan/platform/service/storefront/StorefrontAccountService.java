package com.weecan.platform.service.storefront;

import static com.weecan.platform.service.storefront.StorefrontDtos.AddressInput;
import static com.weecan.platform.service.storefront.StorefrontDtos.SavedAddress;

import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.model.identity.TenantContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Customer address book scoped to the authenticated actor. */
@Service
public class StorefrontAccountService {
    private static final int MAX_ADDRESSES = 20;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    public StorefrontAccountService(JdbcTemplate jdbc, @org.springframework.beans.factory.annotation.Qualifier("transactionManager") PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(manager);
    }

    public List<SavedAddress> listAddresses(TenantContext context) {
        return jdbc.query("""
                SELECT id, label, recipient_name, phone, province, city, street_address, postal_code, note, is_default
                FROM storefront_address WHERE tenant_id = ? AND user_id = ?
                ORDER BY is_default DESC, created_at DESC, id DESC
                """, (rs, row) -> mapAddress(rs), tenantId(context), userId(context));
    }

    public SavedAddress createAddress(TenantContext context, AddressInput input) {
        ValidAddress valid = validate(input);
        return Objects.requireNonNull(transaction.execute(status -> {
            String tenant = tenantId(context);
            String user = userId(context);
            Integer count = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM storefront_address WHERE tenant_id = ? AND user_id = ?",
                    Integer.class, tenant, user);
            if (count != null && count >= MAX_ADDRESSES) {
                throw StorefrontException.badRequest("ADDRESS_LIMIT", "حداکثر تعداد نشانی‌های ذخیره‌شده ثبت شده است.");
            }
            String id = "addr-" + UuidCreator.getTimeOrderedEpoch();
            if (valid.isDefault()) clearDefault(tenant, user);
            jdbc.update("""
                    INSERT INTO storefront_address (tenant_id, id, user_id, label, recipient_name, phone, province,
                        city, street_address, postal_code, note, is_default)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, tenant, id, user, valid.label(), valid.recipientName(), valid.phone(), valid.province(),
                    valid.city(), valid.streetAddress(), valid.postalCode(), valid.note(), valid.isDefault());
            return findAddress(tenant, user, id);
        }));
    }

    public SavedAddress updateAddress(TenantContext context, String addressId, AddressInput input) {
        ValidAddress valid = validate(input);
        if (addressId == null || addressId.isBlank() || addressId.length() > 64) throw addressNotFound();
        return Objects.requireNonNull(transaction.execute(status -> {
            String tenant = tenantId(context);
            String user = userId(context);
            if (valid.isDefault()) clearDefault(tenant, user);
            int rows = jdbc.update("""
                    UPDATE storefront_address SET label = ?, recipient_name = ?, phone = ?, province = ?, city = ?,
                        street_address = ?, postal_code = ?, note = ?, is_default = ?
                    WHERE tenant_id = ? AND user_id = ? AND id = ?
                    """, valid.label(), valid.recipientName(), valid.phone(), valid.province(), valid.city(),
                    valid.streetAddress(), valid.postalCode(), valid.note(), valid.isDefault(), tenant, user, addressId);
            if (rows != 1) throw addressNotFound();
            return findAddress(tenant, user, addressId);
        }));
    }

    public void deleteAddress(TenantContext context, String addressId) {
        if (addressId == null || addressId.isBlank() || addressId.length() > 64) throw addressNotFound();
        int rows = jdbc.update("DELETE FROM storefront_address WHERE tenant_id = ? AND user_id = ? AND id = ?",
                tenantId(context), userId(context), addressId);
        if (rows != 1) throw addressNotFound();
    }

    private void clearDefault(String tenant, String user) {
        jdbc.update("UPDATE storefront_address SET is_default = FALSE WHERE tenant_id = ? AND user_id = ?",
                tenant, user);
    }

    private SavedAddress findAddress(String tenant, String user, String id) {
        List<SavedAddress> rows = jdbc.query("""
                SELECT id, label, recipient_name, phone, province, city, street_address, postal_code, note, is_default
                FROM storefront_address WHERE tenant_id = ? AND user_id = ? AND id = ?
                """, (rs, row) -> mapAddress(rs), tenant, user, id);
        if (rows.isEmpty()) throw addressNotFound();
        return rows.getFirst();
    }

    static ValidAddress validate(SavedAddress input) {
        if (input == null) throw StorefrontException.badRequest("INVALID_ADDRESS", "اطلاعات نشانی کامل نیست.");
        return validate(new AddressInput(input.label(), input.recipientName(), input.phone(), input.province(),
                input.city(), input.streetAddress(), input.postalCode(), input.note(), input.isDefault()));
    }

    static ValidAddress validate(AddressInput input) {
        if (input == null) throw StorefrontException.badRequest("INVALID_ADDRESS", "اطلاعات نشانی کامل نیست.");
        String label = required(input.label(), "عنوان نشانی", 80, "نشانی");
        String recipientName = required(input.recipientName(), "نام گیرنده", 120, null);
        String phone = required(input.phone(), "شماره تماس", 24, null);
        if (!phone.matches("[0-9+\\-\\s]{7,24}")) {
            throw StorefrontException.badRequest("INVALID_ADDRESS", "شماره تماس معتبر نیست.");
        }
        String province = required(input.province(), "استان", 80, null);
        String city = required(input.city(), "شهر", 80, null);
        String streetAddress = required(input.streetAddress(), "نشانی پستی", 500, null);
        String postalCode = required(input.postalCode(), "کد پستی", 20, null);
        String note = optional(input.note(), "یادداشت نشانی", 500);
        return new ValidAddress(label, recipientName, phone, province, city, streetAddress, postalCode, note,
                Boolean.TRUE.equals(input.isDefault()));
    }

    private static String required(String value, String field, int maxLength, String fallback) {
        String normalized = value == null ? "" : value.strip();
        if (normalized.isEmpty()) {
            if (fallback != null) return fallback;
            throw StorefrontException.badRequest("INVALID_ADDRESS", "فیلد «" + field + "» الزامی است.");
        }
        if (normalized.length() > maxLength) {
            throw StorefrontException.badRequest("INVALID_ADDRESS", "طول فیلد «" + field + "» بیش از حد مجاز است.");
        }
        return normalized;
    }

    private static String optional(String value, String field, int maxLength) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.strip();
        if (normalized.length() > maxLength) {
            throw StorefrontException.badRequest("INVALID_ADDRESS", "طول فیلد «" + field + "» بیش از حد مجاز است.");
        }
        return normalized;
    }

    private static SavedAddress mapAddress(ResultSet rs) throws SQLException {
        return new SavedAddress(rs.getString("id"), rs.getString("label"), rs.getString("recipient_name"),
                rs.getString("phone"), rs.getString("province"), rs.getString("city"),
                rs.getString("street_address"), rs.getString("postal_code"), rs.getString("note"),
                rs.getBoolean("is_default"));
    }

    private static StorefrontException addressNotFound() {
        return StorefrontException.notFound("ADDRESS_NOT_FOUND", "نشانی مورد نظر پیدا نشد.");
    }

    private static String tenantId(TenantContext context) {
        return context.tenantId().toString();
    }

    private static String userId(TenantContext context) {
        return context.actorId().toString();
    }

    record ValidAddress(String label, String recipientName, String phone, String province, String city,
                        String streetAddress, String postalCode, String note, boolean isDefault) { }
}
