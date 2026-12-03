package com.wallet.wallet_api.service;

import com.wallet.wallet_api.dto.AccountResponse;

import java.util.UUID;

public interface WalletService {
    AccountResponse createAccount();

    AccountResponse deposit(UUID accountId, long amountPaise);

    void transfer(UUID fromAccountId, UUID toAccountId, long amountPaise);

    AccountResponse getBalance(UUID accountId);
}
