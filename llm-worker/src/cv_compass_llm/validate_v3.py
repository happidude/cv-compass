"""Validate extended extraction locally while reusing the existing v4 evidence rules."""

import re
import unicodedata

from .dates import find_dates
from .evidence import locate
from .schema import (
    DOMAIN_OTHER_PREFIX,
    DOMAINS_V0,
    Certificate,
    Education,
    Extended,
    Issue,
    Language,
    Product,
    Skill,
    whole_schema_v3,
)
from .validate import _experiences, _personal, parse_response, supported


def _limited(items: list, limit: int, field: str, issues: list[Issue]) -> list:
    if len(items) > limit:
        issues.append(Issue('V3_LIMIT_EXCEEDED', field))
    return items[:limit]


def _value(item: dict, key: str, block, field: str, issues: list[Issue]):
    value = item[key]
    return supported(value if value.strip() else None, item['quote'], block, field, issues)


def _values(item: dict, keys: tuple[str, ...], block, field: str, issues: list[Issue]):
    values, evidence = {}, {}
    for key in keys:
        values[key], source = _value(item, key, block, f'{field}.{key}', issues)
        if source is not None:
            evidence[key] = source
    return values, evidence


def _domain(raw: str, issues: list[Issue]) -> str | None:
    value = unicodedata.normalize('NFC', raw).strip()
    if not value:
        return None
    if value in DOMAINS_V0:
        return value
    explicit = value.startswith('Khác:')
    label = value[len('Khác:') :].strip() if explicit else value
    if explicit and label in DOMAINS_V0:
        return label
    if not label or len(label) > 40 or len(label.splitlines()) != 1:
        issues.append(Issue('DOMAIN_INVALID', 'products.domain'))
        return None
    if not explicit:
        issues.append(Issue('DOMAIN_NOT_IN_TABLE', 'products.domain'))
    return DOMAIN_OTHER_PREFIX + label


def _education_date(item: dict, key: str, block, dates: str, issues: list[Issue]):
    value = item[key].strip()
    if not value:
        return None, None
    field = f'education.{key}'
    if re.fullmatch(r'\d{4}(-(0[1-9]|1[0-2]))?', value) is None:
        issues.append(Issue('INVALID_DATE', field))
        return None, None
    evidence = locate(item['quote'], block)
    if evidence is not None and any(
        token == value or (len(value) == 4 and token[:4] == value)
        for token in find_dates(evidence.text, style=dates)
    ):
        return value, evidence
    issues.append(Issue('QUOTE_NOT_FOUND', field))
    return None, None


# Generic phrases (compared after folding) that are never a product name.
GENERIC_PRODUCTS = frozenset(
    (
        'central products',
        'local products',
        'local product',
        'new products',
        'new product',
        'main products',
        'main product',
        'products',
        'product',
        'san pham moi',
        'san pham chinh',
        'san pham',
        'cac san pham',
    )
)


def _fold_name(text: str) -> str:
    decomposed = unicodedata.normalize('NFD', text.replace('đ', 'd').replace('Đ', 'D'))
    plain = ''.join(char for char in decomposed if not unicodedata.combining(char))
    return ' '.join(plain.lower().split())


def _canon(text: str) -> str:
    """NFC, unified dashes, collapsed whitespace and casefold, to match how locate() matches."""
    text = unicodedata.normalize('NFC', text)
    text = re.sub(r'[\u2010-\u2015\u2212]', '-', text)
    return ' '.join(text.split()).casefold()


def _anchors(experiences: tuple, block) -> tuple[list[tuple[tuple[int, int], int]], tuple]:
    """Start of each position's block, taken only from its own title heading.

    Any doubt (missing or repeated title, non-monotonic order) disables relinking for the whole CV, so
    claimed positions are kept rather than guessed. Also returns the farthest point covered by
    the last anchored position's own evidence: the last block has no next heading, so quotes
    beyond that point (other sections) are not assumed to belong to it.
    """
    texts = [_canon(span.text) for span in block.spans]
    anchors = []
    for position, experience in enumerate(experiences):
        found = experience.evidence.get('title') or None
        if found is None:
            # An unanchored position hides its block's start; its quotes would be misowned.
            return [], ()
        needle = _canon(found.text)
        if not needle or sum(text.count(needle) for text in texts) != 1:
            return [], ()
        anchors.append(((found.page, found.start), position))
    if any(left[0] >= right[0] for left, right in zip(anchors, anchors[1:])):
        return [], ()
    limit = ()
    if anchors:
        last = experiences[anchors[-1][1]].evidence
        limit = max((item.page, item.end) for item in last.values())
    return anchors, limit


def _owner(anchors: list, limit: tuple, evidence) -> int | None:
    """Position whose block (up to the next anchor, or its own evidence if last) holds evidence."""
    where = (evidence.page, evidence.start)
    owner = None
    for start, position in anchors:
        if start <= where:
            owner = position
    if owner is not None and owner == anchors[-1][1] and where > limit:
        return None
    return owner


def _products(raw: list, parents: tuple, source_indices: dict, block, issues: list[Issue]) -> tuple:
    products = []
    anchors, limit = _anchors(parents, block)
    starts = dict((position, start) for start, position in anchors)
    for index, item in enumerate(raw):
        items = _limited(item['products'], 30, 'products', issues)
        if not items:
            continue
        if index not in source_indices:
            issues.append(Issue('PRODUCT_UNLINKED', 'products'))
            continue
        claimed = source_indices[index]
        for product in items:
            if not product['name'].strip():
                continue
            name, source = _value(product, 'name', block, 'products.name', issues)
            if source is None:
                continue
            if _fold_name(name) in GENERIC_PRODUCTS:
                issues.append(Issue('PRODUCT_GENERIC', 'products'))
                continue
            position = claimed
            owner = _owner(anchors, limit, source)
            own = starts.get(claimed)
            later = [start for start, _ in anchors if own is not None and start > own]
            if owner is None and later and (source.page, source.start) >= later[0]:
                # Certainly outside the claimed block but no safe owner: drop, do not guess.
                issues.append(Issue('PRODUCT_UNLINKED', 'products'))
                continue
            if (
                owner is not None
                and own is not None
                and own <= (source.page, source.start)
                and starts[owner] != own
            ):
                # The quote lies past the claimed block's start but inside another position's
                # block. Quotes before the claimed heading stay ambiguous and keep the claim.
                position = owner
            parent = parents[position]
            client, client_source = _value(product, 'client', block, 'products.client', issues)
            evidence = {'name': source}
            if client_source is not None:
                evidence['client'] = client_source
            products.append(
                Product(
                    parent.title,
                    parent.company,
                    name,
                    client,
                    _domain(product['domain'], issues),
                    evidence,
                    experience=position,
                )
            )
    return tuple(products)


def _skills(raw: list, block, issues: list[Issue]) -> tuple[Skill, ...]:
    skills, seen = [], set()
    for item in _limited(raw, 100, 'skills', issues):
        name, evidence = _value(item, 'name', block, 'skills', issues)
        if evidence is None:
            continue
        key = unicodedata.normalize('NFC', name).casefold()
        if key not in seen:
            seen.add(key)
            skills.append(Skill(name, evidence))
    return tuple(skills)


def _education(raw: list, block, dates: str, issues: list[Issue]) -> tuple[Education, ...]:
    entries = []
    for item in _limited(raw, 30, 'education', issues):
        if not item['school'].strip() and not item['degree'].strip():
            continue
        values, evidence = _values(item, ('school', 'degree', 'major'), block, 'education', issues)
        if values['school'] is None and values['degree'] is None:
            issues.append(Issue('EDUCATION_EMPTY', 'education'))
            continue
        for key in ('start', 'end'):
            values[key], source = _education_date(item, key, block, dates, issues)
            if source is not None:
                evidence[key] = source
        entries.append(Education(**values, evidence=evidence))
    return tuple(entries)


def _languages(raw: list, block, issues: list[Issue]) -> tuple[Language, ...]:
    entries = []
    for item in _limited(raw, 30, 'languages', issues):
        if not item['language'].strip():
            continue
        language, source = _value(item, 'language', block, 'languages.language', issues)
        if source is None:
            continue
        level, level_source = _value(item, 'level', block, 'languages.level', issues)
        evidence = {'language': source}
        if level_source is not None:
            evidence['level'] = level_source
        entries.append(Language(language, level, evidence))
    return tuple(entries)


def _certificates(raw: list, block, issues: list[Issue]) -> tuple[Certificate, ...]:
    entries = []
    for item in _limited(raw, 30, 'certificates', issues):
        if not item['name'].strip():
            continue
        name, source = _value(item, 'name', block, 'certificates.name', issues)
        if source is None:
            continue
        issuer, issuer_source = _value(item, 'issuer', block, 'certificates.issuer', issues)
        evidence = {'name': source}
        if issuer_source is not None:
            evidence['issuer'] = issuer_source
        year = item['year'].strip() or None
        if year is not None:
            if re.fullmatch(r'\d{4}', year) is None:
                year = None
                issues.append(Issue('INVALID_DATE', 'certificates.year'))
            else:
                year, year_source = supported(
                    year, item['quote'], block, 'certificates.year', issues
                )
                if year_source is not None:
                    evidence['year'] = year_source
        entries.append(Certificate(name, issuer, year, evidence))
    return tuple(entries)


def validate_whole_v3(
    text: str,
    block,
    *,
    whole_personal: bool = True,
    dates: str = 'v1',
    name_trim: str = 'off',
    quote_match: str = 'strict',
    prompt_rules: str = 'v4',
) -> tuple:
    """Retain only supported extended values, with content-free diagnostics."""
    data = parse_response(text, whole_schema_v3(whole_personal))
    if data is None:
        return (), (), None, (Issue('LLM_INVALID_JSON'),)
    base = [
        {key: value for key, value in item.items() if key != 'products'}
        for item in data['experiences']
    ]
    legacy = {**data, 'experiences': base}
    fields, personal_issues = _personal(legacy, block) if whole_personal else ((), ())
    options = dict(
        dates=dates, name_trim=name_trim, quote_match=quote_match, prompt_rules=prompt_rules
    )
    source_indices = {}
    experiences, experience_issues = _experiences(
        legacy, block, source_indices=source_indices, **options
    )
    issues = [*personal_issues, *experience_issues]
    extended = Extended(
        _products(data['experiences'], experiences, source_indices, block, issues),
        _skills(data['skills'], block, issues),
        _education(data['education'], block, dates, issues),
        _languages(data['languages'], block, issues),
        _certificates(data['certificates'], block, issues),
    )
    return fields, experiences, extended, tuple(issues)
