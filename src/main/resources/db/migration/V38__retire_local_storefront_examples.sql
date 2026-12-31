UPDATE storefront_product SET active=FALSE WHERE tenant_id='00000000-0000-0000-0000-000000000001'
    AND id IN ('fdg-01','fdg-02','fdg-03','fdg-04','fdg-05','fdg-06','fdg-07','fdg-08');
UPDATE storefront_course SET active=FALSE WHERE tenant_id='00000000-0000-0000-0000-000000000001'
    AND id IN ('crs-01','crs-02','crs-03','crs-04','crs-05','crs-06');
UPDATE storefront_article SET active=FALSE WHERE tenant_id='00000000-0000-0000-0000-000000000001'
    AND id IN ('art-01','art-02','art-03');
UPDATE storefront_testimonial SET active=FALSE WHERE tenant_id='00000000-0000-0000-0000-000000000001'
    AND id IN ('t-01','t-02','t-03');
UPDATE storefront_shipping_method SET active=FALSE WHERE tenant_id='00000000-0000-0000-0000-000000000001'
    AND id IN ('shp-express','shp-pishtaz','shp-tipax','shp-pickup');
UPDATE storefront_payment_method SET active=FALSE WHERE tenant_id='00000000-0000-0000-0000-000000000001'
    AND id IN ('pay-shaparak','pay-card','pay-cod');
UPDATE storefront_coupon SET active=FALSE WHERE tenant_id='00000000-0000-0000-0000-000000000001'
    AND code IN ('FANDOGH10','WELCOME150','FREESHIP');
