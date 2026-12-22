"""hash-v1 embedder. MUST stay identical to app/.../data/HashEmbedder.kt."""
import math
import unicodedata

NAME = "hash-v1"
DIM = 1024
_WORD_CATS = {"Lu", "Ll", "Lt", "Lm", "Lo", "Mn", "Mc", "Me", "Nd"}


def words(text: str) -> list[str]:
    out, cur = [], []
    for ch in text.lower():
        if unicodedata.category(ch) in _WORD_CATS:
            cur.append(ch)
        elif cur:
            out.append("".join(cur)); cur = []
    if cur:
        out.append("".join(cur))
    return out


def _fnv1a(s: str) -> int:
    h = 0x811C9DC5
    for b in s.encode("utf-8"):
        h ^= b
        h = (h * 0x01000193) & 0xFFFFFFFF
    return h


def _add(v: list[float], feature: str) -> None:
    h = _fnv1a(feature)
    v[h % DIM] += 1.0 if ((h >> 16) & 1) == 0 else -1.0


def embed_raw(text: str) -> list[float]:
    v = [0.0] * DIM
    for w in words(text):
        _add(v, "w:" + w)
        padded = "#" + w + "#"
        for n in (3, 4):
            for i in range(len(padded) - n + 1):
                _add(v, "n:" + padded[i:i + n])
    return v


def compute_idf(raw_vectors: list[list[float]]) -> list[float]:
    """Per-bucket IDF over the pack: down-weights features shared by many passages ("what is", "કેવી રીતે")."""
    n = len(raw_vectors)
    df = [0] * DIM
    for v in raw_vectors:
        for i, x in enumerate(v):
            if x != 0.0:
                df[i] += 1
    return [math.log((n + 1) / (d + 1)) + 1.0 for d in df]


def finish(v: list[float], idf: list[float] | None) -> list[float]:
    if idf is not None:
        v = [x * w for x, w in zip(v, idf)]
    norm = math.sqrt(sum(x * x for x in v))
    return [x / norm for x in v] if norm > 0 else v


def embed(text: str, idf: list[float] | None = None) -> list[float]:
    return finish(embed_raw(text), idf)


def dot(a, b) -> float:
    return sum(x * y for x, y in zip(a, b))
