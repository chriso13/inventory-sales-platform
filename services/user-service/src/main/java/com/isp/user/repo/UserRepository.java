package com.isp.user.repo;

import com.isp.user.domain.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    boolean existsByUsername(String username);

    boolean existsByEmail(String email);

    boolean existsByRoles_Id(UUID roleId);

    long countByActiveTrueAndRoles_Name(String roleName);

    @Query("select u from User u where lower(u.username) like :q or lower(u.email) like :q or lower(u.fullName) like :q")
    Page<User> search(@Param("q") String likePattern, Pageable pageable);

    /** Active users holding a permission through any of their roles (e.g. report recipients). */
    @Query("select distinct u from User u join u.roles r join r.permissions p where u.active = true and p.code = :code")
    java.util.List<User> findActiveWithPermission(@Param("code") String code);

    /** Loads roles and permissions in one query (used for JWT claims). */
    @Query("select distinct u from User u left join fetch u.roles r left join fetch r.permissions where u.id = :id")
    Optional<User> findWithAuthorities(@Param("id") UUID id);
}
