#!/usr/bin/env python3
"""Restore the AES-256-GCM encrypted TV keystore using the private recovery key."""
import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("backup", type=Path)
    parser.add_argument("recovery_key", type=Path)
    parser.add_argument("destination", type=Path)
    args = parser.parse_args()
    backup = json.loads(args.backup.read_text())
    if backup.get("format") != "aes-256-gcm-v1":
        raise ValueError("Unexpected backup format")
    key = bytes.fromhex(args.recovery_key.read_text().strip())
    if len(key) != 32:
        raise ValueError("Expected a 256-bit recovery key")
    data = AESGCM(key).decrypt(base64.b64decode(backup["nonce_base64"], validate=True),
                               base64.b64decode(backup["ciphertext_base64"], validate=True),
                               backup["aad"].encode("utf-8"))
    if hashlib.sha256(data).hexdigest() != backup["original_sha256"]:
        raise ValueError("Keystore digest mismatch")
    # Never overwrite an existing key or create a world-readable private file.
    fd = os.open(args.destination, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(fd, "wb") as output:
        output.write(data)
    print("Keystore restored and verified. Keep the destination private.")

if __name__ == "__main__":
    main()
