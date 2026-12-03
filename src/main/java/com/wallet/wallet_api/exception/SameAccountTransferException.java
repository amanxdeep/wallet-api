package com.wallet.wallet_api.exception;

public class SameAccountTransferException extends RuntimeException {
    public SameAccountTransferException() {
        super("Source and destination accounts must differ.");
    }
}
