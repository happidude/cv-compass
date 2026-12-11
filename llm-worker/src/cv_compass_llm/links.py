"""Deterministic link extraction for engine 3.0 (TEXT regex hits and PDF annotations).

Mirrors the backend link contract (docs/contracts/llm-remote-template.md). Link values are
personal data: nothing here logs or raises with a URL inside the message.
"""

import re
from dataclasses import dataclass

from .ocr_input import Document

# Same set the verifier strips from the end of a TEXT link (repeated, after strip()).
TRIM = '.,;:!?)]}>\'"'
MAX_URL = 2048
# Scheme URLs, www. and a few common scheme-less hosts; never inside an email or a longer host.
PATTERN = re.compile(
    r'(?i)(?<![\w@.-])(?:https?://|www\.'
    r'|(?:[a-z0-9-]+\.)*(?:linkedin\.com|github\.com|facebook\.com|behance\.net)/)[^\s<>]+'
)
_SCHEME = re.compile(r'^([A-Za-z][A-Za-z0-9+.-]*):(.*)$', re.DOTALL)
_HTTP = re.compile(r'(?i)https?://')


@dataclass(frozen=True)
class LinkedDocument(Document):
    """OCR pages plus `pages[].links` annotations as (page, index, uri) rows."""

    annotations: tuple[tuple[int, int, str], ...] = ()


def http_url(url: str) -> bool:
    """Port of the verifier rule: http(s):// or a scheme-less host, optionally host:port."""
    if (
        not url
        or len(url) > MAX_URL
        or re.search(r'[\s\x00-\x1f\x7f]', url)
        or not url[0].isalnum()
    ):
        return False
    scheme = _SCHEME.match(url)
    if scheme is None:
        return True
    name, rest = scheme.group(1).lower(), scheme.group(2)
    if name in ('http', 'https'):
        return rest.startswith('//') and len(rest) > 2
    return '.' in name and re.fullmatch(r'[0-9]{1,5}(?:[/?#].*)?', rest, re.DOTALL) is not None


def extract_links(document: Document, *, enabled: bool = True, max_items: int = 30) -> list[dict]:
    """Return TEXT links first, then ANNOTATION links; the first occurrence of a URL wins."""
    limit = min(max_items, 300)
    if not enabled or limit <= 0:
        return []
    found = []
    seen = set()
    for page in document.pages:
        if page.status != 'ok':
            continue
        for match in PATTERN.finditer(page.raw_text):
            url = match.group().rstrip(TRIM)
            if url in seen or not http_url(url):
                continue
            seen.add(url)
            start = match.start()
            found.append(
                {
                    'url': url,
                    'source': 'TEXT',
                    'evidence': {
                        'page': page.number,
                        'start': start,
                        'end': start + len(url),
                        'text': url,
                    },
                }
            )
    for page_number, index, uri in getattr(document, 'annotations', ()):
        # mailto:, tel: and every other scheme are dropped, as are duplicates of TEXT hits.
        if uri in seen or _HTTP.match(uri) is None or not http_url(uri):
            continue
        seen.add(uri)
        found.append(
            {
                'url': uri,
                'source': 'ANNOTATION',
                'evidence': {'page': page_number, 'index': index},
            }
        )
    return found[:limit]
