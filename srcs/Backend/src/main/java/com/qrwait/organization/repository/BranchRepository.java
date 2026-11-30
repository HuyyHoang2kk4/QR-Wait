package com.qrwait.organization.repository;

import com.qrwait.organization.entity.Branch;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BranchRepository extends JpaRepository<Branch, UUID> {

    List<Branch> findByOrganizationIdOrderByCreatedAtAsc(UUID organizationId);

    List<Branch> findByOrganizationIdAndIdInOrderByCreatedAtAsc(UUID organizationId, Collection<UUID> ids);

    @Query("SELECT b FROM Branch b JOIN FETCH b.organization WHERE b.id = :id")
    Optional<Branch> findWithOrganizationById(@Param("id") UUID id);
}
