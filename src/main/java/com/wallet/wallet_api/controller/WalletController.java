package com.wallet.wallet_api.controller;

import com.wallet.wallet_api.dto.AccountResponse;
import com.wallet.wallet_api.dto.ApiResponse;
import com.wallet.wallet_api.dto.DepositRequest;
import com.wallet.wallet_api.dto.TransferRequest;
import com.wallet.wallet_api.service.WalletService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class WalletController {
    private final WalletService walletService;

    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AccountResponse> createAccount(HttpServletRequest request) throws IOException {
        requireEmptyBody(request);
        return new ApiResponse<>(walletService.createAccount());
    }

    @PostMapping("/accounts/{accountId}/deposits")
    public ApiResponse<AccountResponse> deposit(@PathVariable UUID accountId,
            @Valid @RequestBody DepositRequest request) {
        return new ApiResponse<>(walletService.deposit(accountId, request.amountPaise()));
    }

    @PostMapping("/transfers")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void transfer(@Valid @RequestBody TransferRequest request) {
        walletService.transfer(request.fromAccountId(), request.toAccountId(), request.amountPaise());
    }

    @GetMapping("/accounts/{accountId}/balance")
    public ApiResponse<AccountResponse> getBalance(@PathVariable UUID accountId, HttpServletRequest request)
            throws IOException {
        requireEmptyBody(request);
        return new ApiResponse<>(walletService.getBalance(accountId));
    }

    private static void requireEmptyBody(HttpServletRequest request) throws IOException {
        // Read one byte to detect a body even when the request has no Content-Length.
        if (request.getInputStream().read() != -1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }
}
