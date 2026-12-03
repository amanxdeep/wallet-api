package com.wallet.wallet_api.repository;

import com.wallet.wallet_api.entity.Account;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<Account, UUID> {
    @Query("select a.balancePaise from Account a where a.id = :accountId")
    Optional<Long> findBalance(@Param("accountId") UUID accountId);

    // Checking funds in the UPDATE makes the check and debit atomic.
    @Modifying
    @Query("""
            update Account a
            set a.balancePaise = a.balancePaise - :amountPaise
            where a.id = :accountId and a.balancePaise >= :amountPaise
            """)
    int debitIfFunded(@Param("accountId") UUID accountId, @Param("amountPaise") long amountPaise);

    @Modifying
    @Query("""
            update Account a
            set a.balancePaise = a.balancePaise + :amountPaise
            where a.id = :accountId and a.balancePaise <= :maxBalanceBeforeCredit
            """)
    int creditIfWithinRange(@Param("accountId") UUID accountId, @Param("amountPaise") long amountPaise,
            @Param("maxBalanceBeforeCredit") long maxBalanceBeforeCredit);
}
