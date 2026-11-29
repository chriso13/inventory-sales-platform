package com.isp.inventory.repo;

import com.isp.inventory.domain.Reservation;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReservationRepository extends JpaRepository<Reservation, UUID> {

    Optional<Reservation> findBySaleId(UUID saleId);

    boolean existsBySaleId(UUID saleId);

    @Query("select r.id from Reservation r where r.status = com.isp.inventory.domain.ReservationStatus.RESERVED "
            + "and r.expiresAt < :now order by r.expiresAt")
    List<UUID> findExpiredIds(@Param("now") Instant now, Pageable pageable);
}
