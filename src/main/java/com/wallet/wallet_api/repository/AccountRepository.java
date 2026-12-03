package com.wallet.wallet_api.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class AccountRepository {
    private final JdbcTemplate jdbc;

    public void insert(UUID accountId) {
        int inserted = jdbc.update("INSERT INTO accounts (id) VALUES (?)", accountId.toString());
        if (inserted != 1) {
            throw new IllegalStateException("Expected to insert one account.");
        }
    }

    public Optional<Long> findBalance(UUID accountId) {
        return jdbc.queryForList("SELECT balance_paise FROM accounts WHERE id = ?",
                Long.class, accountId.toString()).stream().findFirst();
    }

    public boolean debitIfFunded(UUID accountId, long amountPaise) {
        // Checking funds in the UPDATE makes the check and debit atomic.
        int updated = jdbc.update("""
                UPDATE accounts SET balance_paise = balance_paise - ?
                WHERE id = ? AND balance_paise >= ?
                """, amountPaise, accountId.toString(), amountPaise);
        return updatedOneAccount(updated);
    }

    public boolean creditIfWithinRange(UUID accountId, long amountPaise) {
        // Bound the current balance before addition so the sum fits in a signed 64-bit integer.
        int updated = jdbc.update("""
                UPDATE accounts SET balance_paise = balance_paise + ?
                WHERE id = ? AND balance_paise <= ?
                """, amountPaise, accountId.toString(), Long.MAX_VALUE - amountPaise);
        return updatedOneAccount(updated);
    }

    private static boolean updatedOneAccount(int updated) {
        return switch (updated) {
            case 0 -> false;
            case 1 -> true;
            default -> throw new IllegalStateException("Unexpected account update count: " + updated);
        };
    }
}
