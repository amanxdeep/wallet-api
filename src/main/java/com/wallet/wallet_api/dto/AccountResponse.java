package com.wallet.wallet_api.dto;

import java.util.UUID;

public record AccountResponse(UUID accountId, long balancePaise) {}
