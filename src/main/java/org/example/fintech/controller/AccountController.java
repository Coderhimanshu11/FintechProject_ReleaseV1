package org.example.fintech.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.example.fintech.dto.request.CreateAccountRequest;
import org.example.fintech.dto.response.AccountResponse;
import org.example.fintech.service.AccountService;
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
@RequestMapping("/api/v1/accounts")
@RequiredArgsConstructor
public class AccountController {

    private final AccountService accountService;

    @GetMapping
    public List<AccountResponse> myAccounts(Principal principal) {
        return accountService.getMyAccounts(principal.getName());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AccountResponse open(Principal principal, @Valid @RequestBody CreateAccountRequest request) {
        return accountService.openAccount(principal.getName(), request);
    }

    @GetMapping("/{accountNumber}")
    public AccountResponse get(Principal principal, @PathVariable String accountNumber) {
        return accountService.getAccount(principal.getName(), accountNumber);
    }
}
