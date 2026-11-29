package com.isp.user.repo;

import com.isp.user.domain.UserAssignment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserAssignmentRepository extends JpaRepository<UserAssignment, UUID> {
    List<UserAssignment> findByUserIdOrderByStartedAtDesc(UUID userId);
    Optional<UserAssignment> findByUserIdAndEndedAtIsNull(UUID userId);
}
