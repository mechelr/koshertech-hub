#!/usr/bin/env python3
"""
KosherTech OS update maker.

Builds a full, signed Android A/B update (payload.bin) for the Jelly Star:
  - our KosherTech system image goes into "system"
  - every other A/B partition comes from the stock Unihertz firmware (so the second slot is complete)
  - "product" is left out (it's deleted when KosherTech OS is flashed)
  - vbmeta gets verification switched off, same as when flashing
Android's update service on the phone checks the signature against the KosherTech key built into the OS.

Format: Android update_engine payload v2 (CrAU header, DeltaArchiveManifest, metadata signature,
data blobs, payload signature), full update with REPLACE / REPLACE_XZ / ZERO operations.
"""
import argparse, base64, glob, hashlib, io, json, lzma, os, re, struct, subprocess, sys, tempfile, time

import update_metadata_pb2 as um
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, utils

BLOCK = 4096
CHUNK = 2 * 1024 * 1024
SPARSE_MAGIC = 0xED26FF3A
LOGICAL_SKIP = {"product"}          # deleted on KosherTech OS phones

# ---------------------------------------------------------------- helpers
def log(*a): print(*a, flush=True)

def unsparse(path):
    with open(path, "rb") as f:
        if struct.unpack("<I", f.read(4))[0] != SPARSE_MAGIC: return path
    out = path + ".raw"
    subprocess.check_call(["simg2img", path, out])
    return out

def pad_size(n): return (n + BLOCK - 1) // BLOCK * BLOCK

# ---------------------------------------------------------------- MediaTek scatter file
def read_scatter(fw):
    files = glob.glob(os.path.join(fw, "**", "*scatter*.txt"), recursive=True) + glob.glob(os.path.join(fw, "**", "*scatter*.xml"), recursive=True)
    if not files: raise SystemExit("No scatter file found in the firmware")
    text = open(files[0], errors="ignore").read()
    base = os.path.dirname(files[0])
    parts = {}
    for block in re.split(r"\n\s*-\s*partition_index:", text):
        n = re.search(r"partition_name:\s*(\S+)", block); f = re.search(r"file_name:\s*(\S+)", block)
        d = re.search(r"is_download:\s*(\S+)", block)
        if not n or not f: continue
        if f.group(1) in ("NONE", "N/A") or (d and d.group(1).lower() != "true"): continue
        path = os.path.join(base, f.group(1))
        if os.path.exists(path): parts[n.group(1)] = path
    log("scatter:", files[0], "->", len(parts), "partitions with files")
    return parts

# ---------------------------------------------------------------- super.img (Android dynamic partitions, liblp format)
def read_super(path):
    raw = unsparse(path)
    f = open(raw, "rb")
    f.seek(4096); g = f.read(4096)
    if struct.unpack("<I", g[:4])[0] != 0x616C4467: raise SystemExit("super.img: no LP geometry")
    meta_max = struct.unpack("<I", g[40:44])[0]
    f.seek(4096 + 2 * 4096)   # primary metadata slot 0
    h = f.read(256)
    if struct.unpack("<I", h[:4])[0] != 0x414C5030: raise SystemExit("super.img: no LP metadata")
    header_size = struct.unpack("<I", h[8:12])[0]
    # header: magic u32, major u16, minor u16, header_size u32, header_checksum[32], tables_size u32, tables_checksum[32],
    #         partitions(off,num,size), extents(...), groups(...), block_devices(...)
    o = 4 + 2 + 2 + 4 + 32 + 4 + 32
    descs = [struct.unpack("<III", h[o + 12 * i:o + 12 * i + 12]) for i in range(4)]
    f.seek(4096 + 2 * 4096 + header_size)
    tables = f.read(struct.unpack("<I", h[44:48])[0])
    def table(i):
        off, num, size = descs[i]; return [tables[off + k * size: off + (k + 1) * size] for k in range(num)]
    groups = []
    for e in table(2):
        groups.append((e[:36].split(b"\0")[0].decode(), struct.unpack("<Q", e[40:48])[0]))
    extents = []
    for e in table(1):
        n_sec, ttype, tdata, tsrc = struct.unpack("<QIQI", e[:24]); extents.append((n_sec, ttype, tdata))
    parts = []
    for e in table(0):
        name = e[:36].split(b"\0")[0].decode()
        attrs, first, num, gidx = struct.unpack("<IIII", e[36:52])
        parts.append((name, gidx, extents[first:first + num]))
    block_dev_size = None
    bd = table(3)
    if bd: block_dev_size = struct.unpack("<Q", bd[0][16:24])[0] if len(bd[0]) >= 24 else None
    return raw, groups, parts, block_dev_size

def extract_logical(raw, extents, out):
    with open(raw, "rb") as src, open(out, "wb") as dst:
        for n_sec, ttype, tdata in extents:
            if ttype == 0:   # LINEAR
                src.seek(tdata * 512); left = n_sec * 512
                while left:
                    b = src.read(min(left, 1 << 22)); dst.write(b); left -= len(b)
            else:            # ZERO
                dst.write(b"\0" * (n_sec * 512))

# ---------------------------------------------------------------- vbmeta: verification off (same as fastboot --disable-verity --disable-verification)
def patch_vbmeta(src, out):
    b = bytearray(open(src, "rb").read())
    if b[:4] == b"AVB0": b[120:124] = struct.pack(">I", struct.unpack(">I", bytes(b[120:124]))[0] | 3)
    open(out, "wb").write(b)
    return out

# ---------------------------------------------------------------- payload
class Signer:
    def __init__(self, pem):
        self.key = serialization.load_pem_private_key(open(pem, "rb").read(), password=None)
        self.size = self.key.key_size // 8
    def sign_hash(self, digest):
        return self.key.sign(digest, padding.PKCS1v15(), utils.Prehashed(hashes.SHA256()))
    def blob(self, digest):
        s = um.Signatures(); sig = s.signatures.add()
        sig.data = self.sign_hash(digest) if digest is not None else b"\0" * self.size
        sig.unpadded_signature_size = self.size
        return s.SerializeToString()

def add_partition(manifest, name, path, data_out, data_off):
    size = pad_size(os.path.getsize(path))
    p = manifest.partitions.add(); p.partition_name = name
    full = hashlib.sha256()
    with open(path, "rb") as f:
        block = 0
        while block * BLOCK < size:
            chunk = f.read(CHUNK)
            if len(chunk) % BLOCK: chunk += b"\0" * (BLOCK - len(chunk) % BLOCK)
            if not chunk: break
            full.update(chunk)
            nb = len(chunk) // BLOCK
            op = p.operations.add()
            ext = op.dst_extents.add(); ext.start_block = block; ext.num_blocks = nb
            if chunk.count(0) == len(chunk):
                op.type = um.InstallOperation.ZERO
            else:
                xz = lzma.compress(chunk, format=lzma.FORMAT_XZ, check=lzma.CHECK_CRC32, preset=6)
                data = xz if len(xz) < len(chunk) else chunk
                op.type = um.InstallOperation.REPLACE_XZ if data is xz else um.InstallOperation.REPLACE
                op.data_offset = data_off; op.data_length = len(data)
                op.data_sha256_hash = hashlib.sha256(data).digest()
                data_out.write(data); data_off += len(data)
            block += nb
    p.new_partition_info.size = size
    p.new_partition_info.hash = full.digest()
    log(f"  {name}: {size // (1024*1024)} MB, {len(p.operations)} ops")
    return data_off

def build_payload(images, logical, group_name, group_size, signer, out_dir, timestamp):
    os.makedirs(out_dir, exist_ok=True)
    m = um.DeltaArchiveManifest()
    m.block_size = BLOCK; m.minor_version = 0; m.max_timestamp = timestamp
    blobs_path = os.path.join(out_dir, "blobs.tmp")
    off = 0
    with open(blobs_path, "wb") as data_out:
        for name, path in images:
            off = add_partition(m, name, path, data_out, off)
    dpm = m.dynamic_partition_metadata
    g = dpm.groups.add(); g.name = group_name; g.size = group_size
    g.partition_names.extend([n for n, _ in images if n in logical])
    dpm.snapshot_enabled = True
    sig_len = len(signer.blob(None))
    m.signatures_offset = off; m.signatures_size = sig_len
    manifest = m.SerializeToString()
    header = b"CrAU" + struct.pack(">Q", 2) + struct.pack(">Q", len(manifest)) + struct.pack(">I", sig_len)
    metadata = header + manifest
    meta_sig = signer.blob(hashlib.sha256(metadata).digest())
    assert len(meta_sig) == sig_len
    h = hashlib.sha256(); h.update(metadata); h.update(meta_sig)
    with open(blobs_path, "rb") as f:
        for b in iter(lambda: f.read(1 << 22), b""): h.update(b)
    pay_sig = signer.blob(h.digest())
    out = os.path.join(out_dir, "payload.bin")
    with open(out, "wb") as o, open(blobs_path, "rb") as f:
        o.write(metadata); o.write(meta_sig)
        for b in iter(lambda: f.read(1 << 22), b""): o.write(b)
        o.write(pay_sig)
    os.remove(blobs_path)
    fh = hashlib.sha256()
    with open(out, "rb") as f:
        for b in iter(lambda: f.read(1 << 22), b""): fh.update(b)
    props = [
        "FILE_HASH=" + base64.b64encode(fh.digest()).decode(),
        "FILE_SIZE=" + str(os.path.getsize(out)),
        "METADATA_HASH=" + base64.b64encode(hashlib.sha256(metadata).digest()).decode(),
        "METADATA_SIZE=" + str(len(metadata)),
    ]
    open(os.path.join(out_dir, "payload_properties.txt"), "w").write("\n".join(props) + "\n")
    log("payload:", out, os.path.getsize(out) // (1024 * 1024), "MB")
    return out, props

# ---------------------------------------------------------------- check (reads the payload back like the phone would)
def verify(payload, pub_pem):
    from cryptography.hazmat.primitives.asymmetric import rsa
    pub = serialization.load_pem_public_key(open(pub_pem, "rb").read())
    f = open(payload, "rb"); d = f.read(24)
    assert d[:4] == b"CrAU" and struct.unpack(">Q", d[4:12])[0] == 2
    msize = struct.unpack(">Q", d[12:20])[0]; ssize = struct.unpack(">I", d[20:24])[0]
    manifest = f.read(msize); meta = d + manifest
    m = um.DeltaArchiveManifest(); m.ParseFromString(manifest)
    ms = um.Signatures(); ms.ParseFromString(f.read(ssize))
    pub.verify(ms.signatures[0].data, hashlib.sha256(meta).digest(), padding.PKCS1v15(), utils.Prehashed(hashes.SHA256()))
    data_start = 24 + msize + ssize
    h = hashlib.sha256(); f.seek(0); left = data_start + m.signatures_offset
    while left:
        b = f.read(min(left, 1 << 22)); h.update(b); left -= len(b)
    ps = um.Signatures(); ps.ParseFromString(f.read(m.signatures_size))
    pub.verify(ps.signatures[0].data, h.digest(), padding.PKCS1v15(), utils.Prehashed(hashes.SHA256()))
    for p in m.partitions:
        full = hashlib.sha256()
        for op in p.operations:
            nb = op.dst_extents[0].num_blocks
            if op.type == um.InstallOperation.ZERO: full.update(b"\0" * nb * BLOCK); continue
            f.seek(data_start + op.data_offset); blob = f.read(op.data_length)
            assert hashlib.sha256(blob).digest() == op.data_sha256_hash, p.partition_name
            raw = lzma.decompress(blob) if op.type == um.InstallOperation.REPLACE_XZ else blob
            assert len(raw) == nb * BLOCK; full.update(raw)
        assert full.digest() == p.new_partition_info.hash, p.partition_name
    log("verify: OK —", len(m.partitions), "partitions, signatures valid, every block checks out")

# ---------------------------------------------------------------- main
def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--system", required=True, help="KosherTech system.img (raw ext4)")
    ap.add_argument("--firmware", help="folder with the extracted stock Unihertz firmware")
    ap.add_argument("--key", required=True); ap.add_argument("--pub")
    ap.add_argument("--out", required=True)
    ap.add_argument("--test", action="store_true", help="self-test: system only, fake group")
    a = ap.parse_args()
    signer = Signer(a.key)
    ts = int(time.time())
    if a.test:
        images = [("system", a.system)]; logical = {"system"}; gname, gsize = "main", pad_size(os.path.getsize(a.system)) * 2
    else:
        scatter = read_scatter(a.firmware)
        sup = scatter.get("super")
        if not sup: raise SystemExit("No super.img in firmware")
        raw, groups, lparts, bdsize = read_super(sup)
        log("super groups:", groups); log("super partitions:", [(n, len(e)) for n, _, e in lparts])
        tmp = tempfile.mkdtemp(dir=a.out if os.path.isdir(a.out) else None)
        images = []; logical = set(); gname, gsize = None, 0
        for name, gidx, ext in lparts:
            if not name.endswith("_a"): continue
            base = name[:-2]
            if base in LOGICAL_SKIP: continue
            gn, gs = groups[gidx]
            if gn == "default": continue
            gname = re.sub(r"_a$", "", gn); gsize = gs or (bdsize or 0) // 2
            logical.add(base)
            if base == "system": images.append(("system", a.system)); continue
            if not ext: continue
            p = os.path.join(tmp, base + ".img"); extract_logical(raw, ext, p); images.append((base, p))
        for pname, path in sorted(scatter.items()):
            if not pname.endswith("_a"): continue
            base = pname[:-2]
            if base in logical or base == "super": continue
            path = unsparse(path)
            if base.startswith("vbmeta"): path = patch_vbmeta(path, os.path.join(tmp, base + ".img"))
            images.append((base, path))
        if "system" not in logical: images.insert(0, ("system", a.system)); logical.add("system")
        log("group:", gname, gsize); log("partitions in update:", [n for n, _ in images])
    out, props = build_payload(images, logical, gname, gsize, signer, a.out, ts)
    if a.pub: verify(out, a.pub)

if __name__ == "__main__":
    main()
