package com.isp.reporting.service;

import com.isp.reporting.domain.ExtraRecipient;
import com.isp.reporting.domain.ReportType;
import com.isp.reporting.service.RecipientService.UserContact;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RecipientMergeTest {

    private static ExtraRecipient extra(String email, boolean weekly) {
        ExtraRecipient r = new ExtraRecipient();
        r.setEmail(email);
        r.setName("Extra");
        r.setWeekly(weekly);
        return r;
    }

    @Test
    void usersAndExtrasAreMergedWithoutDuplicateEmails() {
        var users = List.of(new UserContact(UUID.randomUUID(), "ann", "Ann Lee", "ann@shop.com", "fr"),
                new UserContact(UUID.randomUUID(), "nomail", "No Mail", null, "en"));
        var extras = List.of(extra("ANN@shop.com", true), extra("boss@shop.com", true));
        var result = RecipientService.merge(users, extras, ReportType.WEEKLY);
        assertThat(result).extracting("email").containsExactly("ann@shop.com", "boss@shop.com");
        assertThat(result.get(0).language()).isEqualTo("fr");
    }

    @Test
    void extraRecipientsOnlyGetTheTypesTheyChose() {
        var extras = List.of(extra("a@shop.com", false), extra("b@shop.com", true));
        assertThat(RecipientService.merge(List.of(), extras, ReportType.WEEKLY)).extracting("email")
                .containsExactly("b@shop.com");
        assertThat(RecipientService.merge(List.of(), extras, ReportType.MONTHLY)).hasSize(2);
    }
}
