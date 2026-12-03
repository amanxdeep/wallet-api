package com.wallet.wallet_api;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
// Rebuild the context for each test so it gets its own SQLite file and connection pool.
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class TransferHttpIntegrationTests {
    @TempDir
    static Path databaseDirectory;

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        Path file = databaseDirectory.resolve(UUID.randomUUID() + ".db");
        registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + file);
    }

    @Autowired
    MockMvc mvc;

    @Test
    void successfulTransferCommitsDebitAndCredit() throws Exception {
        String source = createFundedAccount();
        String destination = createAccount();
        transfer(source, destination, 300).andExpect(status().isNoContent()).andExpect(content().string(""));
        assertBalance(source, 700);
        assertBalance(destination, 300);
    }

    @Test
    void insufficientFundsLeavesBothBalancesUnchanged() throws Exception {
        String source = createFundedAccount();
        String destination = createAccount();
        transfer(source, destination, 1001).andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"));
        assertBalance(source, 1000);
        assertBalance(destination, 0);
    }

    @Test
    void missingDestinationRollsBackDebit() throws Exception {
        String source = createFundedAccount();
        transfer(source, UUID.randomUUID().toString(), 300).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
        assertBalance(source, 1000);
    }

    @Test
    void missingSourceLeavesDestinationBalanceUnchanged() throws Exception {
        String destination = createFundedAccount();
        transfer(UUID.randomUUID().toString(), destination, 300).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
        assertBalance(destination, 1000);
    }

    @Test
    void destinationOverflowRollsBackDebit() throws Exception {
        String source = createAccount();
        deposit(source, 1).andExpect(status().isOk());
        String destination = createAccount();
        deposit(destination, Long.MAX_VALUE).andExpect(status().isOk());
        assertBalance(destination, Long.MAX_VALUE);

        transfer(source, destination, 1).andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("BALANCE_OVERFLOW"));
        assertBalance(source, 1);
        assertBalance(destination, Long.MAX_VALUE);
    }

    @Test
    void sameAccountIsRejectedEvenWhenAccountDoesNotExist() throws Exception {
        String id = UUID.randomUUID().toString();
        transfer(id, id, 1).andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("SAME_ACCOUNT_TRANSFER"));
    }

    @Test
    void invalidTransferBodiesLeaveBothBalancesUnchanged() throws Exception {
        String source = createFundedAccount();
        String destination = createAccount();
        String accounts = "\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\"".formatted(source, destination);

        for (String fields : List.of(
                "", ",\"amountPaise\":10.5", ",\"amountPaise\":\"100\"", ",\"amountPaise\":1e0",
                ",\"amountPaise\":0", ",\"amountPaise\":-1", ",\"amountPaise\":9223372036854775808",
                ",\"amountPaise\":null", ",\"amountPaise\":1,\"unexpected\":true")) {
            postTransfer("{" + accounts + fields + "}").andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
            assertBalance(source, 1000);
            assertBalance(destination, 0);
        }
    }

    @Test
    void concurrentTransfersCannotSpendTheSameFunds() throws Exception {
        String source = createFundedAccount();
        String destination = createAccount();
        CyclicBarrier start = new CyclicBarrier(2);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> transferAfter(start, source, destination));
            var second = executor.submit(() -> transferAfter(start, source, destination));

            List<Integer> statuses = List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));
            assertEquals(List.of(204, 422), statuses.stream().sorted().toList());
        }
        assertBalance(source, 300);
        assertBalance(destination, 700);
    }

    private int transferAfter(CyclicBarrier start, String source, String destination) throws Exception {
        start.await(10, TimeUnit.SECONDS);
        var response = transfer(source, destination, 700).andReturn().getResponse();
        if (response.getStatus() == 422) {
            assertEquals("INSUFFICIENT_FUNDS", JsonPath.read(response.getContentAsString(), "$.code"));
        }
        return response.getStatus();
    }

    private String createAccount() throws Exception {
        String body = mvc.perform(post("/api/v1/accounts")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.balancePaise").value(0)).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.accountId");
    }

    private String createFundedAccount() throws Exception {
        String id = createAccount();
        deposit(id, 1000).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accountId").value(id))
                .andExpect(jsonPath("$.data.balancePaise").value(1000));
        return id;
    }

    private ResultActions deposit(String id, long amount) throws Exception {
        return mvc.perform(post("/api/v1/accounts/{id}/deposits", id).contentType("application/json")
                .content("{\"amountPaise\":%d}".formatted(amount)));
    }

    private ResultActions transfer(String source, String destination, long amount) throws Exception {
        String body = """
                {"fromAccountId":"%s","toAccountId":"%s","amountPaise":%d}
                """.formatted(source, destination, amount);
        return postTransfer(body);
    }

    private ResultActions postTransfer(String body) throws Exception {
        return mvc.perform(post("/api/v1/transfers").contentType("application/json").content(body));
    }

    private void assertBalance(String id, long expected) throws Exception {
        mvc.perform(get("/api/v1/accounts/{id}/balance", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accountId").value(id))
                .andExpect(jsonPath("$.data.balancePaise").value(expected));
    }
}
