package com.wallet.wallet_api.controller;

import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletResponse;
import java.math.BigInteger;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.format.FormatterRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.module.SimpleModule;

@Configuration(proxyBeanMethods = false)
class WalletWebConfiguration implements WebMvcConfigurer {
    static final String REQUEST_ID_HEADER = "X-Request-Id";
    static final String REQUEST_ID_ATTRIBUTE = WalletWebConfiguration.class.getName() + ".requestId";

    private static final BigInteger MAX_PAISE = BigInteger.valueOf(Long.MAX_VALUE);
    // Enforce the same hyphenated UUID format in path variables and JSON.
    private static final Pattern UUID_PATTERN =
            Pattern.compile("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");

    @Override
    public void addFormatters(FormatterRegistry registry) {
        registry.addConverter(String.class, UUID.class, value -> {
            if (!UUID_PATTERN.matcher(value).matches()) {
                throw new IllegalArgumentException("Expected a UUID.");
            }
            return UUID.fromString(value);
        });
    }

    @Bean
    JsonMapperBuilderCustomizer strictWalletJson() {
        SimpleModule module = new SimpleModule()
                .addDeserializer(Long.class, new AmountDeserializer())
                .addDeserializer(UUID.class, new AccountIdDeserializer());
        return builder -> builder
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .addModule(module);
    }

    @Bean
    Filter requestIdFilter() {
        return (request, response, chain) -> {
            String requestId = UUID.randomUUID().toString();
            request.setAttribute(REQUEST_ID_ATTRIBUTE, requestId);
            ((HttpServletResponse) response).setHeader(REQUEST_ID_HEADER, requestId);
            chain.doFilter(request, response);
        };
    }

    private static final class AmountDeserializer extends ValueDeserializer<Long> {
        @Override
        public Long deserialize(JsonParser parser, DeserializationContext context) {
            // Check the token before conversion to reject decimals, exponents, and numeric strings.
            if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
                return context.reportInputMismatch(Long.class, "Expected an integer amount in paise.");
            }
            BigInteger amount = parser.getBigIntegerValue();
            if (amount.signum() <= 0 || amount.compareTo(MAX_PAISE) > 0) {
                return context.reportInputMismatch(Long.class, "The amount is outside the supported range.");
            }
            return amount.longValueExact();
        }
    }

    private static final class AccountIdDeserializer extends ValueDeserializer<UUID> {
        @Override
        public UUID deserialize(JsonParser parser, DeserializationContext context) {
            if (!parser.hasToken(JsonToken.VALUE_STRING) || !UUID_PATTERN.matcher(parser.getString()).matches()) {
                return context.reportInputMismatch(UUID.class, "Expected a UUID.");
            }
            return UUID.fromString(parser.getString());
        }
    }
}
