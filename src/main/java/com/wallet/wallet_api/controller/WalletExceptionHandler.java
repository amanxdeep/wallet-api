package com.wallet.wallet_api.controller;

import com.wallet.wallet_api.dto.ErrorResponse;
import com.wallet.wallet_api.exception.AccountNotFoundException;
import com.wallet.wallet_api.exception.BalanceOverflowException;
import com.wallet.wallet_api.exception.InsufficientFundsException;
import com.wallet.wallet_api.exception.SameAccountTransferException;
import java.time.Instant;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@Slf4j
@RestControllerAdvice
class WalletExceptionHandler extends ResponseEntityExceptionHandler {
    @ExceptionHandler(AccountNotFoundException.class)
    ResponseEntity<Object> accountNotFound(AccountNotFoundException exception, WebRequest request) {
        return error(HttpStatus.NOT_FOUND, "ACCOUNT_NOT_FOUND", exception.getMessage(), HttpHeaders.EMPTY, request);
    }

    @ExceptionHandler(InsufficientFundsException.class)
    ResponseEntity<Object> insufficientFunds(InsufficientFundsException exception, WebRequest request) {
        return error(HttpStatus.UNPROCESSABLE_CONTENT, "INSUFFICIENT_FUNDS", exception.getMessage(),
                HttpHeaders.EMPTY, request);
    }

    @ExceptionHandler(SameAccountTransferException.class)
    ResponseEntity<Object> sameAccountTransfer(SameAccountTransferException exception, WebRequest request) {
        return error(HttpStatus.UNPROCESSABLE_CONTENT, "SAME_ACCOUNT_TRANSFER", exception.getMessage(),
                HttpHeaders.EMPTY, request);
    }

    @ExceptionHandler(BalanceOverflowException.class)
    ResponseEntity<Object> balanceOverflow(BalanceOverflowException exception, WebRequest request) {
        return error(HttpStatus.UNPROCESSABLE_CONTENT, "BALANCE_OVERFLOW", exception.getMessage(),
                HttpHeaders.EMPTY, request);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> unexpectedFailure(Exception exception, WebRequest request) {
        return handleExceptionInternal(exception, null, HttpHeaders.EMPTY, HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        // Replace framework error bodies with the wallet envelope while preserving HTTP headers.
        if (status.is5xxServerError()) {
            log.error("Request {} failed ({})", requestId(request), exception.getClass().getName());
            return error(status, "INTERNAL_ERROR", "The request could not be completed.", headers, request);
        }
        if (status.value() == HttpStatus.BAD_REQUEST.value()) {
            return error(status, "INVALID_REQUEST", "Check the request body and account IDs.", headers, request);
        }
        HttpStatus knownStatus = HttpStatus.resolve(status.value());
        String message = knownStatus == null ? "The request was rejected." : knownStatus.getReasonPhrase() + ".";
        return error(status, "HTTP_" + status.value(), message, headers, request);
    }

    private ResponseEntity<Object> error(HttpStatusCode status, String code, String message,
            HttpHeaders headers, WebRequest request) {
        String requestId = requestId(request);
        String path = ((ServletWebRequest) request).getRequest().getRequestURI();
        return ResponseEntity.status(status)
                .headers(headers)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ErrorResponse(Instant.now(), status.value(), code, message, path, requestId));
    }

    private String requestId(WebRequest request) {
        String requestId = (String) request.getAttribute(WalletWebConfiguration.REQUEST_ID_ATTRIBUTE,
                WebRequest.SCOPE_REQUEST);
        if (requestId == null) {
            requestId = UUID.randomUUID().toString();
            request.setAttribute(WalletWebConfiguration.REQUEST_ID_ATTRIBUTE, requestId, WebRequest.SCOPE_REQUEST);
            var response = ((ServletWebRequest) request).getResponse();
            if (response != null) {
                response.setHeader(WalletWebConfiguration.REQUEST_ID_HEADER, requestId);
            }
        }
        return requestId;
    }
}
