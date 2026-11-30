package com.qrwait.organization.repository;

import com.qrwait.organization.entity.Organization;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface OrganizationRepository extends JpaRepository<Organization , UUID> {
}
