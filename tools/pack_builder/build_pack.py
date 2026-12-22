"""Khedut Saathi offline knowledge-pack builder CLI (DOM-02).

Pack = zip { manifest.json, chunks.jsonl, signature.sig }
signature = ECDSA P-256 / SHA-256 over (manifest.json bytes || chunks.jsonl bytes)

Usage:
  python build_pack.py keygen                         # once; writes keys/ and the app's public key asset
  python build_pack.py build --version 1 --out ../../app/src/main/assets/packs/bundled.pack
  python build_pack.py build --version 2 --content content content_update --out dist/pack-v2.pack --publish dist
  python build_pack.py verify dist/pack-v2.pack
  python build_pack.py search ../../app/src/main/assets/packs/bundled.pack "મગફળી ક્યારે વાવવી?"
  python build_pack.py eval   ../../app/src/main/assets/packs/bundled.pack ../../app/src/main/assets/eval.json
"""
import argparse
import base64
import datetime as dt
import io
import json
import struct
import sys
import zipfile
from pathlib import Path

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

import embedder

HERE = Path(__file__).resolve().parent
KEYS = HERE / "keys"
APP_PUB = HERE.parent.parent / "app" / "src" / "main" / "assets" / "pack_pub.der"
MIN_SCORE = 0.12  # keep in sync with Assistant.MIN_SCORE


def keygen(_):
    KEYS.mkdir(exist_ok=True)
    priv_path = KEYS / "pack_signing_private.pem"
    if priv_path.exists():
        sys.exit(f"{priv_path} exists; refusing to overwrite")
    key = ec.generate_private_key(ec.SECP256R1())
    priv_path.write_bytes(key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                                            serialization.NoEncryption()))
    APP_PUB.parent.mkdir(parents=True, exist_ok=True)
    APP_PUB.write_bytes(key.public_key().public_bytes(serialization.Encoding.DER,
                                                      serialization.PublicFormat.SubjectPublicKeyInfo))
    print(f"private key -> {priv_path} (keep secret, never commit)\npublic key  -> {APP_PUB}")


def load_entries(dirs):
    entries = []
    for d in dirs:
        for f in sorted((HERE / d).glob("*.json")):
            entries.extend(json.loads(f.read_text(encoding="utf-8")))
    return entries


def pack_floats(v):
    return base64.b64encode(struct.pack(f"<{embedder.DIM}f", *v)).decode()


def unpack_floats(s):
    return list(struct.unpack(f"<{embedder.DIM}f", base64.b64decode(s)))


def build(a):
    chunks, raws = [], []
    for e in load_entries(a.content):
        for lang in ("en", "gu"):
            if lang not in e:
                continue
            title, text = e[lang]["title"], e[lang]["text"]
            raws.append(embedder.embed_raw(title + "\n" + text))
            chunks.append({"id": f"{e['topic']}#{lang}", "title": title, "source": e["source"], "lang": lang, "text": text})
    idf = embedder.compute_idf(raws)
    for c, raw in zip(chunks, raws):
        c["vec"] = pack_floats(embedder.finish(raw, idf))
    manifest = {
        "name": a.name, "version": a.version, "createdAt": dt.date.today().isoformat(),
        "embedder": embedder.NAME, "dim": embedder.DIM, "chunkCount": len(chunks),
        "idf": pack_floats(idf),
    }
    manifest_b = json.dumps(manifest, ensure_ascii=False, indent=1).encode("utf-8")
    chunks_b = "\n".join(json.dumps(c, ensure_ascii=False) for c in chunks).encode("utf-8")
    key = serialization.load_pem_private_key((KEYS / "pack_signing_private.pem").read_bytes(), None)
    sig = key.sign(manifest_b + chunks_b, ec.ECDSA(hashes.SHA256()))

    out = Path(a.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("manifest.json", manifest_b)
        z.writestr("chunks.jsonl", chunks_b)
        z.writestr("signature.sig", sig)
    print(f"built {out} : v{a.version}, {len(chunks)} chunks, {out.stat().st_size // 1024} KB")
    if a.publish:
        pub = Path(a.publish); pub.mkdir(parents=True, exist_ok=True)
        (pub / "latest.json").write_text(json.dumps({"version": a.version, "pack": out.name}), encoding="utf-8")
        print(f"wrote {pub / 'latest.json'}")


def read_pack(path):
    with zipfile.ZipFile(path) as z:
        m, c, s = z.read("manifest.json"), z.read("chunks.jsonl"), z.read("signature.sig")
    pub = serialization.load_der_public_key(APP_PUB.read_bytes())
    try:
        pub.verify(s, m + c, ec.ECDSA(hashes.SHA256()))
    except InvalidSignature:
        sys.exit("SIGNATURE INVALID")
    chunks = [json.loads(l) for l in c.decode("utf-8").splitlines() if l.strip()]
    for ch in chunks:
        ch["v"] = unpack_floats(ch["vec"])
    manifest = json.loads(m)
    idf = unpack_floats(manifest["idf"])
    for ch in chunks:
        ch["idf"] = idf
    return manifest, chunks


def search_pack(chunks, q, k=3):
    qv = embedder.embed(q, chunks[0]["idf"])
    return sorted(((embedder.dot(qv, ch["v"]), ch) for ch in chunks), key=lambda t: -t[0])[:k]


def verify(a):
    m, chunks = read_pack(a.pack)
    print(f"signature OK : {m['name']} v{m['version']} ({len(chunks)} chunks)")


def search(a):
    _, chunks = read_pack(a.pack)
    for s, ch in search_pack(chunks, a.query):
        print(f"{s:.3f} {'*' if s >= MIN_SCORE else ' '} {ch['id']:40s} {ch['title']}")


def evaluate(a):
    _, chunks = read_pack(a.pack)
    items = json.loads(Path(a.eval).read_text(encoding="utf-8"))
    ok = 0
    for it in items:
        hits = [(s, ch) for s, ch in search_pack(chunks, it["q"]) if s >= MIN_SCORE]
        good = (not hits) if not it["expect"] else any(ch["id"].split("#")[0] in it["expect"] for _, ch in hits)
        ok += good
        top = f"{hits[0][0]:.2f} {hits[0][1]['id']}" if hits else "(refused)"
        print(f"{'OK ' if good else 'BAD'} {it['q'][:55]:55s} -> {top}")
    print(f"\nretrieval groundedness: {ok}/{len(items)} = {100 * ok / len(items):.1f}% (target >= 85%)")


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sp = p.add_subparsers(required=True)
    sp.add_parser("keygen").set_defaults(fn=keygen)
    b = sp.add_parser("build")
    b.add_argument("--version", type=int, required=True)
    b.add_argument("--name", default="Gujarat Krishi Pack (synthetic demo)")
    b.add_argument("--content", nargs="+", default=["content"])
    b.add_argument("--out", required=True)
    b.add_argument("--publish", help="also write latest.json into this folder (OTA server root)")
    b.set_defaults(fn=build)
    v = sp.add_parser("verify"); v.add_argument("pack"); v.set_defaults(fn=verify)
    s = sp.add_parser("search"); s.add_argument("pack"); s.add_argument("query"); s.set_defaults(fn=search)
    e = sp.add_parser("eval"); e.add_argument("pack"); e.add_argument("eval"); e.set_defaults(fn=evaluate)
    args = p.parse_args()
    args.fn(args)

