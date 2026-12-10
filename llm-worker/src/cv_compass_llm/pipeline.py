"""Pure extraction orchestration; no I/O, logging or persistence."""

from collections.abc import Callable
from dataclasses import replace
from math import ceil
from time import perf_counter

from .config import LlmConfig
from .contacts import extract_contacts
from .lifecycle import call_metrics
from .lines import block_lines, number_lines
from .ocr_input import Document
from .prompts import (
    build_experience_prompt,
    build_lines_prompt,
    build_personal_prompt,
    build_whole_prompt,
    prompt_version,
)
from .providers.base import LlmProvider, ProviderError
from .schema import (
    EXPERIENCE_SCHEMA,
    LINES_EXPERIENCE_SCHEMA,
    LINES_PERSONAL_SCHEMA,
    PERSONAL_KEYS,
    PERSONAL_SCHEMA,
    WHOLE_SCHEMA,
    Extended,
    ExtractionResult,
    Issue,
    whole_schema_tf,
    whole_schema_v3,
)
from .segmenter import (
    EXPERIENCE_HEADINGS,
    OTHER_HEADINGS,
    Block,
    build_header,
    scan_headings,
    segment,
    split_lines,
)
from .trim import compact_text, trim_spans
from .validate import (
    validate_experiences,
    validate_line_experiences,
    validate_line_personal,
    validate_personal,
    validate_whole,
)
from .validate_tf import validate_whole_tf
from .validate_v3 import validate_whole_v3

FALLBACK_REASONS = ('INVALID_JSON', 'NO_EXPERIENCE', 'NO_FULLNAME', 'DROP_RATIO')


def fallback_reasons(
    result: ExtractionResult,
    document: Document,
    *,
    drop_ratio: float = 0.3,
    ctx_guard: bool = False,
) -> tuple[str, ...]:
    """Assess quality using fixed codes, without rerouting infrastructure failures."""
    if any(issue.code == 'PROVIDER_ERROR' for issue in result.issues):
        return ()
    if ctx_guard and any(
        issue.code in ('CONTEXT_OVERFLOW', 'WHOLE_TOO_LONG') for issue in result.issues
    ):
        return ()
    reasons = []
    if any(issue.code == 'LLM_INVALID_JSON' for issue in result.issues):
        reasons.append('INVALID_JSON')
    _, found = scan_headings(
        split_lines(tuple(page for page in document.pages if page.status == 'ok')),
        EXPERIENCE_HEADINGS,
        OTHER_HEADINGS,
    )
    if not result.experiences and found:
        reasons.append('NO_EXPERIENCE')
    if not any(field.key == 'fullName' for field in result.fields):
        reasons.append('NO_FULLNAME')
    # Validators emit this once per rejected item, after any quote errors. A quote
    # error alone can leave a valid role/company, so it must not count as a drop.
    dropped = sum(issue.code == 'EXPERIENCE_WITHOUT_ROLE' for issue in result.issues)
    total = len(result.experiences) + dropped
    if total and dropped / total >= drop_ratio:
        reasons.append('DROP_RATIO')
    return tuple(reasons)


def extract(
    document: Document,
    provider: LlmProvider,
    *,
    max_blocks: int = 20,
    on_block: Callable[[int, int, float], None] | None = None,
    mode: str = 'blocks',
    whole_timeout: float = 900,
    config: LlmConfig | None = None,
    on_trim: Callable[[int, int], None] | None = None,
    fallback_provider: LlmProvider | None = None,
    on_fallback: Callable[[tuple[str, ...]], None] | None = None,
    on_context: Callable[[dict], None] | None = None,
    on_raw: Callable[[dict], None] | None = None,
) -> ExtractionResult:
    """Extract supported CV values while isolating provider block failures."""
    if config is not None and config.fallback_model:
        if fallback_provider is None:
            raise ValueError('INVALID_FALLBACK_MODEL')
        primary_config = replace(config, fallback_model='')
        options = {
            'max_blocks': max_blocks,
            'on_block': on_block,
            'mode': mode,
            'whole_timeout': whole_timeout,
            'on_trim': on_trim,
            'on_context': on_context,
        }
        if on_raw is not None:
            options['on_raw'] = on_raw
        result = extract(document, provider, config=primary_config, **options)
        reasons = fallback_reasons(
            result, document, drop_ratio=config.fallback_drop_ratio, ctx_guard=config.ctx_guard
        )
        if on_fallback is not None:
            on_fallback(reasons)
        if reasons:
            if on_raw is not None:
                options['on_raw'] = lambda row: on_raw(
                    {**row, 'call': 'fallback', 'stage': row['call']}
                )
            return extract(
                document,
                fallback_provider,
                config=replace(primary_config, model=config.fallback_model),
                **options,
            )
        return result
    if type(max_blocks) is not int or max_blocks < 0:
        raise ValueError('INVALID_MAX_BLOCKS')
    if mode not in ('blocks', 'whole'):
        raise ValueError('INVALID_MODE')
    schema_text = config.prompt_schema_text if config is not None else True
    whole_personal = config.whole_personal if config is not None else True
    name_style = config.name_style if config is not None else 'raw'
    dates = config.dates if config is not None else 'v1'
    name_trim = config.name_trim if config is not None else 'off'
    quote_match = config.quote_match if config is not None else 'strict'
    prompt_rules = config.prompt_rules if config is not None else 'v1'
    use_tf = config is not None and config.extraction == 'tf'
    use_v3 = config is not None and config.extraction in ('v3', 'tf')
    template = None
    extended = Extended((), (), (), (), ()) if use_v3 else None
    use_lines = config is not None and config.evidence == 'lines'
    trim_input = config is not None and config.trim_input
    retained = set()
    if trim_input:
        kept, _, _, _ = trim_spans(
            split_lines(tuple(p for p in document.pages if p.status == 'ok')),
            phrases=config.trim_phrases,
            sections=config.trim_sections,
            page_count=sum(p.status == 'ok' for p in document.pages),
        )
        retained = {(span.page, span.start, span.end) for span in kept}
    line_table = (
        number_lines(split_lines(tuple(p for p in document.pages if p.status == 'ok')))[1]
        if use_lines
        else {}
    )
    fields = list(extract_contacts(document))
    issues = []
    experiences = []
    guard = config is not None and config.ctx_guard
    tiers = (
        (8192, 12288, 16384, 24576, 32768)
        if config is not None and config.ctx_fine_tiers
        else (8192, 16384, 24576, 32768)
    )

    def generate(call: str, prompt: str, schema: dict, **options) -> str:
        effective = options.get('num_ctx', config.num_ctx if config is not None else None)
        telemetry = {'discarded': []}

        def invoke() -> str:
            if on_raw is not None:
                sent_ctx = options.get('num_ctx', getattr(provider, 'num_ctx', effective))
            try:
                response = provider.generate(prompt, schema, **options)
            except ProviderError:
                if on_raw is not None:
                    on_raw(
                        {
                            'call': call,
                            'num_ctx': sent_ctx,
                            'prompt_version': prompt_version(mode, config),
                            'response': None,
                            'done_reason': None,
                        }
                    )
                raise
            if on_raw is not None:
                metrics = getattr(provider, 'last_metrics', None)
                on_raw(
                    {
                        'call': call,
                        'num_ctx': sent_ctx,
                        'prompt_version': prompt_version(mode, config),
                        'response': response,
                        'done_reason': metrics.get('done_reason')
                        if isinstance(metrics, dict)
                        else None,
                    }
                )
            return response

        try:
            if not guard:
                if effective is not None:
                    telemetry['num_ctx'] = effective
                return invoke()
            for attempt in range(2):
                if effective is not None:
                    telemetry['num_ctx'] = effective
                started = perf_counter()
                try:
                    response = invoke()
                except ProviderError as error:
                    if str(error) != 'OLLAMA_CONTEXT_OVERFLOW':
                        raise
                else:
                    metrics = getattr(provider, 'last_metrics', None)
                    metrics = metrics if isinstance(metrics, dict) else {}
                    prompt_tokens = metrics.get('prompt_tokens')
                    output_tokens = metrics.get('output_tokens')
                    full = (
                        effective is not None
                        and type(prompt_tokens) is int
                        and type(output_tokens) is int
                        and prompt_tokens + output_tokens >= effective - 32
                    )
                    if not (
                        full
                        or metrics.get('done_reason') == 'length'
                        and config.max_output_tokens is None
                    ):
                        return response
                telemetry['discarded'].append(
                    {
                        **({'num_ctx': effective} if effective is not None else {}),
                        'seconds': perf_counter() - started,
                        **call_metrics(getattr(provider, 'last_metrics', None)),
                    }
                )
                next_ctx = next((size for size in tiers if size > (effective or 8192)), None)
                if attempt or next_ctx is None:
                    raise ProviderError('OLLAMA_CONTEXT_OVERFLOW')
                effective = next_ctx
                options = {**options, 'num_ctx': next_ctx}
                telemetry['ctx_retry'] = 1
        finally:
            if on_context is not None:
                on_context(telemetry)

    def failure(error: ProviderError, field: str | None = None) -> None:
        if guard and str(error) == 'OLLAMA_CONTEXT_OVERFLOW':
            issues.append(
                Issue('WHOLE_TOO_LONG') if field is None else Issue('CONTEXT_OVERFLOW', field)
            )
        else:
            issues.append(Issue('PROVIDER_ERROR', field))

    def experience_input(block: Block) -> tuple[Block, str, dict, int]:
        original = block_lines(block, line_table)[0] if use_lines else block.text
        if trim_input:
            block = Block(tuple(s for s in block.spans if (s.page, s.start, s.end) in retained))
        if use_lines:
            text, table = block_lines(block, line_table, trim=trim_input)
        else:
            text = compact_text(block.spans) if trim_input else block.text
            table = {}
        return block, text, table, len(original)

    def report_chars(before: int, after: int) -> None:
        if trim_input and on_trim is not None:
            on_trim(before, after)

    def check_truncated(field: str) -> None:
        metrics = getattr(provider, 'last_metrics', None)
        if isinstance(metrics, dict) and metrics.get('done_reason') == 'length':
            issues.append(Issue('OUTPUT_TRUNCATED', field))

    def check_personal_empty(values, errors, source: str) -> None:
        metrics = getattr(provider, 'last_metrics', None)
        if (
            not values
            and not any(error.code == 'LLM_INVALID_JSON' for error in errors)
            and not (isinstance(metrics, dict) and metrics.get('done_reason') == 'length')
            and any(character.isalpha() for character in source)
        ):
            issues.append(Issue('PERSONAL_EMPTY'))

    whole_attempted = False
    if mode == 'whole':
        header = build_header(tuple(p for p in document.pages if p.status == 'ok'))
        block = Block(tuple(split_lines(tuple(p for p in document.pages if p.status == 'ok'))))
        block, block_text, block_table, chars_before = experience_input(block)
        prompt = (
            build_lines_prompt(
                block_text,
                whole=True,
                schema_text=schema_text,
                name_style=name_style,
                prompt_rules=prompt_rules,
            )
            if use_lines
            else build_whole_prompt(
                block_text,
                schema_text=schema_text,
                whole_personal=whole_personal,
                name_style=name_style,
                prompt_rules=prompt_rules,
                extraction='tf' if use_tf else 'v3' if use_v3 else 'v2',
            )
        )
        ratio = config.ctx_chars_per_token if config is not None else 2.5
        estimate = ceil(len(prompt) / ratio) + 4096
        num_ctx = next((size for size in tiers if size >= estimate), None)
        if trim_input and not block_text.strip():
            if on_context is not None:
                on_context({'discarded': []})
            if on_block is not None:
                on_block(1, 1 + bool(header.spans), 0.0)
        elif num_ctx is None:
            issues.append(Issue('WHOLE_TOO_LONG'))
        else:
            whole_attempted = True
            started = perf_counter() if on_block is not None else 0
            report_chars(chars_before, len(block_text))
            schema = (
                LINES_EXPERIENCE_SCHEMA
                if use_lines
                else whole_schema_tf(whole_personal)
                if use_tf
                else whole_schema_v3(whole_personal)
                if use_v3
                else WHOLE_SCHEMA
                if whole_personal
                else EXPERIENCE_SCHEMA
            )
            try:
                response = generate(
                    'whole',
                    prompt,
                    schema,
                    num_ctx=num_ctx,
                    timeout_s=whole_timeout,
                )
            except ProviderError as error:
                if use_v3:
                    check_truncated('experiences')
                failure(error)
            else:
                metrics = getattr(provider, 'last_metrics', None)
                truncated = isinstance(metrics, dict) and metrics.get('done_reason') == 'length'
                if use_lines:
                    experiences, errors = validate_line_experiences(
                        response,
                        block_table,
                        dates=dates,
                        name_trim=name_trim,
                        quote_match=quote_match,
                        prompt_rules=prompt_rules,
                    )
                elif use_tf:
                    _, experiences, validated_extended, template, errors = validate_whole_tf(
                        response,
                        block,
                        whole_personal=whole_personal,
                        dates=dates,
                        name_trim=name_trim,
                        quote_match=quote_match,
                        prompt_rules=prompt_rules,
                    )
                    if validated_extended is not None:
                        extended = validated_extended
                elif use_v3:
                    _, experiences, validated_extended, errors = validate_whole_v3(
                        response,
                        block,
                        whole_personal=whole_personal,
                        dates=dates,
                        name_trim=name_trim,
                        quote_match=quote_match,
                        prompt_rules=prompt_rules,
                    )
                    if validated_extended is not None:
                        extended = validated_extended
                else:
                    _, experiences, errors = validate_whole(
                        response,
                        block,
                        whole_personal=whole_personal,
                        dates=dates,
                        name_trim=name_trim,
                        quote_match=quote_match,
                        prompt_rules=prompt_rules,
                    )
                lost = errors.count(Issue('QUOTE_NOT_FOUND', 'start'))
                if (
                    not use_lines
                    and prompt_rules == 'v4'
                    and len(experiences) >= 3
                    and 2 * lost >= len(experiences)
                ):
                    kept = sum(experience.start is not None for experience in experiences)
                    has_failure = hasattr(provider, 'failure')
                    previous = getattr(provider, 'failure', None)
                    try:
                        retry_response = generate(
                            'whole', prompt, schema, num_ctx=num_ctx, timeout_s=whole_timeout
                        )
                    except ProviderError:
                        if has_failure:
                            # Ignore the retry's sticky failure in the lifecycle observer.
                            provider.failure = previous
                    else:
                        validator = (
                            validate_whole_tf
                            if use_tf
                            else validate_whole_v3
                            if use_v3
                            else validate_whole
                        )
                        _, retry_experiences, *retry_extended, retry_errors = validator(
                            retry_response,
                            block,
                            whole_personal=whole_personal,
                            dates=dates,
                            name_trim=name_trim,
                            quote_match=quote_match,
                            prompt_rules=prompt_rules,
                        )
                        retry_kept = sum(
                            experience.start is not None for experience in retry_experiences
                        )
                        # Invalid JSON has no date issues and cannot win by that absence.
                        if (
                            not any(error.code == 'LLM_INVALID_JSON' for error in retry_errors)
                            and len(retry_experiences) >= len(experiences)
                            and retry_kept > kept
                        ):
                            experiences, errors = retry_experiences, retry_errors
                            if use_v3:
                                extended = retry_extended[0]
                            if use_tf:
                                template = retry_extended[1]
                            metrics = getattr(provider, 'last_metrics', None)
                            truncated = (
                                isinstance(metrics, dict) and metrics.get('done_reason') == 'length'
                            )
                    issues.append(Issue('DATE_RETRY'))
                if truncated:
                    issues.append(Issue('OUTPUT_TRUNCATED', 'experiences'))
                issues.extend(error for error in errors if error.field not in PERSONAL_KEYS)
            if on_block is not None:
                on_block(1, 1 + bool(header.spans), perf_counter() - started)
    if mode == 'blocks' or any(issue.code == 'WHOLE_TOO_LONG' for issue in issues):
        header, blocks, segment_issues = segment(document)
        issues.extend(segment_issues)
    else:
        blocks = ()
    whole_called = mode == 'whole' and (
        not any(i.code == 'WHOLE_TOO_LONG' for i in issues) or guard and whole_attempted
    )
    total = int(whole_called) + bool(header.spans) + min(len(blocks), max_blocks)
    index = int(whole_called)

    def completed(started: float) -> None:
        nonlocal index
        index += 1
        if on_block is not None:
            on_block(index, total, perf_counter() - started)

    if header.spans:
        started = perf_counter() if on_block is not None else 0
        if use_lines:
            header_text, header_table = block_lines(header, line_table)
        try:
            response = generate(
                'header',
                build_lines_prompt(header_text, personal=True, schema_text=schema_text)
                if use_lines
                else build_personal_prompt(header.text, schema_text=schema_text),
                LINES_PERSONAL_SCHEMA if use_lines else PERSONAL_SCHEMA,
            )
        except ProviderError as error:
            failure(error, 'personal')
        else:
            check_truncated('personal')
            values, errors = (
                validate_line_personal(response, header_table)
                if use_lines
                else validate_personal(response, header)
            )
            fields.extend(values)
            issues.extend(errors)
            # Numbered line/page markers are metadata, not letters in the CV source.
            source = (
                ''.join(span.text for span in header_table.values()) if use_lines else header.text
            )
            check_personal_empty(values, errors, source)
        completed(started)
    if len(blocks) > max_blocks:
        issues.append(Issue('BLOCK_LIMIT_REACHED'))
    block_number = 0
    for block in blocks[:max_blocks]:
        started = perf_counter() if on_block is not None else 0
        block, block_text, block_table, chars_before = experience_input(block)
        if trim_input and not block_text.strip():
            if on_context is not None:
                on_context({'discarded': []})
            completed(started)
            continue
        report_chars(chars_before, len(block_text))
        block_number += 1
        try:
            response = generate(
                f'block-{block_number}',
                build_lines_prompt(
                    block_text,
                    schema_text=schema_text,
                    name_style=name_style,
                    prompt_rules=prompt_rules,
                )
                if use_lines
                else build_experience_prompt(
                    block_text,
                    schema_text=schema_text,
                    name_style=name_style,
                    prompt_rules=prompt_rules,
                ),
                LINES_EXPERIENCE_SCHEMA if use_lines else EXPERIENCE_SCHEMA,
            )
        except ProviderError as error:
            failure(error, 'experiences')
            completed(started)
            continue
        check_truncated('experiences')
        values, errors = (
            validate_line_experiences(
                response,
                block_table,
                dates=dates,
                name_trim=name_trim,
                quote_match=quote_match,
                prompt_rules=prompt_rules,
            )
            if use_lines
            else validate_experiences(
                response,
                block,
                dates=dates,
                name_trim=name_trim,
                quote_match=quote_match,
                prompt_rules=prompt_rules,
            )
        )
        experiences.extend(values)
        issues.extend(errors)
        completed(started)
    unique = {}
    positions = {}
    positions_by_key = {}
    for index, experience in enumerate(experiences):
        key = (experience.title, experience.company, experience.start, experience.end)
        if key not in unique:
            positions_by_key[key] = len(unique)
            unique[key] = experience
        positions[index] = positions_by_key[key]
    if use_v3:
        products = []
        seen_products = set()
        for product in extended.products:
            if product.experience not in positions:
                issues.append(Issue('PRODUCT_UNLINKED', 'products'))
                continue
            product = replace(product, experience=positions[product.experience])
            key = (product.experience, product.name, product.client)
            if key not in seen_products:
                seen_products.add(key)
                products.append(product)
        extended = replace(extended, products=tuple(products))
    return ExtractionResult(
        tuple(fields),
        tuple(unique.values()),
        tuple(issues),
        prompt_version(mode, config),
        provider.name,
        **({'extended': extended} if use_v3 else {}),
        **({'template': template} if use_tf else {}),
    )
