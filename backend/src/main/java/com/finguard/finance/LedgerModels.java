package com.finguard.finance;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

final class LedgerModels {
    private LedgerModels() {}

    enum AccountType { CHECKING, SAVINGS, CASH, CREDIT, OTHER }
    enum Direction { INCOME, EXPENSE }
    enum Scope { INCOME, EXPENSE, BOTH }
    enum Action { CREATED, UPDATED, DELETED }

    record AccountCreate(@NotBlank @Size(max = 100) String name,
                         @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
                         @NotNull AccountType type, @NotBlank @Size(max = 21) @JsonDeserialize(using = DecimalStringDeserializer.class) String openingAmount,
                         @NotNull LocalDate openingDate) {}
    record AccountEdit(@NotBlank @Size(max = 100) String name, @NotNull AccountType type) {}
    record Account(UUID id, String name, String currency, AccountType type, String openingAmount,
                   LocalDate openingDate, String balance, String totalIncome, String totalExpense,
                   long transactionCount, long revision, boolean archived) {}

    record CategoryInput(@NotBlank @Size(max = 100) String name, @NotNull Scope scope) {}
    record Category(UUID id, String name, Scope scope, long revision, boolean archived) {}

    record TransactionInput(@NotNull UUID accountId, UUID categoryId, @NotNull LocalDate postedOn,
                            @NotNull Direction direction, @NotBlank @Size(max = 20) @JsonDeserialize(using = DecimalStringDeserializer.class) String amount,
                            @NotBlank @Size(max = 160) String merchant, @Size(max = 120) String sourceRef,
                            boolean allowDuplicate) {}
    record Transaction(UUID id, UUID accountId, String accountName, String currency, UUID categoryId,
                       String categoryName, LocalDate postedOn, Direction direction, String amount,
                       String merchant, String source, String sourceRef, long revision,
                       Instant createdAt, Instant updatedAt, boolean deleted) {}
    record TransactionQuery(UUID accountId, UUID categoryId, Direction direction, LocalDate from,
                            LocalDate to, String search, String sort, Integer limit, String cursor, boolean includeDeleted) {}
    record History(long revision, Action action, Instant occurredAt, Transaction transaction) {}
    record Page<T>(List<T> items, String nextCursor) {}
}
