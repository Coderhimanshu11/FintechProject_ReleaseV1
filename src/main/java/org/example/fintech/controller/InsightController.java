package org.example.fintech.controller;

import lombok.RequiredArgsConstructor;
import org.example.fintech.dto.response.SpendingInsightsResponse;
import org.example.fintech.service.InsightService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.security.Principal;

@RestController
@RequestMapping("/api/v1/insights")
@RequiredArgsConstructor
public class InsightController {

    private final InsightService insightService;

    @GetMapping("/spending")
    public SpendingInsightsResponse spending(Principal principal) {
        return insightService.spending(principal.getName());
    }
}
