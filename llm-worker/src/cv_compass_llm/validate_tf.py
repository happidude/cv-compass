"""Validate the TF template block locally, reusing the v3 validator for the shared part."""

import json
import re

from .evidence import locate, summary_evidence
from .schema import (
    Achievement,
    Issue,
    Reference,
    Template,
    TemplateValue,
    whole_schema_tf,
)
from .validate import parse_response, supported
from .validate_v3 import validate_whole_v3

TEMPLATE_KEYS = (
    'objective',
    'hometown',
    'references',
    'referencesOnRequest',
    'achievements',
    'salary',
)
MAX_REFERENCES = 10
MAX_ACHIEVEMENTS = 50
KINDS = ('ACHIEVEMENT', 'TRAINING')


def _text(value: str | None) -> str | None:
    return value if value is not None and value.strip() else None


def _value(item: dict, key: str, field: str, issues: list[Issue], block):
    """Return value and evidence only when value is a verbatim part of the item quote."""
    return supported(_text(item[key]), item['quote'], block, field, issues)


def _quoted(item: dict, field: str, block, issues: list[Issue]) -> TemplateValue | None:
    value, evidence = _value(item, 'value', field, issues, block)
    return TemplateValue(value, evidence) if value is not None and evidence is not None else None


def _limited(items: list, limit: int, field: str, issues: list[Issue]) -> list:
    if len(items) > limit:
        issues.append(Issue('V3_LIMIT_EXCEEDED', field))
    return items[:limit]


def _references(raw: list, block, limit: int, issues: list[Issue]) -> tuple[tuple, tuple]:
    # Spans are taken first: they later exclude contacts, even for dropped or truncated items.
    spans = tuple(span for item in raw if (span := locate(item['quote'], block)) is not None)
    references = []
    for item in _limited(raw, limit, 'references', issues):
        span = locate(item['quote'], block)
        if span is None:
            issues.append(Issue('QUOTE_NOT_FOUND', 'references'))
            continue
        values, evidence = {}, {}
        for key in ('name', 'title', 'company', 'relation'):
            values[key], source = _value(item, key, f'references.{key}', issues, block)
            if source is not None:
                evidence[key] = source
        if not any(key in evidence for key in ('name', 'title', 'company')):
            continue
        references.append(Reference(**values, span=span, evidence=evidence))
    return tuple(references), spans


def _achievements(raw: list, block, limit: int, issues: list[Issue]) -> tuple[Achievement, ...]:
    entries = []
    for item in _limited(raw, limit, 'achievements', issues):
        if item['kind'] not in KINDS or not item['name'].strip():
            continue
        name, source = _value(item, 'name', 'achievements.name', issues, block)
        if source is None:
            continue
        organization, organization_source = _value(
            item, 'organization', 'achievements.organization', issues, block
        )
        evidence = {'name': source}
        if organization_source is not None:
            evidence['organization'] = organization_source
        year = item['year'].strip() or None
        if year is not None:
            if re.fullmatch(r'\d{4}', year) is None or not 1950 <= int(year) <= 2100:
                year = None
                issues.append(Issue('INVALID_DATE', 'achievements.year'))
            else:
                year, year_source = _value(item, 'year', 'achievements.year', issues, block)
                if year_source is not None:
                    evidence['year'] = year_source
        entries.append(Achievement(item['kind'], name, organization, year, evidence))
    return tuple(entries)


def _template(
    data: dict, block, max_references: int, max_achievements: int, issues: list[Issue]
) -> Template:
    objective = None
    if len(data['objective']) > 8:
        issues.append(Issue('V3_LIMIT_EXCEEDED', 'objective'))
    elif data['objective']:
        objective = summary_evidence(data['objective'], block)
        if objective is None:
            issues.append(Issue('QUOTE_NOT_FOUND', 'objective'))
    salary = data['salary']
    request = locate(data['referencesOnRequest']['quote'], block)
    references, spans = _references(data['references'], block, max_references, issues)
    return Template(
        objective,
        _quoted(data['hometown'], 'hometown', block, issues),
        references,
        spans,
        request,
        _achievements(data['achievements'], block, max_achievements, issues),
        _quoted(salary['current'], 'salary.current', block, issues),
        _quoted(salary['expected'], 'salary.expected', block, issues),
    )


def validate_whole_tf(
    text: str,
    block,
    *,
    whole_personal: bool = True,
    max_references: int = MAX_REFERENCES,
    max_achievements: int = MAX_ACHIEVEMENTS,
    **options,
) -> tuple:
    """Return fields, experiences, extended, template and content-free issues."""
    data = parse_response(text, whole_schema_tf(whole_personal))
    if data is None:
        return (), (), None, None, (Issue('LLM_INVALID_JSON'),)
    shared = {key: value for key, value in data.items() if key not in TEMPLATE_KEYS}
    fields, experiences, extended, issues = validate_whole_v3(
        json.dumps(shared), block, whole_personal=whole_personal, **options
    )
    issues = list(issues)
    template = _template(data, block, max_references, max_achievements, issues)
    return fields, experiences, extended, template, tuple(issues)
