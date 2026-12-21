package com.finguard.finance;

import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.finguard.security.SessionPrincipal;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import static com.finguard.finance.LedgerModels.*;

@RestController
@RequestMapping("/api/v1")
class LedgerController {
    private final LedgerAccounts accounts;
    private final LedgerTransactions transactions;

    LedgerController(LedgerAccounts accounts, LedgerTransactions transactions) {
        this.accounts = accounts;
        this.transactions = transactions;
    }

    @GetMapping("/accounts")
    Map<String, List<Account>> accounts(@AuthenticationPrincipal SessionPrincipal user,
                                        @RequestParam(defaultValue = "false") boolean includeArchived) {
        return Map.of("items", accounts.accounts(user.userId(), includeArchived));
    }

    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<Account> createAccount(@AuthenticationPrincipal SessionPrincipal user,
                                          @Valid @RequestBody AccountCreate input) {
        Account account = accounts.createAccount(user, input);
        return created("accounts", account.id(), account.revision(), account);
    }

    @GetMapping("/accounts/{id}")
    ResponseEntity<Account> account(@AuthenticationPrincipal SessionPrincipal user, @PathVariable UUID id) {
        Account account = accounts.account(user.userId(), id);
        return withRevision(account.revision(), account);
    }

    @PatchMapping("/accounts/{id}")
    ResponseEntity<Account> editAccount(@AuthenticationPrincipal SessionPrincipal user, @PathVariable UUID id,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String version,
            @Valid @RequestBody AccountEdit input) {
        Account account = accounts.editAccount(user, id, revision(version), input);
        return withRevision(account.revision(), account);
    }

    @DeleteMapping("/accounts/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void archiveAccount(@AuthenticationPrincipal SessionPrincipal user, @PathVariable UUID id,
                        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String version) {
        accounts.archiveAccount(user, id, revision(version));
    }

    @GetMapping("/categories")
    Map<String, List<Category>> categories(@AuthenticationPrincipal SessionPrincipal user,
                                            @RequestParam(defaultValue = "false") boolean includeArchived) {
        return Map.of("items", accounts.categories(user.userId(), includeArchived));
    }

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<Category> createCategory(@AuthenticationPrincipal SessionPrincipal user,
                                            @Valid @RequestBody CategoryInput input) {
        Category category = accounts.createCategory(user, input);
        return created("categories", category.id(), category.revision(), category);
    }

    @GetMapping("/categories/{id}")
    ResponseEntity<Category> category(@AuthenticationPrincipal SessionPrincipal user, @PathVariable UUID id) {
        Category category = accounts.category(user.userId(), id);
        return withRevision(category.revision(), category);
    }

    @PatchMapping("/categories/{id}")
    ResponseEntity<Category> editCategory(@AuthenticationPrincipal SessionPrincipal user, @PathVariable UUID id,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String version,
            @Valid @RequestBody CategoryInput input) {
        Category category = accounts.editCategory(user, id, revision(version), input);
        return withRevision(category.revision(), category);
    }

    @DeleteMapping("/categories/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void archiveCategory(@AuthenticationPrincipal SessionPrincipal user, @PathVariable UUID id,
                         @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String version) {
        accounts.archiveCategory(user, id, revision(version));
    }

    @GetMapping("/transactions")
    Page<Transaction> search(@AuthenticationPrincipal SessionPrincipal user,
            @RequestParam(required = false) UUID accountId, @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) Direction direction,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String search, @RequestParam(required = false) String sort,
            @RequestParam(required = false) Integer limit, @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "false") boolean includeDeleted) {
        return transactions.search(user.userId(), new TransactionQuery(accountId, categoryId, direction,
            from, to, search, sort, limit, cursor, includeDeleted));
    }

    @PostMapping("/transactions")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<Transaction> createTransaction(@AuthenticationPrincipal SessionPrincipal user,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody TransactionInput input) {
        Transaction transaction = transactions.create(user, key, input);
        return created("transactions", transaction.id(), transaction.revision(), transaction);
    }

    @GetMapping("/transactions/{id}")
    ResponseEntity<Transaction> transaction(@AuthenticationPrincipal SessionPrincipal user, @PathVariable UUID id) {
        Transaction transaction = transactions.get(user.userId(), id);
        return withRevision(transaction.revision(), transaction);
    }

    @PatchMapping("/transactions/{id}")
    ResponseEntity<Transaction> editTransaction(@AuthenticationPrincipal SessionPrincipal user, @PathVariable UUID id,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String version,
            @Valid @RequestBody TransactionInput input) {
        Transaction transaction = transactions.update(user, id, revision(version), input);
        return withRevision(transaction.revision(), transaction);
    }

    @DeleteMapping("/transactions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteTransaction(@AuthenticationPrincipal SessionPrincipal user, @PathVariable UUID id,
                           @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String version) {
        transactions.delete(user, id, revision(version));
    }

    @GetMapping("/transactions/{id}/history")
    Map<String, List<History>> history(@AuthenticationPrincipal SessionPrincipal user, @PathVariable UUID id,
                                      @RequestParam(required = false) Long before,
                                      @RequestParam(defaultValue = "25") int limit) {
        return Map.of("items", transactions.history(user.userId(), id, before, limit));
    }

    private static long revision(String value) {
        if (value == null || !value.matches("\"[0-9]{1,18}\"")) {
            throw new LedgerFailure(HttpStatus.PRECONDITION_REQUIRED, "REVISION_REQUIRED", "Send the current record ETag.");
        }
        return Long.parseLong(value.substring(1, value.length() - 1));
    }

    private static <T> ResponseEntity<T> withRevision(long revision, T value) {
        return ResponseEntity.ok().eTag("\"" + revision + "\"").body(value);
    }

    private static <T> ResponseEntity<T> created(String collection, UUID id, long revision, T value) {
        return ResponseEntity.created(URI.create("/api/v1/" + collection + "/" + id))
            .eTag("\"" + revision + "\"").body(value);
    }
}
