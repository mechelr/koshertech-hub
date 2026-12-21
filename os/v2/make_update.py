#!/usr/bin/env python3
"""
KosherTech OS v2 update maker.

Makes a full, signed A/B system update (payload.bin) for KosherTech OS on the Jelly Star.

It starts from the base LineageOS release's own update (the same one installed in stage 1), so
everything the phone's update service needs (partition list, dynamic-partition groups, Virtual A/B
settings, boot images, firmware) is exactly what the base developer shipped and tested. Only
system, system_ext and product are replaced with KosherTech's images, and the whole update is
signed with the KosherTech key, which is the only key KosherTech OS accepts.

usage: make_update.py --base lineage-...zip --image system=system.img --image system_ext=... \
                      --image product=... --key key.pem --pub key.pub --out outdir
"""
import argparse, base64, hashlib, lzma, os, struct, sys, zipfile

import update_metadata_pb2 as um
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, utils

BLOCK = 4096
CHUNK = 2 * 1024 * 1024


def log(*a):
    print(*a, flush=True)


class Signer:
    def __init__(self, pem):
        self.key = serialization.load_pem_private_key(open(pem, "rb").read(), password=None)
        self.size = self.key.key_size // 8

    def blob(self, digest):
        s = um.Signatures()
        sig = s.signatures.add()
        sig.data = (self.key.sign(digest, padding.PKCS1v15(), utils.Prehashed(hashes.SHA256()))
                    if digest is not None else b"\0" * self.size)
        sig.unpadded_signature_size = self.size
        return s.SerializeToString()


def open_base_payload(zpath):
    """Returns (file object, offset of payload.bin inside the zip)."""
    z = zipfile.ZipFile(zpath)
    info = z.getinfo("payload.bin")
    if info.compress_type != zipfile.ZIP_STORED:
        raise SystemExit("payload.bin is compressed in the zip; expected stored")
    f = open(zpath, "rb")
    f.seek(info.header_offset)
    lh = f.read(30)
    n, m = struct.unpack("<HH", lh[26:30])
    return f, info.header_offset + 30 + n + m


def read_payload_header(f, off):
    f.seek(off)
    h = f.read(24)
    if h[:4] != b"CrAU" or struct.unpack(">Q", h[4:12])[0] != 2:
        raise SystemExit("base payload: not a v2 payload")
    msize = struct.unpack(">Q", h[12:20])[0]
    ssize = struct.unpack(">I", h[20:24])[0]
    man = um.DeltaArchiveManifest()
    man.ParseFromString(f.read(msize))
    data_start = off + 24 + msize + ssize
    return man, data_start


def full_ops(p, path, out, data_off):
    """Replace a partition's operations with a full image (REPLACE_XZ / REPLACE / ZERO)."""
    del p.operations[:]
    size = os.path.getsize(path)
    if size % BLOCK:
        raise SystemExit(f"{path}: size {size} is not a multiple of {BLOCK}")
    full = hashlib.sha256()
    block = 0
    with open(path, "rb") as f:
        while True:
            chunk = f.read(CHUNK)
            if not chunk:
                break
            full.update(chunk)
            nb = len(chunk) // BLOCK
            op = p.operations.add()
            e = op.dst_extents.add()
            e.start_block = block
            e.num_blocks = nb
            if chunk.count(0) == len(chunk):
                op.type = um.InstallOperation.ZERO
            else:
                xz = lzma.compress(chunk, format=lzma.FORMAT_XZ, check=lzma.CHECK_CRC32, preset=6)
                data = xz if len(xz) < len(chunk) else chunk
                op.type = um.InstallOperation.REPLACE_XZ if data is xz else um.InstallOperation.REPLACE
                op.data_offset = data_off
                op.data_length = len(data)
                op.data_sha256_hash = hashlib.sha256(data).digest()
                out.write(data)
                data_off += len(data)
            block += nb
    p.new_partition_info.size = size
    p.new_partition_info.hash = full.digest()
    # Verity is off on KosherTech OS (vbmeta flags 3): no hash tree / FEC for our images.
    for fld in ("hash_tree_data_extent", "hash_tree_extent", "hash_tree_algorithm", "hash_tree_salt",
                "fec_data_extent", "fec_extent", "fec_roots"):
        try:
            p.ClearField(fld)
        except ValueError:
            pass
    return data_off


def copy_ops(p, src, data_start, out, data_off):
    """Keep a partition exactly as the base update has it (data blobs copied byte for byte)."""
    for op in p.operations:
        if op.HasField("data_length") and op.data_length:
            src.seek(data_start + op.data_offset)
            blob = src.read(op.data_length)
            if op.HasField("data_sha256_hash") and hashlib.sha256(blob).digest() != op.data_sha256_hash:
                raise SystemExit(f"base payload: bad data in {p.partition_name}")
            op.data_offset = data_off
            out.write(blob)
            data_off += len(blob)
    return data_off


def build(base_zip, images, signer, out_dir):
    os.makedirs(out_dir, exist_ok=True)
    src, off = open_base_payload(base_zip)
    m, data_start = read_payload_header(src, off)
    names = [p.partition_name for p in m.partitions]
    log("base partitions:", names)
    for n in images:
        if n not in names:
            raise SystemExit(f"{n} is not in the base update")
    dpm = m.dynamic_partition_metadata
    log("dynamic groups:", [(g.name, g.size, list(g.partition_names)) for g in dpm.groups],
        "snapshot:", dpm.snapshot_enabled, "vabc:", getattr(dpm, "vabc_enabled", None))
    blobs = os.path.join(out_dir, "blobs.tmp")
    d = 0
    with open(blobs, "wb") as out:
        for p in m.partitions:
            if p.partition_name in images:
                old = p.new_partition_info.size
                d = full_ops(p, images[p.partition_name], out, d)
                log(f"  {p.partition_name}: KosherTech image, {old // 2**20} MB -> {p.new_partition_info.size // 2**20} MB")
                if p.HasField("estimate_cow_size") and p.estimate_cow_size < p.new_partition_info.size:
                    p.estimate_cow_size = p.new_partition_info.size + p.new_partition_info.size // 50
            else:
                d = copy_ops(p, src, data_start, out, d)
    m.ClearField("signatures_offset")
    m.ClearField("signatures_size")
    sig_len = len(signer.blob(None))
    m.signatures_offset = d
    m.signatures_size = sig_len
    manifest = m.SerializeToString()
    header = b"CrAU" + struct.pack(">Q", 2) + struct.pack(">Q", len(manifest)) + struct.pack(">I", sig_len)
    metadata = header + manifest
    meta_sig = signer.blob(hashlib.sha256(metadata).digest())
    assert len(meta_sig) == sig_len
    h = hashlib.sha256()
    h.update(metadata)
    h.update(meta_sig)
    with open(blobs, "rb") as f:
        for b in iter(lambda: f.read(1 << 22), b""):
            h.update(b)
    pay_sig = signer.blob(h.digest())
    out_path = os.path.join(out_dir, "payload.bin")
    with open(out_path, "wb") as o, open(blobs, "rb") as f:
        o.write(metadata)
        o.write(meta_sig)
        for b in iter(lambda: f.read(1 << 22), b""):
            o.write(b)
        o.write(pay_sig)
    os.remove(blobs)
    fh = hashlib.sha256()
    with open(out_path, "rb") as f:
        for b in iter(lambda: f.read(1 << 22), b""):
            fh.update(b)
    props = [
        "FILE_HASH=" + base64.b64encode(fh.digest()).decode(),
        "FILE_SIZE=" + str(os.path.getsize(out_path)),
        "METADATA_HASH=" + base64.b64encode(hashlib.sha256(metadata).digest()).decode(),
        "METADATA_SIZE=" + str(len(metadata)),
    ]
    open(os.path.join(out_dir, "payload_properties.txt"), "w").write("\n".join(props) + "\n")
    log("payload:", out_path, os.path.getsize(out_path) // 2**20, "MB; max_timestamp", m.max_timestamp)
    return out_path


def verify(payload, pub_pem, images):
    """Read the update back the way the phone does: signatures, then every block."""
    pub = serialization.load_pem_public_key(open(pub_pem, "rb").read())
    f = open(payload, "rb")
    h = f.read(24)
    msize = struct.unpack(">Q", h[12:20])[0]
    ssize = struct.unpack(">I", h[20:24])[0]
    man_b = f.read(msize)
    m = um.DeltaArchiveManifest()
    m.ParseFromString(man_b)
    ms = um.Signatures()
    ms.ParseFromString(f.read(ssize))
    pub.verify(ms.signatures[0].data, hashlib.sha256(h + man_b).digest(), padding.PKCS1v15(),
               utils.Prehashed(hashes.SHA256()))
    ds = 24 + msize + ssize
    dig = hashlib.sha256()
    f.seek(0)
    left = ds + m.signatures_offset
    while left:
        b = f.read(min(left, 1 << 22))
        dig.update(b)
        left -= len(b)
    ps = um.Signatures()
    ps.ParseFromString(f.read(m.signatures_size))
    pub.verify(ps.signatures[0].data, dig.digest(), padding.PKCS1v15(), utils.Prehashed(hashes.SHA256()))
    if f.read(1):
        raise SystemExit("verify: extra bytes after the signature")
    for p in m.partitions:
        full = hashlib.sha256() if p.partition_name in images else None
        for op in p.operations:
            if op.HasField("data_length") and op.data_length:
                f.seek(ds + op.data_offset)
                blob = f.read(op.data_length)
                if hashlib.sha256(blob).digest() != op.data_sha256_hash:
                    raise SystemExit(f"verify: bad block in {p.partition_name}")
            if full is not None:
                nb = sum(e.num_blocks for e in op.dst_extents)
                if op.type == um.InstallOperation.ZERO:
                    full.update(b"\0" * nb * BLOCK)
                else:
                    raw = lzma.decompress(blob) if op.type == um.InstallOperation.REPLACE_XZ else blob
                    if len(raw) != nb * BLOCK:
                        raise SystemExit(f"verify: size mismatch in {p.partition_name}")
                    full.update(raw)
        if full is not None:
            want = hashlib.sha256()
            with open(images[p.partition_name], "rb") as img:
                for b in iter(lambda: img.read(1 << 22), b""):
                    want.update(b)
            if full.digest() != p.new_partition_info.hash or full.digest() != want.digest():
                raise SystemExit(f"verify: {p.partition_name} does not match the KosherTech image")
    log("verify: OK -", len(m.partitions), "partitions, KosherTech signatures valid, our images match block for block")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", required=True)
    ap.add_argument("--image", action="append", required=True, help="name=path (raw ext4)")
    ap.add_argument("--key", required=True)
    ap.add_argument("--pub", required=True)
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    images = dict(x.split("=", 1) for x in a.image)
    out = build(a.base, images, Signer(a.key), a.out)
    verify(out, a.pub, images)


if __name__ == "__main__":
    main()
