"""Remote extended contract checks using invented records and offline providers."""

import io
import json
import re
import tempfile
import unittest
from collections import Counter
from contextlib import redirect_stdout
from copy import deepcopy
from dataclasses import replace
from pathlib import Path
from unittest.mock import Mock, patch

from test_e12_a_extended import OPTIONS, TEXT, extended_response, legacy_response
from test_pull import TOKEN, claim, config

from cv_compass_llm.backend_client import BackendClient, encode
from cv_compass_llm.config import load_pull_config
from cv_compass_llm.pipeline import extract
from cv_compass_llm.providers.fake import FakeProvider
from cv_compass_llm.pull import _definition, run_attempt, run_pull
from cv_compass_llm.pull_payload import (
    ENGINE_V2,
    EXTENDED,
    WORKER_ISSUES,
    compact_result,
    input_document,
)
from cv_compass_llm.schema import (
    DOMAINS_V0,
    Evidence,
    Experience,
    ExtractionResult,
    FieldValue,
    Issue,
)
from cv_compass_llm.segmenter import Block, Span
from cv_compass_llm.validate_v3 import validate_whole_v3

RAW = '🧪\n' + TEXT + '\nOperations\n'
PROVENANCE = {'model': 'synthetic-model', 'promptVersion': 'synthetic-v3', 'workerVersion': 'dev'}


def pinned_v3():
    pinned = claim()
    pinned['engineVersion'] = ENGINE_V2
    pinned['definition'].update(
        schemaVersion=5,
        engineCompatibility=ENGINE_V2,
        extended={key: {'enabled': True, 'maxItems': 300} for key in EXTENDED},
    )
    return pinned


def settings():
    base = config('http://127.0.0.1')
    return replace(
        base,
        llm=replace(base.llm, extraction='v3', mode='whole', name_style='clean', **OPTIONS),
    )


def validated(data=None):
    fields, rows, extended, issues = validate_whole_v3(
        json.dumps(extended_response() if data is None else data),
        Block((Span(1, 0, len(RAW), RAW),)),
        **OPTIONS,
    )
    return ExtractionResult(fields, rows, issues, 'synthetic-v3', 'fake', extended)


def payload(result=None, pinned=None):
    return json.loads(compact_result(result or validated(), pinned or pinned_v3(), PROVENANCE))


def backend(pinned):
    client = Mock(spec=BackendClient)

    def request(method, path, token, body=None, **options):
        if path == '/claims':
            return 201, pinned
        if path.endswith('/input'):
            return 200, {'pages': [{'page': 1, 'raw_text': RAW}]}
        if path.endswith('/lease'):
            return 200, {'leaseExpiresAt': pinned['leaseExpiresAt']}
        return 200, {'status': 'ACCEPTED' if path.endswith('/result') else 'FAILED'}

    client.request.side_effect = request
    return client


class V2GoldenTests(unittest.TestCase):
    def test_missing_engine_and_v3_issues_keep_legacy_bytes(self):
        result = ExtractionResult(
            (),
            (),
            (
                Issue('DOMAIN_INVALID', 'certificates.name'),
                Issue('V3_LIMIT_EXCEEDED', 'certificates.name'),
                Issue('QUOTE_NOT_FOUND', 'certificates.name'),
                Issue('QUOTE_NOT_FOUND', 'certificates.name'),
            ),
            'synthetic-prompt',
            'fake',
        )
        expected = (
            b'{"protocol":"cv-compass.llm-mapping/1.0","inputSha256":"'
            b'0000000000000000000000000000000000000000000000000000000000000000'
            b'","personal":{"fullName":null,"gender":null,"dateOfBirth":null,'
            b'"email":null,"phone":null,"location":null,"summary":null},'
            b'"experiences":[],"other":[],"issues":['
            b'{"code":"QUOTE_NOT_FOUND","field":null},'
            b'{"code":"QUOTE_NOT_FOUND","field":null}],"provenance":{}}'
        )
        pinned = claim()
        pinned['inputSha256'] = '0' * 64
        self.assertEqual(compact_result(result, pinned, {}), expected)
        del pinned['engineVersion']
        self.assertEqual(compact_result(result, pinned, {}), expected)

    def test_result_bytes_frozen_before_v3_changes(self):
        source = Evidence(1, 2, 6, 'Luma')
        result = ExtractionResult(
            (FieldValue('fullName', 'Luma', source),),
            (Experience('Luma', None, None, None, False, {'title': source}),),
            (Issue('QUOTE_NOT_FOUND', 'company'),),
            'synthetic-prompt',
            'synthetic-provider',
        )
        pinned = claim()
        pinned['inputSha256'] = '0' * 64
        expected = (
            b'{"protocol":"cv-compass.llm-mapping/1.0","inputSha256":"'
            b'0000000000000000000000000000000000000000000000000000000000000000'
            b'","personal":{"fullName":{"value":"Luma","evidence":'
            b'{"page":1,"start":2,"end":6,"text":"Luma"}},"gender":null,'
            b'"dateOfBirth":null,"email":null,"phone":null,"location":null,"summary":null},'
            b'"experiences":[{"title":"Luma","company":null,"start":null,"end":null,'
            b'"ongoing":false,"evidence":{"title":{"page":1,"start":2,"end":6,"text":"Luma"}}}],'
            b'"other":[],"issues":[{"code":"QUOTE_NOT_FOUND","field":"experiences"}],'
            b'"provenance":{"model":"synthetic-model"}}'
        )
        self.assertEqual(compact_result(result, pinned, {'model': 'synthetic-model'}), expected)

    def test_claim_bytes(self):
        pinned = claim()
        pinned['status'] = 'ACCEPTED'
        client = backend(pinned)
        with (
            patch('cv_compass_llm.pull.BackendClient', return_value=client),
            redirect_stdout(io.StringIO()),
        ):
            self.assertEqual(run_pull(config('http://127.0.0.1'), FakeProvider([]), once=True), 0)
        self.assertEqual(
            client.request.call_args.args[3],
            b'{"protocol":"cv-compass.llm-mapping/1.0","engineVersions":'
            b'["llm-extraction/1.0"],"provenance":{"model":"synthetic-model",'
            b'"promptVersion":"llm-extraction-prompt/3","workerVersion":"dev"}}',
        )


class V3DefinitionTests(unittest.TestCase):
    def test_v5_valid_and_invalid(self):
        _definition(pinned_v3())
        for limit in (0, 300):
            pinned = pinned_v3()
            pinned['definition']['extended']['products']['maxItems'] = limit
            _definition(pinned)
        mutations = (
            lambda d: d.update(schemaVersion=4),
            lambda d: d.update(engineCompatibility='llm-extraction/1.0'),
            lambda d: d.pop('extended'),
            lambda d: d.update(extra=True),
            lambda d: d['extended'].pop('skills'),
            lambda d: d['extended'].update(extra={'enabled': True, 'maxItems': 10}),
            lambda d: d['extended'].update(products=[]),
            lambda d: d['extended']['products'].pop('enabled'),
            lambda d: d['extended']['products'].update(extra=1),
            lambda d: d['extended']['products'].update(enabled=1),
        )
        for mutate in mutations:
            pinned = pinned_v3()
            mutate(pinned['definition'])
            with (
                self.subTest(mutation=mutate),
                self.assertRaises((ValueError, KeyError, TypeError)),
            ):
                _definition(pinned)
        for limit in (-1, 301, True, 1.5, '3', None):
            pinned = pinned_v3()
            pinned['definition']['extended']['products']['maxItems'] = limit
            with (
                self.subTest(limit=limit),
                self.assertRaisesRegex(ValueError, 'BACKEND_BAD_RESPONSE'),
            ):
                _definition(pinned)

    def test_pull_shares_v3_requirements_with_run(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'synthetic.env'
            path.write_text('', encoding='utf-8')
            env = {
                'CVC_LLM_PROVIDER': 'ollama',
                'CVC_LLM_MODEL': 'synthetic-model',
                'CVC_LLM_BACKEND_URL': 'http://127.0.0.1',
                'CVC_LLM_WORKER_TOKEN': TOKEN,
                'CVC_LLM_EXTRACTION': 'v3',
                'CVC_LLM_PROMPT_RULES': 'v4',
                'CVC_LLM_MODE': 'whole',
                'CVC_LLM_EVIDENCE': 'quote',
                'CVC_LLM_NAME_STYLE': 'clean',
            }
            loaded = load_pull_config(env, path, env_file_explicit=True)
            self.assertEqual(loaded.llm.extraction, 'v3')
            for key, value, code in (
                ('CVC_LLM_PROMPT_RULES', 'v3', 'EXTRACTION_V3_REQUIRES_RULES_V4'),
                ('CVC_LLM_MODE', 'blocks', 'EXTRACTION_V3_REQUIRES_WHOLE_QUOTE_CLEAN'),
                ('CVC_LLM_EVIDENCE', 'lines', 'EXTRACTION_V3_REQUIRES_WHOLE_QUOTE_CLEAN'),
                ('CVC_LLM_NAME_STYLE', 'raw', 'EXTRACTION_V3_REQUIRES_WHOLE_QUOTE_CLEAN'),
            ):
                with self.subTest(key=key), self.assertRaisesRegex(ValueError, code):
                    load_pull_config(env | {key: value}, path, env_file_explicit=True)


class ExtendedPayloadTests(unittest.TestCase):
    def test_disabled_experiences_with_many_products_emit_one_issue(self):
        result = validated()
        result = replace(
            result, extended=replace(result.extended, products=result.extended.products * 250)
        )
        pinned = pinned_v3()
        pinned['definition']['fields']['experiences']['enabled'] = False
        body = payload(result, pinned)
        self.assertEqual(body['experiences'], [])
        self.assertEqual(body['extended']['products'], [])
        self.assertEqual(body['issues'], [{'code': 'PRODUCT_UNLINKED', 'field': 'products'}])
        self.assertLessEqual(len(body['issues']), 200)

    def test_extended_issues_deduplicate_by_code_and_root_field(self):
        result = validated()
        product = replace(result.extended.products[0], name='Absent name')
        issues = (
            Issue('QUOTE_NOT_FOUND', 'products.name'),
            Issue('QUOTE_NOT_FOUND', 'products.client'),
            Issue('DOMAIN_INVALID', 'products.domain'),
            Issue('QUOTE_NOT_FOUND', 'skills'),
            Issue('QUOTE_NOT_FOUND', 'skills'),
        )
        result = replace(
            result, issues=issues, extended=replace(result.extended, products=(product,) * 250)
        )
        body = payload(result)
        self.assertEqual(body['extended']['products'], [])
        self.assertEqual(
            body['issues'],
            [
                {'code': 'QUOTE_NOT_FOUND', 'field': 'products'},
                {'code': 'DOMAIN_INVALID', 'field': 'products'},
                {'code': 'QUOTE_NOT_FOUND', 'field': 'skills'},
            ],
        )

    def test_optional_fields_fail_individually(self):
        for section, key in (
            ('products', 'client'),
            ('languages', 'level'),
            ('certificates', 'issuer'),
            ('certificates', 'year'),
            ('education', 'major'),
            ('education', 'degree'),
            ('education', 'school'),
            ('education', 'start'),
            ('education', 'end'),
        ):
            for missing in (False, True):
                # Dates retain the full quote; only absent evidence makes them unsupported.
                if section == 'education' and key in ('start', 'end') and not missing:
                    continue
                with self.subTest(section=section, key=key, missing=missing):
                    result = validated()
                    item = getattr(result.extended, section)[0]
                    evidence = dict(item.evidence)
                    if missing:
                        del evidence[key]
                    else:
                        evidence[key] = Evidence(1, 0, 6, 'Absent')
                    item = replace(item, evidence=evidence)
                    result = replace(
                        result, extended=replace(result.extended, **{section: (item,)})
                    )
                    body = payload(result)
                    row = body['extended'][section][0]
                    self.assertIsNone(row[key])
                    self.assertNotIn(key, row['evidence'])
                    self.assertEqual(
                        body['issues'], [{'code': 'QUOTE_NOT_FOUND', 'field': section}]
                    )
                    for other, value in row.items():
                        if other not in (key, 'evidence'):
                            self.assertEqual(value, getattr(item, other))

    def test_required_fields_drop_rows(self):
        for section, keys in (
            ('products', ('name',)),
            ('skills', ('name',)),
            ('languages', ('language',)),
            ('certificates', ('name',)),
            ('education', ('school', 'degree')),
        ):
            with self.subTest(section=section):
                result = validated()
                item = getattr(result.extended, section)[0]
                if section == 'skills':
                    evidence = Evidence(1, 0, 6, 'Absent')
                else:
                    evidence = {
                        key: value for key, value in item.evidence.items() if key not in keys
                    }
                item = replace(item, evidence=evidence)
                result = replace(result, extended=replace(result.extended, **{section: (item,)}))
                body = payload(result)
                self.assertEqual(body['extended'][section], [])
                self.assertEqual(body['issues'], [{'code': 'QUOTE_NOT_FOUND', 'field': section}])

    def test_all_sections_and_code_point_evidence(self):
        body = payload()
        self.assertEqual(set(body['extended']), set(EXTENDED))
        keys = (
            {'experience', 'name', 'client', 'domain', 'evidence'},
            {'name', 'evidence'},
            {'school', 'degree', 'major', 'start', 'end', 'evidence'},
            {'language', 'level', 'evidence'},
            {'name', 'issuer', 'year', 'evidence'},
        )
        for section, expected in zip(EXTENDED, keys):
            rows = body['extended'][section]
            self.assertEqual(len(rows), 1)
            row = rows[0]
            self.assertEqual(set(row), expected)
            self.assertEqual(
                set(row['evidence']),
                {
                    key
                    for key in expected - {'experience', 'domain', 'evidence'}
                    if row[key] is not None
                },
            )
            for key, evidence in row['evidence'].items():
                self.assertEqual(evidence['page'], 1)
                self.assertEqual(RAW[evidence['start'] : evidence['end']], evidence['text'])
                if section != 'education' or key not in ('start', 'end'):
                    self.assertEqual(evidence['text'], row[key])
        product = body['extended']['products'][0]
        self.assertEqual(product['experience'], 0)
        self.assertEqual(product['evidence']['name']['start'], RAW.index('Nebula Loom'))
        education = body['extended']['education'][0]
        self.assertEqual(education['start'], '2014-09')
        self.assertIn('09/2014', education['evidence']['start']['text'])

    def test_null_fields_omit_evidence(self):
        data = extended_response()
        data['experiences'][0]['products'][0].update(client='', domain='')
        data['education'][0].update(degree='', major='', start='', end='')
        data['languages'][0]['level'] = ''
        data['certificates'][0].update(issuer='', year='')
        body = payload(validated(data))['extended']
        for section, required in (
            ('products', 'name'),
            ('education', 'school'),
            ('languages', 'language'),
            ('certificates', 'name'),
        ):
            self.assertEqual(set(body[section][0]['evidence']), {required})

    def test_disabled_and_limits(self):
        result = validated()
        for section in EXTENDED:
            pinned = pinned_v3()
            pinned['definition']['extended'][section]['enabled'] = False
            self.assertEqual(payload(result, pinned)['extended'][section], [])
            for limit in (0, 1):
                pinned = pinned_v3()
                pinned['definition']['extended'][section]['maxItems'] = limit
                duplicated = replace(
                    result.extended, **{section: getattr(result.extended, section) * 2}
                )
                body = payload(replace(result, extended=duplicated), pinned)
                self.assertEqual(len(body['extended'][section]), limit)
                self.assertIn({'code': 'V3_LIMIT_EXCEEDED', 'field': section}, body['issues'])

    def test_worker_issue_fields_and_server_codes(self):
        issues = tuple(
            Issue(code, section + '.name')
            for code in (
                'V3_LIMIT_EXCEEDED',
                'DOMAIN_INVALID',
                'DOMAIN_NOT_IN_TABLE',
                'EDUCATION_EMPTY',
                'PRODUCT_UNLINKED',
                'PRODUCT_WITHOUT_EXPERIENCE',
            )
            for section in EXTENDED
        )
        body = payload(replace(validated(), issues=issues))
        self.assertEqual(
            body['issues'],
            [{'code': issue.code, 'field': issue.field.split('.')[0]} for issue in issues],
        )
        path = Path(__file__).resolve().parents[2] / (
            'backend/src/main/java/com/cvcompass/backend/mapping/service/MappingRemoteVerifier.java'
        )
        if not path.is_file():
            self.skipTest('Repository backend verifier source is unavailable')
        source = path.read_text(encoding='utf-8')
        source = source.split('SERVER_ISSUE_CODES =', 1)[1].split(';', 1)[0]
        self.assertFalse(WORKER_ISSUES & set(re.findall(r'"([A-Z_]+)"', source)))

    def test_experience_rows_keep_positions_after_quote_and_date_rejection(self):
        result = validated()
        first = replace(
            result.experiences[0], title='Absent title', company='Absent company', start='1800'
        )
        result = replace(result, experiences=(first, result.experiences[0]))
        result = replace(
            result,
            extended=replace(
                result.extended, products=(replace(result.extended.products[0], experience=1),)
            ),
        )
        body = payload(result)
        self.assertEqual(len(body['experiences']), 2)
        self.assertIsNone(body['experiences'][0]['title'])
        self.assertIsNone(body['experiences'][0]['start'])
        self.assertEqual(body['extended']['products'][0]['experience'], 1)
        pinned = pinned_v3()
        pinned['definition']['fields']['experiences']['enabled'] = False
        body = payload(result, pinned)
        self.assertEqual(body['extended']['products'], [])
        self.assertIn({'code': 'PRODUCT_UNLINKED', 'field': 'products'}, body['issues'])

    def test_invalid_product_positions_never_match_role_names(self):
        result = validated()
        for position in (None, -1, 1, True):
            product = replace(result.extended.products[0], experience=position)
            body = payload(replace(result, extended=replace(result.extended, products=(product,))))
            self.assertEqual(body['extended']['products'], [])
            self.assertIn({'code': 'PRODUCT_UNLINKED', 'field': 'products'}, body['issues'])

    def test_empty_extended_and_v2_core_are_preserved(self):
        result = validated()
        self.assertEqual(
            payload(replace(result, extended=None))['extended'],
            dict.fromkeys(EXTENDED, []),
        )
        v2 = payload(result, claim())
        self.assertNotIn('extended', v2)
        v3 = payload(result)
        del v3['extended']
        self.assertEqual(v3, v2)

    def test_bounded_output(self):
        result = validated()
        oversized = replace(
            result.extended.skills[0], name='x' * 2001, evidence=Evidence(1, 0, 2001, 'x' * 2001)
        )
        with self.assertRaisesRegex(ValueError, 'INVALID_OUTPUT'):
            payload(replace(result, extended=replace(result.extended, skills=(oversized,))))
        many = replace(result.extended, products=result.extended.products * 301)
        body = payload(replace(result, extended=many))
        self.assertEqual(len(body['extended']['products']), 300)
        product = replace(
            result.extended.products[0],
            name='x' * 2000,
            client='y' * 2000,
            evidence={
                'name': Evidence(1, 0, 2000, 'x' * 2000),
                'client': Evidence(1, 2000, 4000, 'y' * 2000),
            },
        )
        with self.assertRaisesRegex(ValueError, 'RESULT_TOO_LARGE'):
            payload(replace(result, extended=replace(result.extended, products=(product,) * 300)))


class ProductPositionTests(unittest.TestCase):
    def pipeline(self, data, retry=None):
        responses = [data]
        if retry is not None:
            responses.append(retry)
        responses.append({'personal': legacy_response()['personal']})
        return extract(
            input_document({'pages': [{'page': 1, 'raw_text': RAW}]}),
            FakeProvider(responses),
            mode='whole',
            config=settings().llm,
        )

    def test_fragments_and_missing_roles_drop_products_and_reindex(self):
        data = extended_response()
        fragment = deepcopy(data['experiences'][0])
        fragment.update(title='Operations')
        fragment['quotes']['title'] = 'Operations'
        orphan = deepcopy(data['experiences'][0])
        orphan.update(title=None, company=None)
        data['experiences'] = [fragment, orphan, data['experiences'][0]]
        result = self.pipeline(data)
        self.assertEqual(len(result.experiences), 1)
        self.assertEqual([item.experience for item in result.extended.products], [0])
        self.assertEqual(result.issues.count(Issue('PRODUCT_UNLINKED', 'products')), 2)

    def test_duplicate_parents_point_to_kept_row(self):
        data = extended_response()
        second = deepcopy(data['experiences'][0])
        second['products'][0]['name'] = 'Loom'
        third = deepcopy(data['experiences'][0])
        third.update(title='Operations', start=None, end=None)
        third['quotes']['title'] = 'Operations'
        data['experiences'] += [third, second]
        result = self.pipeline(data)
        self.assertEqual(len(result.experiences), 2)
        self.assertEqual([item.experience for item in result.extended.products], [0, 1, 0])
        self.assertEqual(
            [item['experience'] for item in payload(result)['extended']['products']], [0, 1, 0]
        )

    def test_date_retry_replaces_products_with_retry_positions(self):
        initial = extended_response()
        initial['experiences'] *= 3
        for row in initial['experiences']:
            row['start'] = '2019'
        retry = extended_response()
        retry['experiences'] *= 3
        retry['experiences'][0]['products'][0]['name'] = 'Loom'
        result = self.pipeline(initial, retry)
        self.assertIn(Issue('DATE_RETRY'), result.issues)
        self.assertEqual(len(result.experiences), 1)
        self.assertEqual([item.experience for item in result.extended.products], [0])
        self.assertEqual([item.name for item in result.extended.products], ['Loom'])

    def test_duplicate_parents_with_same_product_keep_one_product(self):
        data = extended_response()
        data['experiences'].append(deepcopy(data['experiences'][0]))
        result = self.pipeline(data)
        self.assertEqual(len(result.experiences), 1)
        self.assertEqual(len(result.extended.products), 1)
        self.assertEqual(result.extended.products[0].experience, 0)
        self.assertEqual(len(payload(result)['extended']['products']), 1)


class PullV3Tests(unittest.TestCase):
    def test_claim_uses_engine_for_mode(self):
        pinned = pinned_v3()
        pinned['status'] = 'ACCEPTED'
        client = backend(pinned)
        with (
            patch('cv_compass_llm.pull.BackendClient', return_value=client),
            redirect_stdout(io.StringIO()),
        ):
            self.assertEqual(run_pull(settings(), FakeProvider([]), once=True), 0)
        posted = json.loads(client.request.call_args.args[3])
        self.assertEqual(posted['engineVersions'], [ENGINE_V2])

    def test_run_attempt_puts_all_extended_sections(self):
        pinned = pinned_v3()
        client = backend(pinned)
        provider = FakeProvider([extended_response(), {'personal': legacy_response()['personal']}])
        counts = Counter()
        run_attempt(client, settings(), provider, pinned, 'synthetic-lease', PROVENANCE, counts)
        self.assertEqual(counts['accepted'], 1)
        requests = [
            call for call in client.request.call_args_list if call.args[1].endswith('/result')
        ]
        self.assertEqual(len(requests), 1)
        self.assertEqual(requests[0].args[0], 'PUT')
        body = json.loads(requests[0].args[3])
        self.assertEqual(set(body['extended']), set(EXTENDED))
        self.assertTrue(all(len(rows) == 1 for rows in body['extended'].values()))
        self.assertEqual(body['extended'], payload()['extended'])

    def test_mismatched_engine_fails_before_provider_or_input(self):
        for current, pinned in ((config('http://127.0.0.1'), pinned_v3()), (settings(), claim())):
            client = backend(pinned)
            provider = FakeProvider([])
            counts = Counter()
            run_attempt(client, current, provider, pinned, 'synthetic-lease', PROVENANCE, counts)
            self.assertEqual(counts['failed'], 1)
            self.assertEqual(provider.calls, [])
            self.assertEqual(len(client.request.call_args_list), 1)
            request = client.request.call_args
            self.assertTrue(request.args[1].endswith('/failure'))
            self.assertEqual(request.args[3], encode({'code': 'UNSUPPORTED_ENGINE'}))


class DomainParityTests(unittest.TestCase):
    def test_domain_labels_match_seed_exactly(self):
        path = Path(__file__).resolve().parents[2] / (
            'backend/src/main/resources/db/migration/V18__candidate_structured_extraction.sql'
        )
        if not path.is_file():
            self.skipTest('Repository root with V18 domain seed is unavailable')
        rows = re.findall(
            r"\('DOMAIN','([^']+)','((?:[^']|'')*)','domain-v0',true\)",
            path.read_text(encoding='utf-8'),
        )
        labels = tuple(label.replace("''", "'") for code, label in rows if code != 'OTHER')
        self.assertEqual(len(labels), 26)
        self.assertEqual(DOMAINS_V0, labels)
