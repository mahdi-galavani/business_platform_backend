package com.weecan.platform.config;

import java.util.Map;
import javax.sql.DataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.Database;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

/** واحد JPA مستقل را برای دیتابیس‌های محدود identity و provisioning می‌سازد؛ schema را تغییر نمی‌دهد. */
public final class PersistenceUnitFactory {
    private PersistenceUnitFactory() { }

    public static LocalContainerEntityManagerFactoryBean create(DataSource dataSource, String unitName,
            String... packagesToScan) {
        var vendor = new HibernateJpaVendorAdapter();
        vendor.setDatabase(Database.MYSQL);
        vendor.setGenerateDdl(false);

        var factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(dataSource);
        factory.setPackagesToScan(packagesToScan);
        factory.setPersistenceUnitName(unitName);
        factory.setJpaVendorAdapter(vendor);
        factory.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "none",
                "hibernate.boot.allow_jdbc_metadata_access", false,
                "hibernate.dialect", "org.hibernate.dialect.MySQLDialect"));
        return factory;
    }
}
