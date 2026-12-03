package com.wallet.wallet_api.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record DepositRequest(@NotNull @Positive Long amountPaise) {}
