package com.wallet.wallet_api.service;

import com.wallet.wallet_api.dto.AccountResponse;
import com.wallet.wallet_api.entity.Account;
import com.wallet.wallet_api.exception.AccountNotFoundException;
import com.wallet.wallet_api.exception.BalanceOverflowException;
import com.wallet.wallet_api.exception.InsufficientFundsException;
import com.wallet.wallet_api.exception.SameAccountTransferException;
import com.wallet.wallet_api.repository.AccountRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class JpaWalletService implements WalletService {
    private final AccountRepository accounts;

    @Override
    @Transactional
    public AccountResponse createAccount() {
        Account account = accounts.save(new Account());
        return new AccountResponse(account.getId(), 0L);
    }

    @Override
    @Transactional
    public AccountResponse deposit(UUID accountId, long amountPaise) {
        requirePositiveAmount(amountPaise);
        credit(accountId, amountPaise);
        return new AccountResponse(accountId, balanceOf(accountId));
    }

    @Override
    @Transactional
    public void transfer(UUID fromAccountId, UUID toAccountId, long amountPaise) {
        requirePositiveAmount(amountPaise);
        if (fromAccountId.equals(toAccountId)) {
            throw new SameAccountTransferException();
        }
        if (accounts.debitIfFunded(fromAccountId, amountPaise) == 0) {
            // A zero-row debit can also mean the source account is missing.
            balanceOf(fromAccountId);
            throw new InsufficientFundsException();
        }
        // A credit exception rolls back the debit in the same transaction.
        credit(toAccountId, amountPaise);
    }

    @Override
    public AccountResponse getBalance(UUID accountId) {
        return new AccountResponse(accountId, balanceOf(accountId));
    }

    private long balanceOf(UUID accountId) {
        return accounts.findBalance(accountId).orElseThrow(AccountNotFoundException::new);
    }

    private void credit(UUID accountId, long amountPaise) {
        long maxBalanceBeforeCredit = Long.MAX_VALUE - amountPaise;
        if (accounts.creditIfWithinRange(accountId, amountPaise, maxBalanceBeforeCredit) == 0) {
            // Check account existence before reporting overflow.
            balanceOf(accountId);
            throw new BalanceOverflowException();
        }
    }

    private static void requirePositiveAmount(long amountPaise) {
        if (amountPaise <= 0) {
            throw new IllegalArgumentException("Amount must be positive.");
        }
    }
}
