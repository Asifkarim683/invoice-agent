"""Seed synthetic demo invoices via the backend API for local demos.

Usage:
    python scripts/seed_demo.py --api-url http://localhost:8080/api/v1 --email <email> --password <password>

Requires synthetic fixture files under agents/tests/fixtures/invoices/.
Do not commit real invoices or credentials.
"""

from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import sys
import urllib.error
import urllib.request
import uuid

FIXTURES_DIR = Path(__file__).resolve().parent.parent / "agents" / "tests" / "fixtures" / "invoices"


def _post_json(url: str, payload: dict) -> dict:
    data = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(url, data=data, method="POST")
    req.add_header("Content-Type", "application/json")
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.loads(resp.read().decode("utf-8"))


def _upload_batch(url: str, token: str, files: list[Path]) -> list[dict]:
    boundary = f"----SeedBoundary{uuid.uuid4().hex}"
    chunks: list[bytes] = []
    for path in files:
        mime = "application/pdf" if path.suffix.lower() == ".pdf" else "image/png"
        chunks.append(f"--{boundary}\r\n".encode("ascii"))
        chunks.append(
            f'Content-Disposition: form-data; name="files"; filename="{path.name}"\r\n'
            f"Content-Type: {mime}\r\n\r\n".encode("utf-8")
        )
        chunks.append(path.read_bytes())
        chunks.append(b"\r\n")
    chunks.append(f"--{boundary}--\r\n".encode("ascii"))
    body = b"".join(chunks)

    req = urllib.request.Request(url, data=body, method="POST")
    req.add_header("Authorization", f"Bearer {token}")
    req.add_header("Content-Type", f"multipart/form-data; boundary={boundary}")
    with urllib.request.urlopen(req, timeout=60) as resp:
        return json.loads(resp.read().decode("utf-8"))


def main() -> int:
    parser = argparse.ArgumentParser(description="Upload synthetic demo invoices.")
    parser.add_argument("--api-url", default=os.getenv("DEMO_API_URL", "http://localhost:8080/api/v1"))
    parser.add_argument("--email", default=os.getenv("DEMO_EMAIL", ""))
    parser.add_argument("--password", default=os.getenv("DEMO_PASSWORD", ""))
    parser.add_argument("--count", type=int, default=5, help="Number of clean invoices to upload (max 10).")
    args = parser.parse_args()

    if not args.email or not args.password:
        print("Provide --email and --password (or set DEMO_EMAIL and DEMO_PASSWORD).", file=sys.stderr)
        return 1

    samples = sorted(FIXTURES_DIR.glob("invoice_*.pdf"))[: max(1, min(args.count, 10))]
    if not samples:
        print(f"No synthetic fixtures found in {FIXTURES_DIR}", file=sys.stderr)
        return 1

    base = args.api_url.rstrip("/")
    try:
        auth = _post_json(f"{base}/auth/login", {"email": args.email, "password": args.password})
        results = _upload_batch(f"{base}/invoices", auth["accessToken"], samples)
    except urllib.error.HTTPError as exc:
        print(f"HTTP error {exc.code}: {exc.reason}", file=sys.stderr)
        return 1

    for row in results:
        print(f"{row.get('filename')}: accepted={row.get('accepted')} invoiceId={row.get('invoiceId')}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
