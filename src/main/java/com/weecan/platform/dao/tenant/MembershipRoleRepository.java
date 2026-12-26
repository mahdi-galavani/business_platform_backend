package com.weecan.platform.dao.tenant;

import com.weecan.platform.model.tenant.MembershipRoleEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MembershipRoleRepository extends JpaRepository<MembershipRoleEntity, MembershipRoleEntity.MembershipRoleId> { }
