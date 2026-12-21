"""Generate public synthetic PDF fixtures with no real financial data."""
from pathlib import Path


def pdf(lines, catalog_extra=""):
    operators = "BT /F1 11 Tf 40 760 Td 16 TL "
    for line in lines:
        escaped = line.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
        operators += f"({escaped}) Tj T* "
    stream = (operators + "ET").encode("ascii")
    objects = [
        f"<< /Type /Catalog /Pages 2 0 R {catalog_extra} >>".encode(),
        b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
        f"<< /Length {len(stream)} >>\nstream\n".encode() + stream + b"\nendstream",
    ]
    result = bytearray(b"%PDF-1.4\n")
    offsets = [0]
    for number, payload in enumerate(objects, 1):
        offsets.append(len(result))
        result.extend(f"{number} 0 obj\n".encode() + payload + b"\nendobj\n")
    xref = len(result)
    result.extend(f"xref\n0 {len(offsets)}\n0000000000 65535 f \n".encode())
    for offset in offsets[1:]:
        result.extend(f"{offset:010d} 00000 n \n".encode())
    result.extend(f"trailer\n<< /Size {len(offsets)} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode())
    return bytes(result)


def write_fixtures(directory):
    (directory / "synthetic-text-statement.pdf").write_bytes(pdf([
        "Bank statement",
        "Statement period: March 2025",
        "Date | Description | Debit | Credit | Reference | Currency",
        "2025-03-02 | Sample Train transit | 8.50 | 0 | PDF-1 | INR",
        "2025-03-05 | Sample Payroll | 0 | 60.00 | PDF-2 | INR",
    ]))
    (directory / "synthetic-invoice.pdf").write_bytes(pdf([
        "TAX INVOICE",
        "Invoice number: SYNTHETIC-48",
        "Invoice date: 2025-03-01",
        "Currency: INR",
        "Total due: INR 16.50",
    ]))
    (directory / "synthetic-no-text.pdf").write_bytes(pdf([]))
    (directory / "synthetic-active-marker.pdf").write_bytes(pdf(["Control fixture"], "/OpenAction [3 0 R /Fit]"))


if __name__ == "__main__":
    write_fixtures(Path(__file__).parent)
