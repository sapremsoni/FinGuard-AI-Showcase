"""Bounded, explicit statement adapters and deterministic document extraction."""
import csv
import io
import re
from dataclasses import dataclass
from datetime import date
from decimal import Decimal

from pypdf import PdfReader
from pypdf.errors import PdfReadError

MAX_BYTES = 2 * 1024 * 1024
MAX_ROWS = 500
MAX_TEXT = 100_000
MAX_PAGES = 30

CURRENCY = re.compile(r"[A-Z]{3}")
MONEY = re.compile(r"[+-]?(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+)(?:\.[0-9]{1,4})?")
CONTROL = re.compile(r"[\x00-\x08\x0b\x0c\x0e-\x1f\x7f]")


class ParseIssue(Exception):
    def __init__(self, code):
        super().__init__(code)
        self.code = code


@dataclass(frozen=True)
class Layout:
    name: str
    required: frozenset[str]
    description: str
    debit: str | None = None
    credit: str | None = None
    signed: str | None = None
    reference: str = "reference"


LAYOUTS = (
    Layout("HDFC", frozenset(("date", "narration", "withdrawal amt.", "deposit amt.")), "narration",
           "withdrawal amt.", "deposit amt.", reference="chq./ref.no."),
    Layout("DEBIT_CREDIT", frozenset(("date", "description", "debit", "credit")), "description",
           "debit", "credit"),
    Layout("SIGNED_AMOUNT", frozenset(("date", "description", "amount")), "description", signed="amount"),
)


def normalized_header(cells):
    return [" ".join(value.strip().casefold().split()) for value in cells]


def locate_header(records, requested):
    for offset, (_, raw) in enumerate(records[:40]):
        header = normalized_header(raw)
        if len(set(header)) != len(header):
            continue
        matches = [layout for layout in LAYOUTS if layout.required.issubset(header)
                   and (requested == "AUTO" or requested == layout.name)]
        if len(matches) > 1:
            raise ParseIssue("AMBIGUOUS_LAYOUT")
        if matches:
            return offset, header, matches[0]
    raise ParseIssue("UNSUPPORTED_LAYOUT")


def date_value(literal):
    if re.fullmatch(r"\d{4}-\d{2}-\d{2}", literal):
        return date.fromisoformat(literal)
    match = re.fullmatch(r"(\d{2})[/-](\d{2})[/-](\d{2}|\d{4})", literal)
    if not match:
        raise ValueError
    day, month, year = map(int, match.groups())
    if len(match.group(3)) == 2:
        year += 2000
    return date(year, month, day)


def amount_value(literal):
    if len(literal) > 32 or not MONEY.fullmatch(literal):
        raise ValueError
    value = Decimal(literal.replace(",", ""))
    if abs(value) >= Decimal(10) ** 15:
        raise ValueError
    return value


def normalized_row(number, cells, header, layout):
    if len(cells) != len(header):
        return {"number": number, "error": "COLUMN_COUNT"}
    fields = {name: value.strip() for name, value in zip(header, cells)}
    try:
        posted_on = date_value(fields["date"])
    except ValueError:
        return {"number": number, "error": "INVALID_DATE"}
    description = " ".join(fields[layout.description].split())
    reference = fields.get(layout.reference, "")
    currency = fields.get("currency", "").upper()
    if not description or len(description) > 160 or CONTROL.search(description):
        return {"number": number, "error": "INVALID_DESCRIPTION"}
    if len(reference) > 120 or CONTROL.search(reference):
        return {"number": number, "error": "INVALID_REFERENCE"}
    if currency and not CURRENCY.fullmatch(currency):
        return {"number": number, "error": "INVALID_CURRENCY"}
    try:
        if layout.signed:
            value = amount_value(fields[layout.signed])
            if value == 0:
                raise ValueError
            direction = "INCOME" if value > 0 else "EXPENSE"
            amount = abs(value)
        else:
            debit = amount_value(fields[layout.debit]) if fields[layout.debit] else Decimal(0)
            credit = amount_value(fields[layout.credit]) if fields[layout.credit] else Decimal(0)
            if min(debit, credit) < 0 or (debit > 0) == (credit > 0):
                raise ValueError
            amount, direction = (debit, "EXPENSE") if debit else (credit, "INCOME")
    except ValueError:
        return {"number": number, "error": "INVALID_AMOUNT"}
    return {
        "number": number, "postedOn": posted_on.isoformat(), "direction": direction,
        "amount": format(amount.normalize(), "f"), "merchant": description,
        "reference": reference or None, "currency": currency or None,
    }


def csv_records(data):
    try:
        text = data.decode("utf-8-sig")
    except UnicodeDecodeError as error:
        raise ParseIssue("INVALID_CSV") from error
    if CONTROL.search(text):
        raise ParseIssue("INVALID_CSV")
    reader = csv.reader(io.StringIO(text, newline=""), strict=True)
    result = []
    try:
        while True:
            number = reader.line_num + 1
            cells = next(reader, None)
            if cells is None:
                break
            if any(value.strip() for value in cells):
                result.append((number, cells))
                if len(result) > MAX_ROWS + 40:
                    raise ParseIssue("ROW_LIMIT")
    except csv.Error as error:
        raise ParseIssue("INVALID_CSV") from error
    return result


def check_pdf_container(reader):
    if reader.is_encrypted:
        raise ParseIssue("ENCRYPTED_PDF")
    root = reader.trailer["/Root"]
    names = root.get("/Names")
    if "/OpenAction" in root or "/AA" in root or "/AcroForm" in root:
        raise ParseIssue("ACTIVE_PDF")
    if names is not None:
        catalog = names.get_object()
        if "/JavaScript" in catalog or "/EmbeddedFiles" in catalog:
            raise ParseIssue("ACTIVE_PDF")


def pdf_text(data):
    if not data.startswith(b"%PDF-"):
        raise ParseIssue("INVALID_PDF")
    try:
        reader = PdfReader(io.BytesIO(data), strict=True)
        check_pdf_container(reader)
        if len(reader.pages) > MAX_PAGES:
            raise ParseIssue("PAGE_LIMIT")
        pages = []
        size = 0
        for page in reader.pages:
            if "/AA" in page or "/Annots" in page:
                # Restrict input to static pages. Linking and embedded media are outside this adapter.
                annotations = page.get("/Annots")
                if "/AA" in page or annotations is not None and len(annotations.get_object()) > 0:
                    raise ParseIssue("ACTIVE_PDF")
            text = page.extract_text() or ""
            size += len(text)
            if size > MAX_TEXT:
                raise ParseIssue("TEXT_LIMIT")
            pages.append(text)
    except (PdfReadError, ValueError, TypeError, KeyError, AttributeError, IndexError, RecursionError) as error:
        raise ParseIssue("INVALID_PDF") from error
    text = CONTROL.sub("", "\n".join(pages)).replace("\u0000", "")
    if not text.strip():
        raise ParseIssue("SCANNED_PDF")
    return text


def pdf_records(text):
    result = []
    for number, line in enumerate(text.splitlines(), 1):
        if "|" in line:
            separator = line.strip()
            if separator.startswith("|") and separator.endswith("|"):
                separator = separator[1:-1]
            cells = separator.split("|")
        elif "," in line:
            try:
                cells = next(csv.reader([line], strict=True))
            except csv.Error:
                cells = [line]
        else:
            cells = re.split(r"[ \t]{2,}", line.strip())
        if any(value.strip() for value in cells):
            result.append((number, cells))
    return result


def parse_statement(data, file_type, requested):
    records = csv_records(data) if file_type == "CSV" else pdf_records(pdf_text(data))
    offset, header, layout = locate_header(records, requested)
    rows = []
    for number, cells in records[offset + 1:]:
        if file_type == "PDF":
            if normalized_header(cells) == header:
                continue
            # PDF titles, totals and footers are kept out of the statement adapter.
            if len(cells) <= 1 and not re.match(r"^\s*\d{2,4}[-/]\d{2}[-/]\d{2,4}", cells[0]):
                continue
        rows.append(normalized_row(number, cells, header, layout))
        if len(rows) > MAX_ROWS:
            raise ParseIssue("ROW_LIMIT")
    if not rows:
        raise ParseIssue("NO_ROWS")
    return {"layout": layout.name, "rows": rows}


DOCUMENT_MARKERS = {
    "BANK_STATEMENT": re.compile(r"\b(?:bank|account) statement\b", re.I),
    "CREDIT_CARD_STATEMENT": re.compile(r"\bcredit card statement\b", re.I),
    "SALARY_SLIP": re.compile(r"\b(?:salary slip|pay slip|payslip|pay stub)\b", re.I),
    "INVOICE": re.compile(r"\b(?:tax invoice|invoice)\b", re.I),
    "RECEIPT": re.compile(r"\b(?:payment receipt|sales receipt|receipt)\b", re.I),
    "LOAN": re.compile(r"\b(?:loan agreement|loan statement|loan offer)\b", re.I),
}
FIELD_LABELS = {
    "reference": ("invoice number", "invoice no.", "receipt number", "loan reference", "statement reference"),
    "date": ("invoice date", "receipt date", "statement date", "pay date", "loan date"),
    "total": ("grand total", "total amount", "total due", "amount paid", "net pay", "principal amount",
              "closing balance", "amount due"),
    "currency": ("currency",),
    "period": ("statement period", "pay period", "billing period"),
}


def extract_document(data):
    text = pdf_text(data)
    heading = "\n".join(line.strip() for line in text.splitlines()[:12])
    candidates = [kind for kind, marker in DOCUMENT_MARKERS.items() if marker.search(heading)]
    kind = candidates[0] if len(candidates) == 1 else "UNKNOWN"
    fields = []
    for name, labels in FIELD_LABELS.items():
        pattern = re.compile(r"^\s*(?:" + "|".join(re.escape(label) for label in labels) + r")\s*:\s*(\S.*?)\s*$", re.I)
        values = {match.group(1).strip() for line in text.splitlines()
                  if (match := pattern.fullmatch(line)) and len(match.group(1)) <= 160}
        if len(values) == 1:
            fields.append({"name": name, "value": next(iter(values)), "evidence": "EXPLICIT_LABEL"})
    return {
        "kind": kind, "classificationEvidence": "HEADING_MATCH" if kind != "UNKNOWN" else "UNCLASSIFIED",
        "fields": fields, "text": text,
    }
