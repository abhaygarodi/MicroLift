package com.microlift.donationservice.controller;

import com.microlift.common.security.CurrentUser;
import com.microlift.donationservice.dto.ReconciliationResponses.Finding;
import com.microlift.donationservice.dto.ReconciliationResponses.Run;
import com.microlift.donationservice.dto.ReconciliationResponses.RunWithFindings;
import com.microlift.donationservice.service.ReconciliationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/reconciliation/runs")
@Tag(name = "Reconciliation", description = "The nightly check that the ledger, campaign totals, payouts and the"
        + " payment provider agree (administrators)")
public class ReconciliationController {

    private final ReconciliationService reconciliation;

    public ReconciliationController(ReconciliationService reconciliation) {
        this.reconciliation = reconciliation;
    }

    @GetMapping
    @Operation(summary = "The latest 30 runs, newest first")
    public List<Run> latest() {
        return reconciliation.latest().stream().map(Run::from).toList();
    }

    @GetMapping("/{id}")
    @Operation(summary = "One run and what it found")
    public RunWithFindings one(@PathVariable Long id) {
        return new RunWithFindings(Run.from(reconciliation.find(id)),
                reconciliation.findingsOf(id).stream().map(Finding::from).toList());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Start a run now",
            description = "Answers at once with the run in state RUNNING; read it again to see the result."
                    + " 409 while another run is going.")
    public Run start(@AuthenticationPrincipal Jwt jwt) {
        return Run.from(reconciliation.startManual(CurrentUser.from(jwt)));
    }
}
