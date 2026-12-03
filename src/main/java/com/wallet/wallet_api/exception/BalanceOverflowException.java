package com.wallet.wallet_api.exception;

public class BalanceOverflowException extends RuntimeException {
    public BalanceOverflowException() {
        super("The resulting balance exceeds the supported range.");
    }
}
