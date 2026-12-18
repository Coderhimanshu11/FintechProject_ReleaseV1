package org.example.fintech.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.example.fintech.dto.request.LoanApplyRequest;
import org.example.fintech.dto.request.PayEmiRequest;
import org.example.fintech.dto.response.EmiScheduleEntryResponse;
import org.example.fintech.dto.response.LoanResponse;
import org.example.fintech.service.LoanService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/api/v1/loans")
@RequiredArgsConstructor
public class LoanController {

    private final LoanService loanService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public LoanResponse apply(Principal principal, @Valid @RequestBody LoanApplyRequest request) {
        return loanService.apply(principal.getName(), request);
    }

    @GetMapping
    public List<LoanResponse> myLoans(Principal principal) {
        return loanService.myLoans(principal.getName());
    }

    @GetMapping("/{id}/schedule")
    public List<EmiScheduleEntryResponse> schedule(Principal principal, @PathVariable Long id) {
        return loanService.schedule(principal.getName(), id);
    }

    @PostMapping("/{id}/pay-emi")
    public LoanResponse payEmi(Principal principal, @PathVariable Long id,
                               @Valid @RequestBody(required = false) PayEmiRequest request) {
        return loanService.payEmi(principal.getName(), id, request != null ? request : PayEmiRequest.defaults());
    }
}
