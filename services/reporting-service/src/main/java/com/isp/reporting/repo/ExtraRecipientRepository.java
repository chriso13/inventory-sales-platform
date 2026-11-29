package com.isp.reporting.repo;

import com.isp.reporting.domain.ExtraRecipient;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ExtraRecipientRepository extends JpaRepository<ExtraRecipient, UUID> {
    boolean existsByEmailIgnoreCase(String email);
    boolean existsByEmailIgnoreCaseAndIdNot(String email, UUID id);
    List<ExtraRecipient> findByActiveTrueOrderByName();
    List<ExtraRecipient> findAllByOrderByName();
}
