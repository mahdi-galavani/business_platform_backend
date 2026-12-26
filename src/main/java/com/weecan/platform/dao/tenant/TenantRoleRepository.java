package com.weecan.platform.dao.tenant;

import com.weecan.platform.model.tenant.TenantRoleEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TenantRoleRepository extends JpaRepository<TenantRoleEntity, TenantRoleEntity.TenantRoleId> { }
