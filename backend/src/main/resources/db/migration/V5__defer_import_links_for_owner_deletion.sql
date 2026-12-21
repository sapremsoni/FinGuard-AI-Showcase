-- The owner cascade removes all three linked records in the same transaction.
-- Check the constraints at commit, after the cascades finish.
ALTER TABLE statement_imports
    ALTER CONSTRAINT statement_imports_owner_id_account_id_fkey DEFERRABLE INITIALLY DEFERRED;
ALTER TABLE statement_import_rows
    ALTER CONSTRAINT statement_import_rows_owner_id_category_id_fkey DEFERRABLE INITIALLY DEFERRED;
ALTER TABLE transactions
    ALTER CONSTRAINT transactions_import_row_owner DEFERRABLE INITIALLY DEFERRED;
