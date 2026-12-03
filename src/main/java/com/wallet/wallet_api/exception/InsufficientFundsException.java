package com.wallet.wallet_api.exception;

public class InsufficientFundsException extends RuntimeException {
    public InsufficientFundsException() {
        super("The source account has insufficient funds.");
    }
}
