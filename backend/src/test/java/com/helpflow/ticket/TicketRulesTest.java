package com.helpflow.ticket;

import com.helpflow.common.ApiException;
import com.helpflow.ticket.TicketRecords.Candidate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Base64;

import static com.helpflow.ticket.TicketState.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TicketRulesTest {
    @Test
    void operatorTransitionsCannotSkipAssignmentOrApproval() {
        assertThat(NEW.operatorCanMoveTo(ASSIGNED)).isFalse();
        assertThat(ASSIGNED.operatorCanMoveTo(IN_PROGRESS)).isTrue();
        assertThat(IN_PROGRESS.operatorCanMoveTo(PENDING_APPROVAL)).isFalse();
        assertThat(PENDING_APPROVAL.operatorCanMoveTo(RESOLVED)).isFalse();
        assertThat(WAITING_CUSTOMER.operatorCanMoveTo(IN_PROGRESS)).isTrue();
        assertThat(RESOLVED.operatorCanMoveTo(CLOSED)).isTrue();
        assertThat(CLOSED.operatorCanMoveTo(IN_PROGRESS)).isFalse();
    }

    @Test
    void customerTransitionsAreLimitedToDecidingResolvedTickets() {
        RESOLVED.requireCustomerTransition(CLOSED);
        RESOLVED.requireCustomerTransition(IN_PROGRESS);
        for (TicketState source : TicketState.values()) {
            for (TicketState target : TicketState.values()) {
                if (source == RESOLVED && (target == CLOSED || target == IN_PROGRESS)) continue;
                assertThatThrownBy(() -> source.requireCustomerTransition(target))
                        .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.status()).isEqualTo(HttpStatus.CONFLICT));
            }
        }
    }

    @Test
    void uploadUsesVerifiedContentAndRejectsPathNamesAndWrongSignatures() throws Exception {
        byte[] image = Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+r9xkAAAAASUVORK5CYII=");
        var accepted = TicketUpload.read(List.of(new MockMultipartFile("files", "proof.png", "application/octet-stream", image)));
        assertThat(accepted.getFirst().mediaType()).isEqualTo("image/png");
        for (String name : List.of("../proof.png", "..\\proof.png", "proof.jpg", "proof.svg")) {
            var upload = new MockMultipartFile("files", name, "image/png", image);
            assertThatThrownBy(() -> TicketUpload.read(List.of(upload))).isInstanceOf(ApiException.class);
        }
        assertThatThrownBy(() -> TicketUpload.mediaType("pdf", "not a pdf".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ApiException.class);
    }

    @ParameterizedTest
    @CsvSource({"P1,4", "P2,12", "P3,24", "P4,72"})
    void priorityDeterminesSlaFromCreationTime(TicketPriority priority, long hours) {
        Instant created = Instant.parse("2026-11-25T03:00:00Z");
        assertThat(priority.dueAt(created)).isEqualTo(created.plus(hours, ChronoUnit.HOURS));
    }

    @Test
    void choosesFirstEligibleCandidateFromWorkloadOrderedRoster() {
        var leastLoaded = new Candidate(3, "客服一", 0);
        assertThat(TicketService.selectAssignee(List.of(leastLoaded, new Candidate(2, "客服二", 1))))
                .isEqualTo(leastLoaded);
        assertThatThrownBy(() -> TicketService.selectAssignee(List.of()))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.status()).isEqualTo(HttpStatus.CONFLICT));
    }
}
