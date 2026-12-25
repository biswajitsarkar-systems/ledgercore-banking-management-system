-- ============================================================
-- LedgerCore — Banking Management System
-- Flyway Migration V2: Enforce DB-Level Append-Only Immutability on ledger_entries
-- Target Database: MySQL 8.4 LTS (InnoDB)
-- ============================================================

CREATE TRIGGER trg_ledger_entries_no_update
BEFORE UPDATE ON ledger_entries
FOR EACH ROW
    SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT = 'ledger_entries is append-only; UPDATE is prohibited.';

CREATE TRIGGER trg_ledger_entries_no_delete
BEFORE DELETE ON ledger_entries
FOR EACH ROW
    SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT = 'ledger_entries is append-only; DELETE is prohibited.';