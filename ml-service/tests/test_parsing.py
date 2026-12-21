from pathlib import Path
import subprocess

import pytest
from fastapi.testclient import TestClient

from app.main import MAX_BYTES, create_app, parse_one
from app.parsing import ParseIssue, extract_document, parse_statement

FIXTURES = Path(__file__).resolve().parents[2] / "tests" / "fixtures"
TOKEN = "fixture-credential" * 3
AUTH = {"Authorization": f"Bearer {TOKEN}", "Content-Type": "application/octet-stream"}


def fixture(name):
    return (FIXTURES / name).read_bytes()


def test_csv_retains_exact_decimal_and_normalizes_directions_and_line_errors():
    result = parse_statement(fixture("synthetic-statement.csv"), "CSV", "AUTO")
    assert result["layout"] == "DEBIT_CREDIT"
    rows = result["rows"]
    assert (rows[0]["postedOn"], rows[0]["direction"], rows[0]["amount"]) == ("2025-03-01", "EXPENSE", "0.1")
    assert (rows[1]["direction"], rows[1]["amount"]) == ("INCOME", "20.3")
    assert rows[3] == {"number": 5, "error": "INVALID_DATE"}
    assert rows[4]["currency"] == "USD"


def test_hdfc_adapter_handles_day_first_and_quoted_values():
    result = parse_statement(
        b'Date,Narration,Chq./Ref.No.,Value Dt,Withdrawal Amt.,Deposit Amt.,Closing Balance\n'
        b'04/03/25,"Transit, station",REF1,04/03/25,"1,234.50",0,"3,000.00"\n',
        "CSV", "HDFC",
    )
    assert result["rows"][0] == {
        "number": 2, "postedOn": "2025-03-04", "direction": "EXPENSE", "amount": "1234.5",
        "merchant": "Transit, station", "reference": "REF1", "currency": None,
    }


def test_signed_amount_adapter_does_not_accept_zero_or_guess_signs():
    result = parse_statement(b"Date,Description,Amount\n2025-01-01,Sample,-0.01\n2025-01-02,Empty,0\n",
                             "CSV", "SIGNED_AMOUNT")
    assert result["rows"][0]["direction"] == "EXPENSE"
    assert result["rows"][1]["error"] == "INVALID_AMOUNT"


@pytest.mark.parametrize(("content", "code"), [
    (b"Unrelated,Value\nTest,1\n", "UNSUPPORTED_LAYOUT"),
    (b'Date,Description,Amount\n2025-01-01,"unterminated\n', "INVALID_CSV"),
    (b"Date,Description,Amount,Debit,Credit\n2025-01-01,Test,5,0,5\n", "AMBIGUOUS_LAYOUT"),
    (b"Date,Description,Amount\n" + b"2025-01-01,Sample,1.00\n" * 501, "ROW_LIMIT"),
])
def test_rejects_unsupported_malformed_or_oversized_row_sets(content, code):
    with pytest.raises(ParseIssue, match=code):
        parse_statement(content, "CSV", "AUTO")


def test_text_pdf_statement_extracts_rows_from_printed_columns():
    rows = parse_statement(fixture("synthetic-text-statement.pdf"), "PDF", "AUTO")["rows"]
    assert [(row["direction"], row["amount"]) for row in rows] == [("EXPENSE", "8.5"), ("INCOME", "60")]


@pytest.mark.parametrize(("name", "code"), [
    ("synthetic-no-text.pdf", "SCANNED_PDF"),
    ("synthetic-active-marker.pdf", "ACTIVE_PDF"),
])
def test_pdf_requires_static_text(name, code):
    with pytest.raises(ParseIssue, match=code):
        extract_document(fixture(name))


def test_document_classification_and_fields_are_based_on_printed_evidence():
    result = extract_document(fixture("synthetic-invoice.pdf"))
    assert result["kind"] == "INVOICE"
    assert result["classificationEvidence"] == "HEADING_MATCH"
    assert {"name": "total", "value": "INR 16.50", "evidence": "EXPLICIT_LABEL"} in result["fields"]
    assert all(field["name"] != "period" for field in result["fields"])


def test_private_parser_requires_authentication_and_enforces_byte_limit():
    with TestClient(create_app(TOKEN)) as client:
        url = "/internal/v1/statements/parse?format=CSV"
        assert client.post(url, content=b"test").status_code == 401
        assert client.post(url, content=b"x" * (MAX_BYTES + 1), headers=AUTH).status_code == 413
        response = client.post(url, content=fixture("synthetic-statement.csv"), headers=AUTH)
        assert response.status_code == 200
        assert response.json()["rows"][1]["direction"] == "INCOME"


def test_worker_maps_deadline_to_controlled_error(monkeypatch):
    def timeout(*args, **kwargs):
        raise subprocess.TimeoutExpired("fixture", 5)
    monkeypatch.setattr(subprocess, "run", timeout)
    assert parse_one(b"test", "document", "PDF", "AUTO") == {"error": "PARSE_LIMIT"}
