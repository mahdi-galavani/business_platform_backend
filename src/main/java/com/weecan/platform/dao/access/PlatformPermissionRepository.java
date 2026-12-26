package com.weecan.platform.dao.access;

import com.weecan.platform.model.access.PlatformPermissionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlatformPermissionRepository extends JpaRepository<PlatformPermissionEntity, String> { }
