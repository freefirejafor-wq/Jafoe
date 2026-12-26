#!/usr/bin/env python3
"""
CineNova Smart Delta Patch Generator & Verifier (`CNDELTA1` format).

Uses a rolling Adler-32 checksum over 4 KiB blocks so unchanged native `.so` libraries,
assets, and resources match at ANY arbitrary byte offset even after `.dex` shifts!
Reconstructs the EXACT byte-for-byte signed APK so APK Signature v2/v3 stays 100% valid.

Usage:
  python3 scripts/apk_delta.py create <old.apk> <new.apk> <out.cndelta>
  python3 scripts/apk_delta.py apply  <old.apk> <patch.cndelta> <out.apk>
  python3 scripts/apk_delta.py selftest
"""
import gzip
import hashlib
import os
import struct
import sys
import zlib

MAGIC = b"CNDELTA1"
OP_EOF = 0
OP_COPY = 1
OP_DATA = 2
BLOCK_SIZE = 4096
MOD_ADLER = 65521


def _adler32_init(buf: bytes) -> tuple[int, int]:
    v = zlib.adler32(buf, 1)
    return v & 0xFFFF, (v >> 16) & 0xFFFF


def create_patch(old_path: str, new_path: str, patch_path: str) -> dict:
    with open(old_path, "rb") as f:
        old_data = f.read()
    with open(new_path, "rb") as f:
        new_data = f.read()

    old_len = len(old_data)
    new_len = len(new_data)
    target_sha = hashlib.sha256(new_data).digest()

    # Index non-overlapping 4 KiB blocks of old_data by Adler-32 -> (blake2b_8, offset)
    index: dict[int, list[tuple[bytes, int]]] = {}
    for off in range(0, old_len - BLOCK_SIZE + 1, BLOCK_SIZE):
        blk = old_data[off : off + BLOCK_SIZE]
        w = zlib.adler32(blk, 1)
        s = hashlib.blake2b(blk, digest_size=8).digest()
        bucket = index.get(w)
        if bucket is None:
            index[w] = [(s, off)]
        elif len(bucket) < 4:
            bucket.append((s, off))

    ops: list[tuple] = []
    literal_buf = bytearray()

    def flush_literals():
        if literal_buf:
            ops.append((OP_DATA, bytes(literal_buf)))
            literal_buf.clear()

    pos = 0
    copied_bytes = 0
    mv_old = memoryview(old_data)
    mv_new = memoryview(new_data)
    a = b = 0
    have_rolling = False

    while pos + BLOCK_SIZE <= new_len:
        if not have_rolling:
            a, b = _adler32_init(mv_new[pos : pos + BLOCK_SIZE])
            have_rolling = True
        w = (b << 16) | a
        bucket = index.get(w)
        matched_off = -1
        if bucket is not None:
            s = hashlib.blake2b(mv_new[pos : pos + BLOCK_SIZE], digest_size=8).digest()
            for cand_s, cand_off in bucket:
                if cand_s == s and mv_old[cand_off : cand_off + BLOCK_SIZE] == mv_new[pos : pos + BLOCK_SIZE]:
                    matched_off = cand_off
                    break

        if matched_off >= 0:
            old_off = matched_off
            match_len = BLOCK_SIZE
            max_ext = min(old_len - old_off, new_len - pos)
            while match_len + 65536 <= max_ext and mv_old[old_off + match_len : old_off + match_len + 65536] == mv_new[pos + match_len : pos + match_len + 65536]:
                match_len += 65536
            while match_len + 4096 <= max_ext and mv_old[old_off + match_len : old_off + match_len + 4096] == mv_new[pos + match_len : pos + match_len + 4096]:
                match_len += 4096
            while match_len < max_ext and old_data[old_off + match_len] == new_data[pos + match_len]:
                match_len += 1

            # Extend backward into literal_buf to recover pre-block boundary bytes
            forward_len = match_len
            back = 0
            max_back = min(old_off, len(literal_buf))
            while back < max_back and old_data[old_off - 1 - back] == literal_buf[-1 - back]:
                back += 1
            if back > 0:
                del literal_buf[-back:]
                old_off -= back
                match_len += back

            flush_literals()
            ops.append((OP_COPY, old_off, match_len))
            copied_bytes += match_len
            pos += forward_len
            have_rolling = False
        else:
            out_byte = new_data[pos]
            literal_buf.append(out_byte)
            if pos + BLOCK_SIZE < new_len:
                in_byte = new_data[pos + BLOCK_SIZE]
                a = (a - out_byte + in_byte) % MOD_ADLER
                b = (b - (BLOCK_SIZE * out_byte) + a - 1) % MOD_ADLER
            else:
                have_rolling = False
            pos += 1

    if pos < new_len:
        literal_buf.extend(mv_new[pos:new_len])
    flush_literals()

    with gzip.open(patch_path, "wb", compresslevel=6) as gz:
        gz.write(MAGIC)
        gz.write(struct.pack(">Q", new_len))
        gz.write(target_sha)
        for op in ops:
            if op[0] == OP_COPY:
                _, off, length = op
                gz.write(struct.pack(">BQI", OP_COPY, off, length))
            else:
                _, data = op
                gz.write(struct.pack(">BI", OP_DATA, len(data)))
                gz.write(data)
        gz.write(struct.pack(">B", OP_EOF))

    patch_size = os.path.getsize(patch_path)
    return {
        "old_size": old_len,
        "new_size": new_len,
        "patch_size": patch_size,
        "copied_bytes": copied_bytes,
        "savings_pct": round((1.0 - patch_size / max(1, new_len)) * 100.0, 1),
        "target_sha256": target_sha.hex(),
    }


def apply_patch(old_path: str, patch_path: str, out_path: str) -> str:
    with open(old_path, "rb") as f:
        old_data = f.read()
    h = hashlib.sha256()
    with gzip.open(patch_path, "rb") as gz, open(out_path, "wb") as out:
        magic = gz.read(8)
        assert magic == MAGIC, f"Bad magic: {magic!r}"
        expected_size = struct.unpack(">Q", gz.read(8))[0]
        expected_sha = gz.read(32)
        written = 0
        while True:
            b = gz.read(1)
            if not b:
                break
            op = b[0]
            if op == OP_EOF:
                break
            elif op == OP_COPY:
                off, length = struct.unpack(">QI", gz.read(12))
                chunk = old_data[off : off + length]
                assert len(chunk) == length
                out.write(chunk)
                h.update(chunk)
                written += length
            elif op == OP_DATA:
                length = struct.unpack(">I", gz.read(4))[0]
                chunk = gz.read(length)
                assert len(chunk) == length
                out.write(chunk)
                h.update(chunk)
                written += length
            else:
                raise ValueError(f"Unknown opcode {op}")
        assert written == expected_size, f"Size mismatch {written} != {expected_size}"
        assert h.digest() == expected_sha, "SHA-256 mismatch!"
    return h.hexdigest()


def selftest():
    import tempfile
    rng = os.urandom
    # Simulate a 2 MB APK where 1.8 MB is unchanged .so libs (with shifted offset!) and 200 KB is changed .dex
    shared_a = rng(900_000)
    shared_b = rng(900_000)
    old_apk = shared_a + rng(180_000) + shared_b + rng(20_000)
    new_apk = shared_a + rng(195_123) + shared_b + rng(22_000)
    with tempfile.TemporaryDirectory() as td:
        p_old = os.path.join(td, "old.apk")
        p_new = os.path.join(td, "new.apk")
        p_pat = os.path.join(td, "upd.cndelta")
        p_out = os.path.join(td, "out.apk")
        open(p_old, "wb").write(old_apk)
        open(p_new, "wb").write(new_apk)
        stats = create_patch(p_old, p_new, p_pat)
        sha = apply_patch(p_old, p_pat, p_out)
        assert open(p_out, "rb").read() == new_apk
        print("SELFTEST OK:", stats, "verified_sha256:", sha[:16] + "...")


if __name__ == "__main__":
    if len(sys.argv) >= 2 and sys.argv[1] == "selftest":
        selftest()
    elif len(sys.argv) == 5 and sys.argv[1] == "create":
        info = create_patch(sys.argv[2], sys.argv[3], sys.argv[4])
        print(info)
    elif len(sys.argv) == 5 and sys.argv[1] == "apply":
        sha = apply_patch(sys.argv[2], sys.argv[3], sys.argv[4])
        print("OK sha256=" + sha)
    else:
        print("Usage: apk_delta.py [create|apply|selftest] ...")
        sys.exit(2)
