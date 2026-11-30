package com.qrwait.iam.repository;

import com.qrwait.iam.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    boolean existsByEmailIgnoreCase(String email);

    Optional<User> findByEmailIgnoreCase(String email);

    @Query("SELECT u FROM User u LEFT JOIN FETCH u.organization LEFT JOIN FETCH u.branches WHERE LOWER(u.email) = LOWER(:email)")
    Optional<User> findWithBranchesByEmailIgnoreCase(@Param("email") String email);

    @Query("SELECT u FROM User u LEFT JOIN FETCH u.organization LEFT JOIN FETCH u.branches WHERE u.id = :id")
    Optional<User> findWithBranchesById(@Param("id") UUID id);

    @Query("SELECT DISTINCT u FROM User u LEFT JOIN FETCH u.branches WHERE u.organization.id = :orgId ORDER BY u.createdAt DESC")
    List<User> findAllWithBranchesByOrganizationId(@Param("orgId") UUID orgId);
}
