"""E12 slice B contracts with invented CVs and offline provider transports."""

import hashlib
import json
import unittest
from itertools import product
from unittest.mock import Mock

from test_e12_a_extended import TEXT, extended_response, legacy_response
from test_l7_api_providers import Response, envelope
from test_o4_quick_wins import settings

from cv_compass_llm.ocr_input import Document, Page
from cv_compass_llm.pipeline import extract
from cv_compass_llm.prompts import (
    BEGIN,
    END,
    EXTENDED_INSTRUCTIONS_V3,
    build_whole_prompt,
    prompt_version,
    split_static_prefix,
)
from cv_compass_llm.providers import FakeProvider, ProviderError
from cv_compass_llm.providers.anthropic_api import AnthropicProvider
from cv_compass_llm.providers.openai_api import OpenAIProvider
from cv_compass_llm.schema import (
    DOMAINS_V0,
    EXPERIENCE_SCHEMA,
    PERSONAL_SCHEMA,
    WHOLE_SCHEMA,
    Extended,
    Issue,
    whole_schema_v3,
)
from cv_compass_llm.segmenter import Block, split_lines
from cv_compass_llm.validate_v3 import validate_whole_v3

EMPTY = Extended((), (), (), (), ())
PROMPT_OPTIONS = dict(name_style='clean', prompt_rules='v4')
CV_DOCUMENTS = (
    Document(
        (Page(1, 'ok', 'Invented Azure Moth\nExperience\nFictional Spiral Systems\n2020 - 2022'),)
    ),
    Document(
        (
            Page(1, 'ok', 'Invented Copper Wren'),
            Page(
                2,
                'ok',
                'Experience\nFictional Comet Works\n2023 - 2025\n'
                'Invented extra page with a longer description',
            ),
            Page(3, 'ok', 'Skills: Fictional Weaving'),
        )
    ),
)
CVS = tuple(Block(tuple(split_lines(doc.pages))).text for doc in CV_DOCUMENTS)
INVENTED_EXAMPLES = (
    'Lotus Grip',
    'Lotus Cargo',
    'Bluefin CRM rollout',
    'term life',
    'critical illness plans',
    'Fictional Corp',
    'Moonbix',
    'HR Manager',
    'year-end party',
    'Bachelor of Lantern Engineering',
)


def config(**options):
    return settings(**(dict(mode='whole', extraction='v3', dates='v3') | PROMPT_OPTIONS | options))


def prompt(text, **options):
    return build_whole_prompt(text, extraction='v3', **(PROMPT_OPTIONS | options))


def document(text=TEXT):
    return Document((Page(1, 'ok', text),))


def send(provider_type, text, schema, extraction_config):
    opener = Mock()
    opener.open.return_value = Response(envelope(provider_type))
    provider = provider_type(
        'invented-cache-model',
        api_key='invented-api-key',
        max_output_tokens=4000,
        _opener=opener,
    )
    provider.extraction_config = extraction_config
    provider.generate(text, schema)
    return json.loads(opener.open.call_args.args[0].data)


class PromptCacheTests(unittest.TestCase):
    def test_static_prefix_is_identical_and_data_is_last(self):
        self.assertNotEqual(len(CV_DOCUMENTS[0].pages), len(CV_DOCUMENTS[1].pages))
        self.assertNotEqual(len(CVS[0]), len(CVS[1]))
        first, second = (split_static_prefix(prompt(text)) for text in CVS)
        self.assertEqual(first[0].encode(), second[0].encode())
        self.assertGreaterEqual(len(first[0]), 5000)
        for text, (static, data) in zip(CVS, (first, second)):
            self.assertTrue(data.startswith(BEGIN + '\n'))
            self.assertTrue(data.endswith('\n' + END))
            self.assertIn(text, data)
            for distinctive in ('Azure Moth', 'Copper Wren', 'extra page', 'Spiral Systems'):
                self.assertNotIn(distinctive, static)
            self.assertIn(EXTENDED_INSTRUCTIONS_V3, static)
        self.assertIsNone(split_static_prefix('Invented normalization prompt'))

    def test_first_real_delimiter_and_escaped_cv_delimiters(self):
        text = CVS[0] + BEGIN + END
        static, data = split_static_prefix(prompt(text))
        self.assertNotIn(BEGIN, static)
        self.assertEqual(data.count(BEGIN), 1)
        self.assertEqual(data.count(END), 1)
        self.assertIn('[CV_BEGIN_ESCAPED][CV_END_ESCAPED]', data)
        self.assertEqual(
            split_static_prefix('static' + BEGIN + 'data' + BEGIN),
            ('static', BEGIN + 'data' + BEGIN),
        )

    def test_version_schema_domains_and_invented_examples(self):
        self.assertTrue(prompt_version('whole', config()).endswith('-r4-x3.1'))
        self.assertEqual(
            prompt_version('whole', config(extraction='v2')),
            'llm-extraction-prompt/whole-2-clean-r4',
        )
        self.assertEqual(len(DOMAINS_V0), 26)
        for label in DOMAINS_V0:
            self.assertIn(label, EXTENDED_INSTRUCTIONS_V3)
        for example in INVENTED_EXAMPLES:
            self.assertIn(example, EXTENDED_INSTRUCTIONS_V3)
        for whole_personal in (False, True):
            static, _ = split_static_prefix(prompt('', whole_personal=whole_personal))
            self.assertIn(
                'Return only JSON matching this schema: '
                + json.dumps(whole_schema_v3(whole_personal)),
                static,
            )
            self.assertIn('For clean names', static)
            self.assertIn('EACH part is a complete standalone job title', static)

    def test_v2_payload_snapshot_without_and_with_config(self):
        text = build_whole_prompt('Invented fixed cache fixture', **PROMPT_OPTIONS)
        for provider_type, expected in (
            (OpenAIProvider, 'c86ba739c791825d18e49c19b936bb1a5163b06fa121cf59fde6705b900b8b6d'),
            (AnthropicProvider, '2214ea2ea151f2c89487376bf9d3b9889a37df7d1f567f2227ad4f9963e64437'),
        ):
            with self.subTest(provider=provider_type.__name__):
                baseline = send(provider_type, text, WHOLE_SCHEMA, None)
                explicit = send(provider_type, text, WHOLE_SCHEMA, config(extraction='v2'))
                self.assertEqual(explicit, baseline)
                self.assertEqual(
                    hashlib.sha256(json.dumps(baseline, sort_keys=True).encode()).hexdigest(),
                    expected,
                )

    def test_cache_payloads_change_only_approved_fields(self):
        keys = []
        for text in CVS:
            built = prompt(text)
            static, data = split_static_prefix(built)
            for provider_type in (OpenAIProvider, AnthropicProvider):
                with self.subTest(provider=provider_type.__name__, cv=len(text)):
                    baseline = send(provider_type, built, whole_schema_v3(True), None)
                    cached = send(provider_type, built, whole_schema_v3(True), config())
                    if provider_type is OpenAIProvider:
                        key = cached.pop('prompt_cache_key')
                        self.assertEqual(
                            key,
                            'cvc-x3:'
                            + hashlib.sha256(
                                (prompt_version('whole', config()) + '\0' + static).encode('utf-8')
                            ).hexdigest()[:32],
                        )
                        self.assertRegex(key, r'^cvc-x3:[0-9a-f]{32}$')
                        self.assertEqual(len(key), 39)
                        keys.append(key)
                        # E12.2: restore the approved two-message input before baseline comparison.
                        self.assertEqual(
                            cached['input'],
                            [
                                {'role': 'developer', 'content': static},
                                {'role': 'user', 'content': data},
                            ],
                        )
                        cached['input'] = ''.join(message['content'] for message in cached['input'])
                    else:
                        content = cached['messages'][0]['content']
                        self.assertEqual(
                            content,
                            [
                                {
                                    'type': 'text',
                                    'text': static,
                                    'cache_control': {'type': 'ephemeral'},
                                },
                                {'type': 'text', 'text': data},
                            ],
                        )
                        cached['messages'][0]['content'] = built
                    self.assertEqual(cached, baseline)
                    self.assertEqual(
                        send(provider_type, built, whole_schema_v3(True), config(extraction='v2')),
                        baseline,
                    )
        self.assertEqual(keys[0], keys[1])

    def test_openai_key_is_bounded_for_every_valid_v3_layout(self):
        version_keys = {}
        for schema_text, whole_personal, (trim_input, trim_sections) in product(
            (True, False), (True, False), ((False, False), (True, False), (True, True))
        ):
            with self.subTest(
                schema_text=schema_text,
                whole_personal=whole_personal,
                trim_input=trim_input,
                trim_sections=trim_sections,
            ):
                current = config(
                    prompt_schema_text=schema_text,
                    whole_personal=whole_personal,
                    trim_input=trim_input,
                    trim_sections=trim_sections,
                )
                keys = []
                for text in CVS:
                    built = prompt(text, schema_text=schema_text, whole_personal=whole_personal)
                    payload = send(OpenAIProvider, built, whole_schema_v3(whole_personal), current)
                    key = payload['prompt_cache_key']
                    self.assertEqual(len(key), 39)
                    self.assertRegex(key, r'^cvc-x3:[0-9a-f]{32}$')
                    keys.append(key)
                self.assertEqual(keys[0], keys[1])
                version_keys[prompt_version('whole', current)] = keys[0]
        self.assertEqual(len(version_keys), 12)
        self.assertEqual(len(set(version_keys.values())), len(version_keys))

    def test_no_delimiter_leaves_normalization_payload_unchanged(self):
        for provider_type in (OpenAIProvider, AnthropicProvider):
            text = 'Invented normalization prompt without a data delimiter'
            self.assertEqual(
                send(provider_type, text, WHOLE_SCHEMA, config()),
                send(provider_type, text, WHOLE_SCHEMA, config(extraction='v2')),
            )


class PipelineV3Tests(unittest.TestCase):
    def test_extended_and_legacy_results_match_validators_and_v4(self):
        for whole_personal in (False, True):
            with self.subTest(whole_personal=whole_personal):
                data = extended_response(whole_personal)
                header = {'personal': legacy_response()['personal']}
                provider = FakeProvider([data, header])
                result = extract(
                    document(),
                    provider,
                    mode='whole',
                    config=config(whole_personal=whole_personal),
                )
                legacy = extract(
                    document(),
                    FakeProvider([legacy_response(whole_personal), header]),
                    mode='whole',
                    config=config(extraction='v2', whole_personal=whole_personal),
                )
                expected = validate_whole_v3(
                    json.dumps(data),
                    Block(tuple(split_lines(document().pages))),
                    whole_personal=whole_personal,
                    dates='v3',
                    prompt_rules='v4',
                )[2]
                self.assertEqual(result.extended, expected)
                self.assertEqual(len(result.extended.products), 1)
                self.assertEqual(len(result.extended.skills), 1)
                self.assertEqual(len(result.extended.education), 1)
                self.assertEqual(len(result.extended.languages), 1)
                self.assertEqual(len(result.extended.certificates), 1)
                self.assertEqual(result.fields, legacy.fields)
                self.assertEqual(result.experiences, legacy.experiences)
                self.assertEqual(result.issues, legacy.issues)
                self.assertIn('extended', result.to_dict())
                self.assertNotIn('extended', legacy.to_dict())
                self.assertEqual(provider.calls[0][0], whole_schema_v3(whole_personal))
                self.assertEqual(
                    provider.prompts[0],
                    prompt(
                        Block(tuple(split_lines(document().pages))).text,
                        whole_personal=whole_personal,
                    ),
                )

    def test_invalid_json_and_provider_error_keep_empty_extended(self):
        for response, code in (
            ('{', 'LLM_INVALID_JSON'),
            (ProviderError('API_TIMEOUT'), 'PROVIDER_ERROR'),
        ):
            with self.subTest(code=code):
                provider = FakeProvider([response, {'personal': legacy_response()['personal']}])
                result = extract(document(), provider, mode='whole', config=config())
                self.assertEqual(result.extended, EMPTY)
                self.assertIn('extended', result.to_dict())
                self.assertIn(Issue(code), result.issues)
                self.assertEqual(len(provider.calls), 2)

    def test_too_long_uses_only_legacy_blocks_and_empty_extended(self):
        doc = document('Cover\nExperience\n' + 'Invented long line\n' * 6000)
        provider = FakeProvider(
            [{'personal': legacy_response()['personal']}] + [{'experiences': []}] * 20
        )
        result = extract(doc, provider, mode='whole', config=config())
        self.assertIn(Issue('WHOLE_TOO_LONG'), result.issues)
        self.assertEqual(result.extended, EMPTY)
        self.assertLessEqual(len(provider.calls), 21)
        self.assertEqual(provider.calls[0][0], PERSONAL_SCHEMA)
        self.assertTrue(all(call[0] == EXPERIENCE_SCHEMA for call in provider.calls[1:]))
        self.assertTrue(all(EXTENDED_INSTRUCTIONS_V3 not in p for p in provider.prompts))

    def test_trimmed_empty_whole_keeps_empty_extended_without_extra_calls(self):
        provider = FakeProvider([{'personal': legacy_response()['personal']}])
        result = extract(
            document('Invented Person\nExperience\n---\nPrivate'),
            provider,
            mode='whole',
            config=config(
                trim_input=True, trim_phrases=('Invented Person', 'Experience', 'Private')
            ),
        )
        self.assertEqual(result.extended, EMPTY)
        self.assertEqual(len(provider.calls), 1)
        self.assertEqual(provider.calls[0][0], PERSONAL_SCHEMA)

    def test_model_fallback_keeps_selected_extended_result(self):
        header = {'personal': legacy_response()['personal']}
        for primary_data, expected_backup_calls in (('{', 2), (extended_response(), 0)):
            with self.subTest(backup_calls=expected_backup_calls):
                backup = FakeProvider([extended_response(), header])
                result = extract(
                    document(),
                    FakeProvider([primary_data, header]),
                    mode='whole',
                    config=config(fallback_model='invented-backup'),
                    fallback_provider=backup,
                )
                self.assertEqual(len(backup.calls), expected_backup_calls)
                self.assertEqual(result.extended.products[0].name, 'Nebula Loom')
                self.assertEqual(result.extended.skills[0].name, 'FluxWeave')

    def test_always_length_is_bounded_and_reports_truncation(self):
        for guard in (False, True):
            with self.subTest(guard=guard):
                provider = FakeProvider(
                    [extended_response()] * 50,
                    metrics={'done_reason': 'length'},
                )
                result = extract(
                    document(), provider, mode='whole', config=config(ctx_guard=guard), max_blocks=1
                )
                self.assertIn(Issue('OUTPUT_TRUNCATED', 'experiences'), result.issues)
                self.assertLessEqual(len(provider.calls), 6)


if __name__ == '__main__':
    unittest.main()
