"""Translate L1 records into the compact L4 contract, entirely in memory."""

import re
from dataclasses import asdict
from datetime import date

from .backend_client import encode
from .contacts import inside, reference_contacts, usable_spans
from .links import LinkedDocument, extract_links
from .ocr_input import Document, Page
from .schema import Evidence, ExtractionResult

PROTOCOL = 'cv-compass.llm-mapping/1.0'
ENGINE = 'llm-extraction/1.0'
ENGINE_V2 = 'llm-extraction/2.0'
ENGINE_V3 = 'llm-extraction/3.0'
TEMPLATE = ('objective', 'hometown', 'references', 'achievements', 'salary', 'links')
EXTENDED = ('products', 'skills', 'education', 'languages', 'certificates')
PERSONAL = ('fullName', 'gender', 'dateOfBirth', 'email', 'phone', 'location', 'summary')
V3_WORKER_ISSUES = frozenset(
    """V3_LIMIT_EXCEEDED DOMAIN_INVALID DOMAIN_NOT_IN_TABLE EDUCATION_EMPTY
PRODUCT_UNLINKED PRODUCT_WITHOUT_EXPERIENCE PRODUCT_GENERIC""".split()
)
WORKER_ISSUES = (
    frozenset(
        """QUOTE_NOT_FOUND INVALID_DATE PERIOD_ORDER
EXPERIENCE_WITHOUT_ROLE BLOCK_LIMIT_REACHED BLOCK_LINE_TOO_LONG
EXPERIENCE_HEADING_NOT_FOUND OTHER_TRUNCATED""".split()
    )
    | V3_WORKER_ISSUES
)
# Java Pattern (?U)\\s uses Unicode White_Space, unlike Python's extra U+001C..001F.
_SPACE = r'[\t-\r \x85\xa0\u1680\u2000-\u200a\u2028\u2029\u202f\u205f\u3000]'


def _string_evidence(value: str, evidence: Evidence) -> dict | None:
    """Narrow a trusted L1 quote without changing its raw code-point offsets."""
    normalized = re.sub(_SPACE + '+', ' ', value).strip(' \x1c\x1d\x1e\x1f')
    if not normalized:
        return None
    pattern = (_SPACE + '+').join(re.escape(part) for part in normalized.split(' '))
    match = re.search(pattern, evidence.text)
    if match is None:
        return None
    return asdict(
        Evidence(
            evidence.page,
            evidence.start + match.start(),
            evidence.start + match.end(),
            match.group(),
        )
    )


def _date_valid(value: str | None, minimum: int, *, allow_day: bool = False) -> bool:
    if value is None:
        return True
    if allow_day and re.fullmatch(r'[0-9]{4}-[0-9]{2}-[0-9]{2}', value):
        try:
            parsed = date.fromisoformat(value)
        except ValueError:
            return False
        return minimum <= parsed.year <= 2100
    return (
        re.fullmatch(r'[0-9]{4}(?:-(?:0[1-9]|1[0-2]))?', value) is not None
        and minimum <= int(value[:4]) <= 2100
    )


def _period_valid(row: dict) -> bool:
    start, end = row['start'], row['end']
    if (
        not _date_valid(start, 1950)
        or not _date_valid(end, 1950)
        or row['ongoing']
        and end is not None
    ):
        return False
    # Partial years are intervals, matching verifier earliest()/latest().
    return (
        start is None
        or end is None
        or (start + '-01' if len(start) == 4 else start) <= (end + '-12' if len(end) == 4 else end)
    )


def input_document(data: dict, *, links: bool = False) -> Document:
    """L4 input has page/raw_text, without the offline OCR status envelope."""
    rows = data.get('pages')
    if not isinstance(rows, list) or not rows:
        raise ValueError('INVALID_INPUT')
    pages = []
    annotations = []
    for number, row in enumerate(rows, 1):
        if (
            not isinstance(row, dict)
            or type(row.get('page')) is not int
            or row['page'] != number
            or not isinstance(row.get('raw_text'), str)
        ):
            raise ValueError('INVALID_INPUT')
        raw = row['raw_text']
        pages.append(Page(number, 'ok' if raw.strip() else 'blank', raw))
        # Engine 3.0 only; absent for 1.0/2.0 input, which keeps the old path.
        rows_links = row.get('links', []) if links else []
        if not isinstance(rows_links, list):
            raise ValueError('INVALID_INPUT')
        for link in rows_links:
            if (
                not isinstance(link, dict)
                or type(link.get('index')) is not int
                or link['index'] < 0
                or not isinstance(link.get('uri'), str)
                or not isinstance(link.get('text'), str | None)
            ):
                raise ValueError('INVALID_INPUT')
            annotations.append((number, link['index'], link['uri']))
    if not any(page.status == 'ok' for page in pages):
        raise ValueError('INVALID_INPUT')
    if links:
        return LinkedDocument(tuple(pages), tuple(annotations))
    return Document(tuple(pages))


def _extended_result(result: ExtractionResult, definition: dict, experiences: list, issues: list):
    extended = {key: [] for key in EXTENDED}
    if result.extended is None:
        return extended
    for section in EXTENDED:
        if section == 'products' and not definition['fields']['experiences']['enabled']:
            if result.extended.products:
                issues.append({'code': 'PRODUCT_UNLINKED', 'field': section})
            continue
        options = definition['extended'][section]
        if not options['enabled']:
            continue
        for item in getattr(result.extended, section):
            row = asdict(item)
            if section == 'products':
                position = item.experience
                if type(position) is not int or not 0 <= position < len(experiences):
                    issues.append({'code': 'PRODUCT_UNLINKED', 'field': section})
                    continue
                row = {
                    key: row[key] for key in ('experience', 'name', 'client', 'domain', 'evidence')
                }
            evidence = {}
            for key, value in row.items():
                if key in ('evidence', 'experience', 'domain') or value is None:
                    continue
                source = item.evidence if section == 'skills' else item.evidence.get(key)
                span = None
                if source is not None:
                    span = (
                        asdict(source)
                        if section == 'education' and key in ('start', 'end')
                        else _string_evidence(value, source)
                    )
                if span is None:
                    row[key] = None
                    issues.append({'code': 'QUOTE_NOT_FOUND', 'field': section})
                else:
                    evidence[key] = span
            if section == 'education':
                required_missing = row['school'] is None and row['degree'] is None
            else:
                required_missing = row['language' if section == 'languages' else 'name'] is None
            if required_missing:
                continue
            row['evidence'] = evidence
            extended[section].append(row)
        if len(extended[section]) > options['maxItems']:
            extended[section] = extended[section][: options['maxItems']]
            issues.append({'code': 'V3_LIMIT_EXCEEDED', 'field': section})
    return extended


def _quoted(value, evidence) -> dict | None:
    span = _string_evidence(value, evidence)
    return None if span is None else {'value': value, 'evidence': span}


def _objective(parts) -> dict | None:
    if (
        not parts
        or len(parts) > 8
        or not all(
            p.page > 0 and p.start >= 0 and p.text and p.end - p.start == len(p.text) for p in parts
        )
        or not all(
            (right.page, right.start) >= (left.page, left.end)
            for left, right in zip(parts, parts[1:])
        )
    ):
        return None
    value = ' '.join(part.text for part in parts)
    if len(value) > 6000 or not re.sub(_SPACE + '+', ' ', value).strip(' \x1c\x1d\x1e\x1f'):
        return None
    return {'value': value, 'evidence': [asdict(part) for part in parts]}


def _reference(reference, contacts: dict) -> dict | None:
    row = {key: getattr(reference, key) for key in ('name', 'title', 'company', 'relation')}
    row.update(email=None, phone=None, span=asdict(reference.span))
    evidence = {}
    for key in ('name', 'title', 'company', 'relation'):
        if row[key] is None:
            continue
        source = reference.evidence.get(key)
        span = None if source is None else _string_evidence(row[key], source)
        if span is None:
            row[key] = None
        else:
            evidence[key] = span
    if row['name'] is None and row['title'] is None and row['company'] is None:
        return None
    for key, field in contacts.items():
        row[key] = field.value
        evidence[key] = asdict(field.evidence)
    row['evidence'] = evidence
    return row


def _span_encloses(row: dict, span: Evidence) -> bool:
    """Backend validSpan: the name evidence, or else a title/company evidence, lies inside."""
    found = row['evidence']
    if row['name'] is not None:
        return inside(Evidence(**found['name']), span)
    return any(inside(Evidence(**found[key]), span) for key in ('title', 'company') if key in found)


def _achievement(item) -> dict | None:
    row = {
        'kind': item.kind,
        'name': item.name,
        'organization': item.organization,
        'year': item.year,
    }
    evidence = {}
    for key in ('name', 'organization', 'year'):
        if row[key] is None:
            continue
        source = item.evidence.get(key)
        span = None if source is None else _string_evidence(row[key], source)
        if span is None:
            row[key] = None
        else:
            evidence[key] = span
    if row['name'] is None:
        return None
    row['evidence'] = evidence
    return row


def _template_result(source, config, document, references, contacts) -> dict:
    """Engine 3.0 template: disabled sections carry no data, the backend cuts to maxItems."""
    template = {
        'objective': None,
        'hometown': None,
        'references': [],
        'referencesOnRequest': None,
        'achievements': [],
        'salary': {'current': None, 'expected': None},
        'links': [],
    }
    if source is not None:
        if config['objective']['enabled'] and source.objective:
            template['objective'] = _objective(source.objective)
        if config['hometown']['enabled'] and source.hometown is not None:
            template['hometown'] = _quoted(source.hometown.value, source.hometown.evidence)
        if config['references']['enabled']:
            rows = (
                _reference(reference, contact) for reference, contact in zip(references, contacts)
            )
            template['references'] = [row for row in rows if row is not None]
            if source.references_on_request is not None:
                template['referencesOnRequest'] = {'evidence': asdict(source.references_on_request)}
        if config['achievements']['enabled']:
            rows = (_achievement(item) for item in source.achievements)
            template['achievements'] = [row for row in rows if row is not None]
        if config['salary']['enabled']:
            for key, value in (
                ('current', source.salary_current),
                ('expected', source.salary_expected),
            ):
                if value is not None:
                    template['salary'][key] = _quoted(value.value, value.evidence)
    if document is not None:
        template['links'] = extract_links(
            document,
            enabled=config['links']['enabled'],
            max_items=config['links']['maxItems'],
        )
    return template


def compact_result(
    result: ExtractionResult, claim: dict, provenance: dict, document: Document | None = None
) -> bytes:
    """Respect pinned switches and preserve evidence and contact ordering."""
    definition = claim['definition']
    use_tf = claim.get('engineVersion', ENGINE) == ENGINE_V3
    use_v3 = use_tf or claim.get('engineVersion', ENGINE) == ENGINE_V2
    switches = definition['fields']
    personal = dict.fromkeys(PERSONAL)
    seen = set()
    other = []
    issues = []
    ordered = sorted(result.fields, key=lambda item: (item.evidence.page, item.evidence.start))
    spans = ()
    sent = ()
    if use_tf and result.template is not None:
        name = next((f for f in ordered if f.key == 'fullName'), None)
        candidate = None
        if name is not None and switches['fullName']['enabled']:
            # The same narrowed evidence that personal.fullName will carry.
            narrowed = _string_evidence(name.value, name.evidence)
            candidate = Evidence(**narrowed) if narrowed is not None else None
        usable = usable_spans(result.template.reference_spans, candidate)
        valid, invalid, sent = set(), set(), []
        if definition['template']['references']['enabled']:
            for reference in result.template.references:
                row = _reference(reference, {})
                if row is None:
                    continue
                if reference.span in usable and _span_encloses(row, reference.span):
                    sent.append(reference)
                    valid.add(reference.span)
                else:
                    invalid.add(reference.span)
        # A sent reference whose span fails the backend rule is dropped there, so it must not
        # swallow contacts; spans of references that are not sent keep blocking.
        spans = tuple(span for span in usable if span not in invalid or span in valid)
    for field in ordered:
        if field.key in personal and not switches[field.key]['enabled']:
            continue
        # Engine 3.0: links travel in template.links, contacts inside a reference span belong to it.
        if use_tf and (
            field.key == 'url'
            or field.key in ('email', 'phone')
            and any(inside(field.evidence, span) for span in spans)
        ):
            continue
        primary = field.key in personal and field.key not in seen
        extra = field.key in ('email', 'phone', 'url') and definition['other']['enabled']
        if not primary and not extra:
            continue
        seen.add(field.key)
        issue_field = field.key if primary else 'other'
        if field.key == 'dateOfBirth' and not _date_valid(field.value, 1900, allow_day=True):
            issues.append({'code': 'INVALID_DATE', 'field': issue_field})
            continue
        evidence = (
            asdict(field.evidence)
            if field.key in ('gender', 'dateOfBirth')
            else _string_evidence(field.value, field.evidence)
        )
        if field.key == 'summary' and len(field.value) > 6000:
            evidence = None
        elif field.key == 'summary' and field.additional_evidence:
            parts = (field.evidence, *field.additional_evidence)
            normalized_value = re.sub(_SPACE + '+', ' ', field.value).strip(' \x1c\x1d\x1e\x1f')
            normalized_text = re.sub(_SPACE + '+', ' ', '\n'.join(p.text for p in parts)).strip(
                ' \x1c\x1d\x1e\x1f'
            )
            if (
                1 <= len(parts) <= 8
                and len(field.value) <= 6000
                and normalized_value
                and normalized_value == normalized_text
                and all(
                    p.page > 0 and p.start >= 0 and p.text and p.end - p.start == len(p.text)
                    for p in parts
                )
                and all(
                    (right.page, right.start) >= (left.page, left.end)
                    for left, right in zip(parts, parts[1:])
                )
            ):
                evidence = [asdict(part) for part in parts]
            else:
                evidence = None
        if evidence is None:
            issues.append({'code': 'QUOTE_NOT_FOUND', 'field': issue_field})
            continue
        value = {'value': field.value, 'evidence': evidence}
        if primary:
            personal[field.key] = value
        else:
            other.append({'label': field.key, **value})
    for issue in result.issues:
        if issue.code not in WORKER_ISSUES or not use_v3 and issue.code in V3_WORKER_ISSUES:
            continue
        field = issue.field
        if field in ('title', 'company', 'period', 'start', 'end', 'ongoing'):
            field = 'experiences'
        if use_v3 and field is not None and field.split('.', 1)[0] in EXTENDED:
            field = field.split('.', 1)[0]
        if field not in (*PERSONAL, 'experiences', 'other', *(EXTENDED if use_v3 else ())):
            field = None
        issues.append({'code': issue.code, 'field': field})
    if not definition['other']['enabled']:
        other = []
    elif len(other) > definition['other']['maxItems']:
        other = other[: definition['other']['maxItems']]
        issues.append({'code': 'OTHER_TRUNCATED', 'field': 'other'})
    experiences = []
    if switches['experiences']['enabled']:
        for item in result.experiences:
            row = asdict(item)
            for key in ('title', 'company'):
                if row[key] is not None:
                    evidence = _string_evidence(row[key], item.evidence[key])
                    if evidence is None:
                        row[key] = None
                        issues.append({'code': 'QUOTE_NOT_FOUND', 'field': 'experiences'})
                    else:
                        row['evidence'][key] = evidence
            if not _period_valid(row):
                row.update(start=None, end=None, ongoing=False)
                issues.append({'code': 'INVALID_DATE', 'field': 'experiences'})
            keys = {key for key in ('title', 'company') if row[key] is not None}
            if row['start'] is not None or row['end'] is not None or row['ongoing']:
                keys.add('period')
            row['evidence'] = {key: row['evidence'][key] for key in keys}
            experiences.append(row)
    payload = {
        'protocol': PROTOCOL,
        'inputSha256': claim['inputSha256'],
        'personal': personal,
        'experiences': experiences,
        'other': other,
        'issues': issues,
        'provenance': provenance,
    }
    if use_v3:
        payload['extended'] = _extended_result(result, definition, experiences, issues)
        if use_tf:
            references = tuple(sent)
            payload['template'] = _template_result(
                result.template,
                definition['template'],
                document,
                references,
                reference_contacts(ordered, references),
            )
        seen_issues = set()
        compact_issues = []
        for issue in issues:
            if issue['field'] in EXTENDED:
                key = (issue['code'], issue['field'])
                if key in seen_issues:
                    continue
                seen_issues.add(key)
            compact_issues.append(issue)
        issues = payload['issues'] = compact_issues
    body = encode(payload)
    if len(body) > 1024 * 1024:
        raise ValueError('RESULT_TOO_LARGE')

    # Fail instead of silently cutting evidence, experiences, issues or long values.
    def bounded(value):
        if isinstance(value, str) and len(value) > 2000:
            raise ValueError('INVALID_OUTPUT')
        if isinstance(value, dict):
            for child in value.values():
                bounded(child)
        if isinstance(value, list):
            for child in value:
                bounded(child)

    if (
        len(experiences) > 50
        or len(issues) > 200
        or use_v3
        and any(len(rows) > 300 for rows in payload['extended'].values())
    ):
        raise ValueError('INVALID_OUTPUT')
    # The objective may legitimately exceed 2000 characters (up to 6000, like the summary).
    bounded({key: value for key, value in payload.items() if key != 'template'})
    if use_tf:
        # Links are capped at 2048 by http_url; the objective by its 6000 code point limit.
        bounded(
            {
                key: value
                for key, value in payload['template'].items()
                if key not in ('objective', 'links')
            }
        )
    return body
