package com.wallet.wallet_api.dto;

import java.time.Instant;

public record ErrorResponse(Instant timestamp, int status, String code, String message,
                            String path, String requestId) {}
