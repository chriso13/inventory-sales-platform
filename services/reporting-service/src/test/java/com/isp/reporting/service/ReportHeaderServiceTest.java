package com.isp.reporting.service;

import com.isp.common.web.BusinessException;
import com.isp.reporting.domain.ReportHeader;
import com.isp.reporting.repo.ReportHeaderRepository;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReportHeaderServiceTest {

    private final ReportHeaderRepository repo = mock(ReportHeaderRepository.class);
    private final ReportHeaderService service = new ReportHeaderService(repo);

    private static ReportHeader header(String name, boolean isDefault) {
        ReportHeader h = new ReportHeader();
        h.setName(name);
        h.setCompanyName("Island Market LLC");
        h.setAccentColor("#2e7d32");
        h.setDefaultHeader(isDefault);
        return h;
    }

    @Test
    void duplicateNameIsRejected() {
        when(repo.existsByNameIgnoreCase("Main")).thenReturn(true);
        assertThatThrownBy(() -> service.create(header("Main", false)))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(repo, never()).saveAndFlush(any());
    }

    @Test
    void newDefaultClearsTheOldOneBeforeSaving() {
        when(repo.saveAndFlush(any(ReportHeader.class))).thenAnswer(i -> i.getArgument(0));
        ReportHeader saved = service.create(header("Main", true));
        InOrder order = inOrder(repo);
        order.verify(repo).clearDefaultExcept(saved.getId());
        order.verify(repo).saveAndFlush(saved);
        assertThat(saved.getAccentColor()).isEqualTo("#2E7D32");   // normalised to upper case
    }

    @Test
    void notDefaultDoesNotTouchTheOthers() {
        when(repo.saveAndFlush(any(ReportHeader.class))).thenAnswer(i -> i.getArgument(0));
        service.create(header("Second", false));
        verify(repo, never()).clearDefaultExcept(any());
    }

    @Test
    void resolveUsesTheChosenHeaderOtherwiseTheDefaultOtherwiseNothing() {
        ReportHeader chosen = header("Chosen", false);
        ReportHeader def = header("Default", true);
        when(repo.findById(chosen.getId())).thenReturn(Optional.of(chosen));
        when(repo.findByDefaultHeaderTrue()).thenReturn(Optional.of(def));
        assertThat(service.resolve(chosen.getId())).isSameAs(chosen);
        assertThat(service.resolve(null)).isSameAs(def);

        when(repo.findByDefaultHeaderTrue()).thenReturn(Optional.empty());
        assertThat(service.resolve(null)).isNull();
    }

    @Test
    void unknownHeaderIsNotFound() {
        UUID id = UUID.randomUUID();
        when(repo.findById(id)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.resolve(id))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> service.delete(id)).isInstanceOf(BusinessException.class);
    }

    @Test
    void blankOptionalFieldsBecomeNull() {
        when(repo.saveAndFlush(any(ReportHeader.class))).thenAnswer(i -> i.getArgument(0));
        ReportHeader h = header("Blank", false);
        h.setTagline("   ");
        h.setFooterText("");
        ReportHeader saved = service.create(h);
        assertThat(saved.getTagline()).isNull();
        assertThat(saved.getFooterText()).isNull();
    }
}
