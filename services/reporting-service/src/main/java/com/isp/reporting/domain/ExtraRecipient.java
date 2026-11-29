package com.isp.reporting.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "extra_recipients")
@Getter
@Setter
@NoArgsConstructor
public class ExtraRecipient {
    @Id
    private UUID id = UUID.randomUUID();
    private String email;
    private String name;
    private String language = "en";
    private boolean weekly = true;
    private boolean monthly = true;
    private boolean annual = true;
    private boolean active = true;
    private Instant createdAt = Instant.now();

    public boolean wants(ReportType type) {
        return switch (type) {
            case WEEKLY -> weekly;
            case MONTHLY -> monthly;
            case ANNUAL -> annual;
            case CUSTOM -> false;
        };
    }
}
