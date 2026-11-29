package com.isp.inventory.service;

import com.isp.inventory.repo.ReservationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/** Releases stock held by sales that never completed (abandoned carts, crashed POS, lost payment). */
@Component
public class ReservationExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(ReservationExpiryJob.class);

    private final ReservationRepository reservations;
    private final ReservationService service;

    public ReservationExpiryJob(ReservationRepository reservations, ReservationService service) {
        this.reservations = reservations;
        this.service = service;
    }

    @Scheduled(fixedDelayString = "${inventory.reservation.expiry-check-ms:60000}")
    public void expireStaleReservations() {
        for (UUID id : reservations.findExpiredIds(Instant.now(), PageRequest.of(0, 100))) {
            try {
                service.expire(id);
            } catch (Exception e) {
                log.warn("Could not expire reservation {}: {}", id, e.toString());
            }
        }
    }
}
