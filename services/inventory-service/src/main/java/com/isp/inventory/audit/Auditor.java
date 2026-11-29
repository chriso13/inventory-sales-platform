package com.isp.inventory.audit;

import com.isp.common.audit.CurrentActor;
import com.isp.messaging.audit.AuditClient;
import com.isp.messaging.audit.AuditEvent;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Writes INVENTORY audit lines (a line can override with .sensitivity(...)). The signed-in person is filled in from the token; work done by an event (a card
 * confirmed by the processor, a sale completed after payment) is recorded as "System".
 */
@Component
public class Auditor {

    private final AuditClient audit;

    public Auditor(AuditClient audit) {
        this.audit = audit;
    }

    public AuditEvent.Builder line(String module, String action) {
        CurrentActor a = CurrentActor.get();
        AuditEvent.Builder b = AuditEvent.builder(module, action)
                .sensitivity(AuditEvent.INVENTORY)
                .branch(a.branchId())
                .ip(a.ip())
                .correlation(a.correlationId());
        return a.userId() == null ? b.actor(null, "System") : b.actor(a.userId(), a.name());
    }

    /** Joins the business transaction: the change and its audit line are saved together or not at all. */
    public void save(AuditEvent.Builder b) {
        audit.recordAnywhere(b.build());
    }

    /** Own transaction, so a refused or failed operation is still recorded after the business transaction rolls back. */
    public void saveSeparately(AuditEvent.Builder b) {
        audit.recordSeparately(b.build());
    }

    public static Map<String, Object> map(Object... keysAndValues) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keysAndValues.length; i += 2) {
            m.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return m;
    }
}
