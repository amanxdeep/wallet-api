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
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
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

    private String createAccount() throws Exception {
        String body = mvc.perform(post("/api/v1/accounts")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.balancePaise").value(0)).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accountId");
    }

    private String createFundedAccount() throws Exception {
        String id = createAccount();
        mvc.perform(post("/api/v1/accounts/{id}/deposits", id).contentType("application/json")
                        .content("{\"amountPaise\":1000}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.balancePaise").value(1000));
        return id;
    }

    private ResultActions transfer(String source, String destination, long amount) throws Exception {
        String body = """
                {"fromAccountId":"%s","toAccountId":"%s","amountPaise":%d}
                """.formatted(source, destination, amount);
        return mvc.perform(post("/api/v1/transfers").contentType("application/json").content(body));
    }

    private void assertBalance(String id, long expected) throws Exception {
        mvc.perform(get("/api/v1/accounts/{id}/balance", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.balancePaise").value(expected, Long.class));
    }
}
