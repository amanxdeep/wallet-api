package com.wallet.wallet_api;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class ExistingSqliteAccountIntegrationTests {
    private static final String ACCOUNT_ID = "30ae46bb-10a5-48a1-8367-fc4a449af623";
    private static final long BALANCE = 3_000_000_000L;

    @TempDir
    static Path databaseDirectory;

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) throws SQLException {
        String url = "jdbc:sqlite:" + databaseDirectory.resolve("existing.db");
        try (var connection = DriverManager.getConnection(url)) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("schema.sql"));
            try (var insert = connection.prepareStatement("INSERT INTO accounts (id, balance_paise) VALUES (?, ?)")) {
                insert.setString(1, ACCOUNT_ID);
                insert.setLong(2, BALANCE);
                insert.executeUpdate();
            }
        }
        registry.add("spring.datasource.url", () -> url);
    }

    @Autowired
    MockMvc mvc;

    @Test
    void readsAndUpdatesAnAccountCreatedBeforeStartup() throws Exception {
        assertBalance(BALANCE);
        mvc.perform(post("/api/v1/accounts/{id}/deposits", ACCOUNT_ID)
                        .contentType("application/json").content("{\"amountPaise\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balancePaise").value(BALANCE + 1));
        assertBalance(BALANCE + 1);
    }

    private void assertBalance(long expected) throws Exception {
        mvc.perform(get("/api/v1/accounts/{id}/balance", ACCOUNT_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accountId").value(ACCOUNT_ID))
                .andExpect(jsonPath("$.data.balancePaise").value(expected));
    }
}
