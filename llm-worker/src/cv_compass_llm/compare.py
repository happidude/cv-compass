"""Aggregate-only comparison against explicitly confirmed gold."""

import re
import unicodedata
from collections import Counter
from collections.abc import Callable
from pathlib import Path

from .batch_io import input_directory
from .gold import (
    PERSONAL_FIELDS,
    company_period,
    effective_period,
    group_experiences,
    load_gold,
    normalize,
    normalize_loose,
    result_extended,
    result_values,
)

LEGAL = re.compile(
    r'\b(công ty|cty|cổ phần|tnhh|co|ltd|jsc|corp|corporation|company|companny|group|vietnam|việt nam|viet nam|vn)\b'
)
CUT = re.compile(r'\s[-–—]\s|\s*\|\s*|\(')
EXTENDED_METRICS = (
    'products.name',
    'products.client',
    'products.domain',
    'skills',
    'education',
    'education.school',
    'languages',
    'certificates.name',
)


def _clean(value: str) -> str:
    return re.sub(r'[^0-9a-zà-ỹđ]+', '', value)


def core_company(value: str | None) -> str | None:
    if not value:
        return None
    value = re.sub(r'\(.*?\)', ' ', value)
    value = CUT.split(value)[0]
    value = normalize_loose(value) or ''
    return _clean(LEGAL.sub(' ', value)) or None


def core_title(value: str | None) -> str | None:
    if not value:
        return None
    return _clean(normalize_loose(CUT.split(value)[0]) or '') or None


def core_name(value: str | None) -> str | None:
    if not value:
        return None
    value = re.sub(r'\(.*?\)', ' ', value)
    value = re.sub(r'(?i)\b(mr|mrs|ms|miss)\b\.?', ' ', value)
    return _clean(normalize_loose(value) or '') or None


def core_text(value: str | None) -> str | None:
    """Keep the text core, discarding parenthetical details and suffixes."""
    if not value:
        return None
    value = re.sub(r'\(.*?\)', ' ', value)
    return _clean(normalize_loose(CUT.split(value)[0]) or '') or None


def core_product(value: str | None) -> str | None:
    """Strip whole generic suffix words before compacting the text core."""
    if not value:
        return None
    value = normalize_loose(CUT.split(re.sub(r'\(.*?\)', ' ', value))[0]) or ''
    while True:
        shorter = re.sub(
            r'\s+(?:project|system|program|implementation|software|dự án|hệ thống)$', '', value
        )
        if shorter == value or not core_text(shorter):
            return core_text(value)
        value = shorter


def core_school(value: str | None) -> str | None:
    """Keep the school name before campus, location or parenthetical details."""
    return core_text(re.split(r' – | - |,|\(', value)[0]) if value else None


def extended_keys(extended: dict | None, kind: str, *, core: bool = False) -> Counter:
    """Build value-only multisets; skills are unique within each document."""
    if extended is None:
        return Counter()
    text = core_text if core else normalize_loose
    company = core_company if core else normalize_loose
    title = core_title if core else normalize_loose
    keys = []
    if kind.startswith('products.'):
        for item in extended['products']:
            name = core_product(item['name']) if core else text(item['name'])
            if name is None:
                continue
            key = (company(item['company']), title(item['title']), name)
            if kind == 'products.client':
                client = text(item['client'])
                if client is None:
                    continue
                key += (client,)
            elif kind == 'products.domain':
                if item['domain'] is None:
                    continue
                key += (unicodedata.normalize('NFC', item['domain']).strip(),)
            keys.append(key)
    elif kind == 'skills':
        return Counter({key: 1 for value in extended['skills'] if (key := text(value)) is not None})
    elif kind in ('education', 'education.school'):
        for item in extended['education']:
            school = core_school(item['school']) if core else normalize_loose(item['school'])
            if school is not None:
                keys.append(
                    school if kind == 'education.school' else (school, text(item['degree']))
                )
    else:
        section, field = (
            ('languages', 'language') if kind == 'languages' else ('certificates', 'name')
        )
        keys = [key for item in extended[section] if (key := text(item[field])) is not None]
    return Counter(keys)


def _education_matches(expected: Counter, actual: Counter) -> int:
    """Match exact degrees first, then consume missing-degree entries once."""
    exact = Counter(
        {key: count for key, count in (expected & actual).items() if key[1] is not None}
    )
    expected, actual = expected - exact, actual - exact
    matched = exact.total()
    schools = {school for school, _ in expected} & {school for school, _ in actual}
    for school in schools:
        expected_missing = expected[(school, None)]
        actual_missing = actual[(school, None)]
        expected_degrees = sum(
            count
            for (name, degree), count in expected.items()
            if name == school and degree is not None
        )
        actual_degrees = sum(
            count
            for (name, degree), count in actual.items()
            if name == school and degree is not None
        )
        from_expected_missing = min(expected_missing, actual_degrees)
        from_actual_missing = min(actual_missing, expected_degrees)
        matched += (
            from_expected_missing
            + from_actual_missing
            + min(expected_missing - from_expected_missing, actual_missing - from_actual_missing)
        )
    return matched


def _score_extended(
    summary: dict, reference: dict, predicted: dict | None, *, invalid: bool = False
) -> None:
    if 'extended' not in summary:
        summary['extended'] = {
            'compared': 0,
            'missing_extended': 0,
            'invalid_extended': 0,
            **{
                kind: dict(
                    matched=0, predicted=0, gold=0, core=dict(matched=0, predicted=0, gold=0)
                )
                for kind in EXTENDED_METRICS
            },
        }
    extended = summary['extended']
    extended['compared'] += 1
    extended['missing_extended'] += predicted is None and not invalid
    extended['invalid_extended'] += invalid
    for kind in EXTENDED_METRICS:
        for core in (False, True):
            expected = extended_keys(reference, kind, core=core)
            actual = extended_keys(predicted, kind, core=core)
            counts = extended[kind]['core'] if core else extended[kind]
            counts['matched'] += (
                _education_matches(expected, actual)
                if core and kind == 'education'
                else (expected & actual).total()
            )
            counts['predicted'] += actual.total()
            counts['gold'] += expected.total()


def _finish_extended(summary: dict) -> None:
    if 'extended' not in summary:
        return
    for kind in EXTENDED_METRICS:
        counts = summary['extended'][kind]
        for level in (counts, counts['core']):
            precision = level['matched'] / level['predicted'] if level['predicted'] else 0.0
            recall = level['matched'] / level['gold'] if level['gold'] else 0.0
            level.update(
                precision=precision,
                recall=recall,
                f1=2 * precision * recall / (precision + recall) if precision + recall else 0.0,
            )


def core_experience_keys(items: list[dict], kind: str) -> Counter:
    """Score core names without regrouping companies or collapsing duplicates."""
    keys = []
    for item in items:
        company = core_company(item['company'])
        if company is None:
            continue
        if kind == 'companies':
            keys.append(company)
            continue
        period = company_period(item)
        for position in item['positions']:
            title = core_title(position['title'])
            if title is None:
                continue
            start, end, ongoing = effective_period(position, period)
            if kind == 'titles':
                keys.append((company, title))
            elif kind == 'positionsYear':
                keys.append(
                    (company, title, start[:4] if start else None, end[:4] if end else None)
                )
            else:
                keys.append((company, title, start, end, ongoing))
    return Counter(keys)


def experience_keys(
    items: list[dict],
    kind: str,
    normalizer: Callable[[str | None], str | None] = normalize,
) -> Counter:
    """Build a multiset so duplicate predictions cannot inflate matches."""
    keys = []
    for item in items:
        company = normalizer(item['company'])
        if company is None:
            continue
        period = company_period(item)
        if kind == 'companies':
            keys.append(company)
        elif kind == 'companyPeriods':
            if period != (None, None, False):
                keys.append((company, *period))
        else:
            for position in item['positions']:
                title = normalizer(position['title'])
                if title is not None:
                    keys.append(
                        (company, title)
                        if kind == 'titles'
                        else (company, title, effective_period(position, period))
                    )
    return Counter(keys)


def compare(results: str | Path, gold: str | Path) -> dict:
    """Return only aggregate metrics for paired CONFIRMED documents."""
    source, references = input_directory(results), input_directory(gold)
    personal = {
        key: dict.fromkeys(('correct', 'wrong', 'missing', 'extra'), 0) for key in PERSONAL_FIELDS
    }
    experiences = {
        kind: {'matched': 0, 'predicted': 0, 'gold': 0}
        for kind in ('companies', 'companyPeriods', 'titles', 'positions')
    }
    for counts in personal.values():
        counts['loose'] = dict.fromkeys(('correct', 'wrong', 'missing', 'extra'), 0)
    for counts in experiences.values():
        counts['loose'] = {'matched': 0, 'predicted': 0, 'gold': 0}
    personal['fullName']['core'] = dict.fromkeys(('correct', 'wrong', 'missing', 'extra'), 0)
    for kind in ('companies', 'titles', 'positions'):
        experiences[kind]['core'] = {'matched': 0, 'predicted': 0, 'gold': 0}
    experiences['positions']['coreYear'] = {'matched': 0, 'predicted': 0, 'gold': 0}
    summary = {
        'compared': 0,
        'skipped_draft': 0,
        'missing_results': 0,
        'unpaired_results': 0,
        'invalid_gold': 0,
        'invalid_results': 0,
        'personal': personal,
        'experiences': experiences,
        'average_seconds': 0.0,
        'companyLocation': 'NOT_SCORED',
    }
    gold_paths = sorted(references.glob('*.gold.json'))
    summary['unpaired_results'] = sum(
        not (references / (path.name.removesuffix('.result.json') + '.gold.json')).is_file()
        for path in source.glob('*.result.json')
        if path.is_file()
    )
    for path in gold_paths:
        try:
            reference = load_gold(path)
        except ValueError:
            summary['invalid_gold'] += 1
            continue
        if reference['status'] == 'DRAFT':
            summary['skipped_draft'] += 1
            continue
        result = source / (path.name.removesuffix('.gold.json') + '.result.json')
        if not result.is_file():
            summary['missing_results'] += 1
            continue
        try:
            fields, records, seconds = result_values(result)
        except ValueError:
            summary['invalid_results'] += 1
            continue
        summary['compared'] += 1
        if 'extended' in reference:
            invalid_extended = False
            try:
                predicted_extended = result_extended(result)
            except ValueError:
                predicted_extended = None
                invalid_extended = True
            _score_extended(
                summary, reference['extended'], predicted_extended, invalid=invalid_extended
            )
        records = group_experiences(records)
        summary['average_seconds'] += (seconds - summary['average_seconds']) / summary['compared']
        for key in PERSONAL_FIELDS:
            levels = [
                (personal[key], normalize),
                (personal[key]['loose'], normalize_loose),
            ]
            if key == 'fullName':
                levels.append((personal[key]['core'], core_name))
            for counts, normalizer in levels:
                expected = normalizer(reference['personal'][key])
                actual = normalizer(fields[key])
                if expected == actual:
                    category = 'correct'
                elif expected is None:
                    category = 'extra'
                elif actual is None:
                    category = 'missing'
                else:
                    category = 'wrong'
                counts[category] += 1
        for kind, counts in experiences.items():
            levels = [
                (
                    counts,
                    experience_keys(reference['experiences'], kind),
                    experience_keys(records, kind),
                ),
                (
                    counts['loose'],
                    experience_keys(reference['experiences'], kind, normalize_loose),
                    experience_keys(records, kind, normalize_loose),
                ),
            ]
            for name, core_kind in (('core', kind), ('coreYear', 'positionsYear')):
                if name in counts:
                    levels.append(
                        (
                            counts[name],
                            core_experience_keys(reference['experiences'], core_kind),
                            core_experience_keys(records, core_kind),
                        )
                    )
            for level, expected, actual in levels:
                level['matched'] += sum((expected & actual).values())
                level['predicted'] += actual.total()
                level['gold'] += expected.total()
    for counts in experiences.values():
        levels = [counts, *(counts[key] for key in ('loose', 'core', 'coreYear') if key in counts)]
        for level in levels:
            level['precision'] = (
                level['matched'] / level['predicted'] if level['predicted'] else 0.0
            )
            level['recall'] = level['matched'] / level['gold'] if level['gold'] else 0.0
    _finish_extended(summary)
    return summary
