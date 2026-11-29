package com.isp.credit.service;

import com.isp.credit.domain.CreditAccount;
import com.isp.credit.domain.CreditTransaction;
import com.isp.credit.domain.TransactionType;
import com.isp.credit.repo.CreditTransactionRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

/** Writes the audit ledger. Always called inside the transaction that changes the account. */
@Component
public class Ledger {

    private final CreditTransactionRepository repo;

    public Ledger(CreditTransactionRepository repo) {
        this.repo = repo;
    }

    public CreditTransaction record(CreditAccount a, TransactionType type, BigDecimal amount, UUID referenceId,
                                    String referenceNumber, String description, Actor actor) {
        return record(a, type, amount, referenceId, referenceNumber, description, actor, null);
    }

    /** branchId: where it happened; null for account-level changes (limit, status), which belong to the business. */
    public CreditTransaction record(CreditAccount a, TransactionType type, BigDecimal amount, UUID referenceId,
                                    String referenceNumber, String description, Actor actor, UUID branchId) {
        CreditTransaction t = new CreditTransaction();
        t.setBranchId(branchId);
        t.setAccountId(a.getId());
        t.setType(type);
        t.setAmount(amount);
        t.setOutstandingAfter(a.getOutstanding());
        t.setAvailableAfter(a.available());
        t.setLimitAfter(a.getCreditLimit());
        t.setStatusAfter(a.getStatus());
        t.setReferenceId(referenceId);
        t.setReferenceNumber(referenceNumber);
        t.setDescription(description == null ? null
                : description.length() > 400 ? description.substring(0, 400) : description);
        t.setCreatedBy(actor.id());
        t.setCreatedByName(actor.name());
        return repo.save(t);
    }
}
