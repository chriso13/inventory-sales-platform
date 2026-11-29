package com.isp.user;

import com.isp.common.contract.BootstrapIds;
import com.isp.user.domain.Role;
import com.isp.user.domain.User;
import com.isp.user.repo.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the Flyway migrations on a real PostgreSQL and verifies the schema mapping + RBAC seed data. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class SeedDataIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @Autowired
    UserRepository users;

    @Test
    void seededAdminIsSuperAdminWithAllPermissions() {
        User admin = users.findWithAuthorities(BootstrapIds.ADMIN_USER_ID).orElseThrow();

        assertThat(admin.getUsername()).isEqualTo("admin");
        assertThat(admin.getRoles()).extracting(Role::getName).containsExactly(Role.SUPER_ADMIN);
        assertThat(admin.getRoles().iterator().next().getPermissions())
                .extracting(p -> p.getCode()).contains("USER_MANAGE", "ALL_BRANCHES", "USER_TRANSFER", "BRANCH_MANAGE");
        assertThat(admin.getBranchId()).isEqualTo(BootstrapIds.MAIN_BRANCH_ID);
    }

    @Test
    void exactlyOneActiveSuperAdminExistsAfterMigration() {
        assertThat(users.countByActiveTrueAndRoles_Name(Role.SUPER_ADMIN)).isEqualTo(1);
    }

    @Test
    void searchFindsUsersCaseInsensitively() {
        var page = users.search("%system admin%", org.springframework.data.domain.PageRequest.of(0, 10));
        assertThat(page.getTotalElements()).isEqualTo(1);
    }
}
