"""Read one bounded file, emit JSON, and exit without persisting raw bytes."""
import json
import resource
import sys

resource.setrlimit(resource.RLIMIT_AS, (256 * 1024 * 1024, 256 * 1024 * 1024))
resource.setrlimit(resource.RLIMIT_CPU, (3, 4))

from app.parsing import MAX_BYTES, ParseIssue, extract_document, parse_statement  # noqa: E402


def main():
    operation, file_type, profile = sys.argv[1:]
    data = sys.stdin.buffer.read(MAX_BYTES + 1)
    try:
        if not data or len(data) > MAX_BYTES:
            raise ParseIssue("FILE_SIZE")
        result = parse_statement(data, file_type, profile) if operation == "statement" else extract_document(data)
    except ParseIssue as error:
        result = {"error": error.code}
    except MemoryError:
        result = {"error": "PARSE_LIMIT"}
    print(json.dumps(result, ensure_ascii=True, separators=(",", ":")))


if __name__ == "__main__":
    main()
