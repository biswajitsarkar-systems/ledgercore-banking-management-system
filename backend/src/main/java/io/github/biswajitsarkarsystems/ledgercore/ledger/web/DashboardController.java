package io.github.biswajitsarkarsystems.ledgercore.ledger.web;

import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.DashboardDtos.DashboardStatsResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.service.DashboardStatsService;
import io.github.biswajitsarkarsystems.ledgercore.security.AuthenticatedUser;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/dashboard")
public class DashboardController {

    private final DashboardStatsService dashboardStatsService;

    public DashboardController(DashboardStatsService dashboardStatsService) {
        this.dashboardStatsService = dashboardStatsService;
    }

    @GetMapping("/stats")
    public ResponseEntity<DashboardStatsResponse> getDashboardStats(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestParam(required = false) Long accountId,
            @RequestParam(defaultValue = "7") int days,
            @RequestParam(defaultValue = "false") boolean allAccounts) {
        return ResponseEntity.ok(dashboardStatsService.getStats(principal, accountId, days, allAccounts));
    }
}