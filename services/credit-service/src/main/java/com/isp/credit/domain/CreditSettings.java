package com.isp.credit.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** The single settings row (id = 1). */
@Entity
@Table(name = "credit_settings")
@Getter
@Setter
@NoArgsConstructor
public class CreditSettings {
    @Id
    private Integer id = 1;
    private int paymentTermDays = 30;
    private int reminderDaysBefore = 3;
    private boolean remindersEnabled = true;
    private Instant updatedAt = Instant.now();
    private String updatedBy;
}
