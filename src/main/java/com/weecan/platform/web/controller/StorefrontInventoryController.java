package com.weecan.platform.web.controller;

import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.storefront.StorefrontCatalogService;
import com.weecan.platform.service.storefront.StorefrontException;
import com.weecan.platform.service.storefront.StorefrontPhotos;
import org.springframework.transaction.annotation.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** Staff writes target exactly the tenant rows used by public browsing and checkout. */
@RestController
@RequestMapping("/api/v1/tenant/storefront")
@PreAuthorize("hasRole('commerce.manage')")
public class StorefrontInventoryController {
    private final JdbcTemplate jdbc;
    private final StorefrontCatalogService catalog;

    private final StorefrontPhotos photos;

    public StorefrontInventoryController(JdbcTemplate jdbc, StorefrontCatalogService catalog, StorefrontPhotos photos) {
        this.photos = photos;
        this.jdbc = jdbc;
        this.catalog = catalog;
    }

    private String tenant(TenantContext context) {
        String tenant = context.tenantId().toString();
        catalog.requireModule(tenant, "commerce");
        return tenant;
    }

    public record ProductInput(@NotBlank @Size(max=64) String sku, @NotBlank @Size(max=200) String name,
            UUID categoryId, @Size(max=5) List<String> gallery, @PositiveOrZero @Max(100000000) Integer initialStock,
            @Size(max=255) String subtitle, @Size(max=8000) String description,
            @NotNull @PositiveOrZero @Max(100000000000L) Long price,
            @PositiveOrZero @Max(100000000000L) Long salePrice, boolean active) {
        @jakarta.validation.constraints.AssertTrue
        public boolean isValidSale() { return salePrice == null || (price != null && salePrice < price); }
        long effectivePrice() { return salePrice == null ? price : salePrice; }
    }

    @GetMapping("/categories")
    public List<Map<String,Object>> categories(@AuthenticationPrincipal TenantContext context) {
        return jdbc.queryForList("SELECT id,name FROM catalog_category WHERE tenant_id=? ORDER BY name", tenant(context));
    }

    public record CategoryInput(@NotBlank @Size(max=200) String name) {}

    @PutMapping("/categories/{id}")
    @Transactional(transactionManager="transactionManager")
    public void renameCategory(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id,
                               @Valid @RequestBody CategoryInput input) {
        String tenant = tenant(context);
        changed(jdbc.update("UPDATE catalog_category SET name=? WHERE tenant_id=? AND id=?",
                input.name().strip(),tenant,id.toString()));
        jdbc.update("UPDATE storefront_product SET category=? WHERE tenant_id=? AND category_id=?",
                input.name().strip(),tenant,id.toString());
    }

    @DeleteMapping("/categories/{id}")
    public void removeCategory(@AuthenticationPrincipal TenantContext context, @PathVariable UUID id) {
        try {
            changed(jdbc.update("DELETE FROM catalog_category WHERE tenant_id=? AND id=?", tenant(context),id.toString()));
        } catch (org.springframework.dao.DataIntegrityViolationException inUse) {
            throw StorefrontException.conflict("CATEGORY_IN_USE","ابتدا دسته کالاهای وابسته را تغییر دهید.");
        }
    }

    private String category(String tenant, UUID id) {
        if (id == null) return "";
        return jdbc.queryForList("SELECT name FROM catalog_category WHERE tenant_id=? AND id=? FOR SHARE",
                String.class, tenant, id.toString()).stream().findFirst()
                .orElseThrow(() -> StorefrontException.badRequest("CATEGORY_MISSING", "دسته معتبر نیست."));
    }

    @GetMapping("/products")
    public List<Map<String,Object>> products(@AuthenticationPrincipal TenantContext context) {
        return jdbc.queryForList("""
                SELECT id,sku,name,category,category_id AS categoryId,image,CAST(gallery_json AS CHAR) AS galleryJson,
                       subtitle,description,COALESCE(old_price,price) AS price,
                       IF(old_price>price,price,NULL) AS salePrice,stock_count AS stockCount,active
                FROM storefront_product WHERE tenant_id=? AND deleted_at IS NULL ORDER BY name
                """, tenant(context));
    }

    @PostMapping("/products")
    @Transactional(transactionManager="transactionManager")
    public void create(@AuthenticationPrincipal TenantContext context, @Valid @RequestBody ProductInput input) {
        String tenant = tenant(context);
        String id = UUID.randomUUID().toString();
        int stock = input.initialStock() == null ? 0 : input.initialStock();
        jdbc.update("""
                INSERT INTO storefront_product
                (tenant_id,id,sku,name,category,category_id,subtitle,description,price,old_price,active,in_stock,stock_count,
                 variants_json,specs_json,benefits_json)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,JSON_ARRAY(),JSON_ARRAY(),JSON_ARRAY())
                """, tenant, id, input.sku().strip(), input.name(), category(tenant,input.categoryId()),
                java.util.Objects.toString(input.categoryId(),null), input.subtitle(), input.description(),
                input.effectivePrice(), input.salePrice()==null ? null : input.price(), input.active(), stock > 0, stock);
        photos.replace(tenant,id,input.gallery());
    }

    @PutMapping("/products/{id}")
    @Transactional(transactionManager="transactionManager")
    public void edit(@AuthenticationPrincipal TenantContext context, @PathVariable String id,
                     @Valid @RequestBody ProductInput input) {
        String tenant = tenant(context);
        changed(jdbc.update("""
                UPDATE storefront_product SET sku=?,name=?,category=?,category_id=?,subtitle=?,description=?,
                    old_price=?,price=?,active=? WHERE tenant_id=? AND id=? AND deleted_at IS NULL
                """, input.sku().strip(), input.name(), category(tenant,input.categoryId()),
                java.util.Objects.toString(input.categoryId(),null), input.subtitle(), input.description(),
                input.salePrice()==null ? null : input.price(),input.effectivePrice(),input.active(),tenant,id));
        photos.replace(tenant,id,input.gallery());
    }

    /** Retire a listing without deleting order history or reusing its identity. */
    @DeleteMapping("/products/{id}")
    public void retire(@AuthenticationPrincipal TenantContext context, @PathVariable String id) {
        changed(jdbc.update("""
                UPDATE storefront_product SET active=FALSE,deleted_at=CURRENT_TIMESTAMP(6),sku=NULL,category_id=NULL
                WHERE tenant_id=? AND id=? AND deleted_at IS NULL
                """, tenant(context), id));
    }

    public record Stock(@NotNull @Min(-10000000) @Max(10000000) Integer delta) {}

    /** Apply a delta atomically so a concurrent order cannot be overwritten by an old form. */
    @PostMapping("/products/{id}/stock")
    public void stock(@AuthenticationPrincipal TenantContext context, @PathVariable String id,
                      @Valid @RequestBody Stock input) {
        changed(jdbc.update("""
                UPDATE storefront_product SET in_stock=(stock_count+?>0), stock_count=stock_count+?
                WHERE tenant_id=? AND id=? AND deleted_at IS NULL AND stock_count+? BETWEEN 0 AND 100000000
                """, input.delta(), input.delta(), tenant(context), id, input.delta()));
    }

    private static void changed(int rows) {
        if (rows != 1) throw StorefrontException.conflict("UPDATE_FAILED", "ردیف یا مقدار موجودی معتبر نیست.");
    }

    public record Shipping(@NotBlank @Size(max=120) String title, @NotBlank @Size(max=100) String eta,
            @NotNull @PositiveOrZero @Max(1000000000) Long fee, boolean active) {}

    @GetMapping("/shipping")
    public List<Map<String,Object>> shipping(@AuthenticationPrincipal TenantContext context) {
        return jdbc.queryForList("""
                SELECT id,title,eta_label AS eta,base_fee AS fee,active FROM storefront_shipping_method WHERE tenant_id=?
                """, tenant(context));
    }

    @PostMapping("/shipping")
    public void addShipping(@AuthenticationPrincipal TenantContext context, @Valid @RequestBody Shipping input) {
        String id = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO storefront_shipping_method (tenant_id,id,code,title,eta_label,base_fee,active,time_slots_json)
                VALUES (?,?,?,?,?,?,?,JSON_ARRAY())
                """, tenant(context), id, id, input.title(), input.eta(), input.fee(), input.active());
    }

    @PutMapping("/shipping/{id}")
    public void editShipping(@AuthenticationPrincipal TenantContext context, @PathVariable String id,
                             @Valid @RequestBody Shipping input) {
        changed(jdbc.update("""
                UPDATE storefront_shipping_method SET title=?,eta_label=?,base_fee=?,active=? WHERE tenant_id=? AND id=?
                """, input.title(), input.eta(), input.fee(), input.active(), tenant(context), id));
    }

    @DeleteMapping("/shipping/{id}")
    public void removeShipping(@AuthenticationPrincipal TenantContext context, @PathVariable String id) {
        changed(jdbc.update("DELETE FROM storefront_shipping_method WHERE tenant_id=? AND id=?",tenant(context),id));
    }

    @DeleteMapping("/payments/{id}")
    public void removePayment(@AuthenticationPrincipal TenantContext context, @PathVariable String id) {
        String tenant = tenant(context);
        int removed = jdbc.update("""
                DELETE FROM storefront_payment_method WHERE tenant_id=? AND id=? AND code IN ('cod','card_to_card')
                AND NOT EXISTS (SELECT 1 FROM storefront_order WHERE tenant_id=? AND payment_method_id=?
                                AND status IN ('PENDING_PAYMENT','AWAITING_VERIFICATION'))
                """,tenant,id,tenant,id);
        if (removed != 1) throw StorefrontException.conflict("PAYMENT_IN_USE","روش موجود نیست یا پرداخت در انتظار دارد.");
    }

    public record Payment(@NotNull @Pattern(regexp="cod|card_to_card") String code,
            @NotBlank @Size(max=120) String title, @Size(max=100) String bankName,
            @Size(max=16) String cardNumber, @Size(max=120) String accountHolder, boolean active) {}

    @GetMapping("/payments")
    public List<Map<String,Object>> payments(@AuthenticationPrincipal TenantContext context) {
        return jdbc.queryForList("""
                SELECT id,code,title,active,bank_details_json->>'$.bankName' AS bankName,
                    bank_details_json->>'$.cardNumber' AS cardNumber,bank_details_json->>'$.accountHolder' AS accountHolder
                FROM storefront_payment_method WHERE tenant_id=? AND code IN ('card_to_card','cod')
                """, tenant(context));
    }

    /** The method code is unique per tenant; submitting it again updates that method. */
    @PostMapping("/payments")
    public void payment(@AuthenticationPrincipal TenantContext context, @Valid @RequestBody Payment input) {
        boolean card = "card_to_card".equals(input.code());
        if (card && input.active() && (input.bankName() == null || input.bankName().isBlank()
                || input.accountHolder() == null || input.accountHolder().isBlank()
                || input.cardNumber() == null || !input.cardNumber().matches("[0-9]{16}")))
            throw StorefrontException.badRequest("INVALID_BANK", "نام بانک، صاحب حساب و شماره کارت ۱۶ رقمی الزامی است.");
        jdbc.update("""
                INSERT INTO storefront_payment_method (tenant_id,id,code,title,active,bank_details_json)
                VALUES (?,?,?,?,?,IF(?,JSON_OBJECT('bankName',?,'cardNumber',?,'accountHolder',?),NULL))
                ON DUPLICATE KEY UPDATE title=VALUES(title),active=VALUES(active),bank_details_json=VALUES(bank_details_json)
                """, tenant(context), UUID.randomUUID().toString(), input.code(), input.title(), input.active(),
                card, input.bankName(), input.cardNumber(), input.accountHolder());
    }
}
