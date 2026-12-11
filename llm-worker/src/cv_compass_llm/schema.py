"""Frozen extraction records and strict JSON response schemas."""

from copy import deepcopy
from dataclasses import asdict, dataclass


@dataclass(frozen=True)
class Evidence:
    page: int
    start: int
    end: int
    text: str


@dataclass(frozen=True)
class FieldValue:
    key: str
    value: str
    evidence: Evidence
    additional_evidence: tuple[Evidence, ...] = ()


@dataclass(frozen=True)
class Experience:
    title: str | None
    company: str | None
    start: str | None
    end: str | None
    ongoing: bool
    evidence: dict[str, Evidence]


@dataclass(frozen=True)
class Issue:
    code: str
    field: str | None = None


@dataclass(frozen=True)
class Product:
    title: str | None
    company: str | None
    name: str
    client: str | None
    domain: str | None
    evidence: dict[str, Evidence]
    experience: int | None = None


@dataclass(frozen=True)
class Skill:
    name: str
    evidence: Evidence


@dataclass(frozen=True)
class Education:
    school: str | None
    degree: str | None
    major: str | None
    start: str | None
    end: str | None
    evidence: dict[str, Evidence]


@dataclass(frozen=True)
class Language:
    language: str
    level: str | None
    evidence: dict[str, Evidence]


@dataclass(frozen=True)
class Certificate:
    name: str
    issuer: str | None
    year: str | None
    evidence: dict[str, Evidence]


@dataclass(frozen=True)
class Extended:
    products: tuple[Product, ...]
    skills: tuple[Skill, ...]
    education: tuple[Education, ...]
    languages: tuple[Language, ...]
    certificates: tuple[Certificate, ...]


@dataclass(frozen=True)
class TemplateValue:
    value: str
    evidence: Evidence


@dataclass(frozen=True)
class Reference:
    # LLM never returns email/phone; the worker assigns them from the span later.
    name: str | None
    title: str | None
    company: str | None
    relation: str | None
    span: Evidence
    evidence: dict[str, Evidence]


@dataclass(frozen=True)
class Achievement:
    kind: str
    name: str
    organization: str | None
    year: str | None
    evidence: dict[str, Evidence]


@dataclass(frozen=True)
class Template:
    objective: tuple[Evidence, ...] | None
    hometown: TemplateValue | None
    references: tuple[Reference, ...]
    # Quote span of every locatable reference, taken before any value filtering or truncation.
    reference_spans: tuple[Evidence, ...]
    references_on_request: Evidence | None
    achievements: tuple[Achievement, ...]
    salary_current: TemplateValue | None
    salary_expected: TemplateValue | None


@dataclass(frozen=True)
class ExtractionResult:
    fields: tuple[FieldValue, ...]
    experiences: tuple[Experience, ...]
    issues: tuple[Issue, ...]
    prompt_version: str
    provider_name: str
    extended: Extended | None = None
    template: Template | None = None

    def to_dict(self) -> dict:
        """Return extraction records as a JSON-serializable structure."""
        result = asdict(self)
        if self.extended is None:
            del result['extended']
        if self.template is None:
            del result['template']
        return result


def object_schema(properties: dict) -> dict:
    """Build a strict object schema requiring every declared key."""
    return {
        'type': 'object',
        'properties': properties,
        'required': list(properties),
        'additionalProperties': False,
    }


NULL_STRING = {'type': ['string', 'null']}
PERSONAL_KEYS = ('fullName', 'gender', 'location', 'dateOfBirth', 'summary')
WHOLE_PERSONAL_SCHEMA = object_schema(
    {
        'personal': object_schema(
            {
                key: {
                    'anyOf': [
                        object_schema(
                            {
                                'value': (
                                    {'type': 'string', 'enum': ['MALE', 'FEMALE', 'OTHER']}
                                    if key == 'gender'
                                    else {'type': 'string'}
                                ),
                                'quote': {'type': 'string'},
                            }
                        ),
                        {'type': 'null'},
                    ]
                }
                for key in PERSONAL_KEYS
            }
        )
    }
)
PERSONAL_SCHEMA = object_schema(
    {
        'personal': object_schema(
            {
                **WHOLE_PERSONAL_SCHEMA['properties']['personal']['properties'],
                'summary': {
                    'anyOf': [
                        {
                            'type': 'array',
                            'minItems': 1,
                            'maxItems': 8,
                            'items': object_schema(
                                {
                                    'quoteStart': {'type': 'string'},
                                    'quoteEnd': {'type': 'string'},
                                }
                            ),
                        },
                        {'type': 'null'},
                    ]
                },
            }
        )
    }
)
EXPERIENCE_SCHEMA = object_schema(
    {
        'experiences': {
            'type': 'array',
            'items': object_schema(
                {
                    'title': NULL_STRING,
                    'company': NULL_STRING,
                    'start': NULL_STRING,
                    'end': NULL_STRING,
                    'ongoing': {'type': 'boolean'},
                    'quotes': object_schema(
                        {key: NULL_STRING for key in ('title', 'company', 'period')}
                    ),
                }
            ),
        }
    }
)
WHOLE_SCHEMA = object_schema(
    {
        'personal': WHOLE_PERSONAL_SCHEMA['properties']['personal'],
        'experiences': EXPERIENCE_SCHEMA['properties']['experiences'],
    }
)

DOMAINS_V0 = (
    'Ngân hàng',
    'Fintech / Thanh toán / Ví điện tử',
    'Bảo hiểm',
    'Chứng khoán / Đầu tư',
    'TMĐT / Bán lẻ',
    'Logistics / Vận tải / Chuỗi cung ứng',
    'ERP / Quản trị doanh nghiệp',
    'CRM / Bán hàng / Marketing',
    'HRM / Nhân sự',
    'Giáo dục / EdTech',
    'Y tế / HealthTech',
    'Dược phẩm / Thiết bị y tế',
    'FMCG / Hàng tiêu dùng',
    'Thực phẩm & Đồ uống',
    'Nông nghiệp / Thức ăn chăn nuôi',
    'Sản xuất công nghiệp',
    'Xây dựng / Bất động sản',
    'Năng lượng / Dầu khí',
    'Viễn thông',
    'Truyền thông / Giải trí / Game',
    'Du lịch / Khách sạn / Hàng không',
    'Ô tô / Xe máy',
    'Chính phủ / Dịch vụ công',
    'An ninh mạng',
    'Hạ tầng / Cloud / DevOps',
    'Dữ liệu / AI',
)
DOMAIN_OTHER_PREFIX = 'Khác: '
PRODUCT = object_schema({key: {'type': 'string'} for key in ('name', 'client', 'domain', 'quote')})


def whole_schema_v3(whole_personal: bool) -> dict:
    """Extend a private copy without adding nullable fields or changing v2 schemas."""
    schema = deepcopy(WHOLE_SCHEMA if whole_personal else EXPERIENCE_SCHEMA)
    item = schema['properties']['experiences']['items']
    item['properties']['products'] = {'type': 'array', 'items': deepcopy(PRODUCT)}
    item['required'].append('products')
    for name, keys in (
        ('skills', ('name', 'quote')),
        ('education', ('school', 'degree', 'major', 'start', 'end', 'quote')),
        ('languages', ('language', 'level', 'quote')),
        ('certificates', ('name', 'issuer', 'year', 'quote')),
    ):
        schema['properties'][name] = {
            'type': 'array',
            'items': object_schema({key: {'type': 'string'} for key in keys}),
        }
        schema['required'].append(name)
    return schema


def whole_schema_tf(whole_personal: bool) -> dict:
    """Extend a private v3 copy with template keys; v2/v3 schemas stay untouched."""
    schema = whole_schema_v3(whole_personal)
    text = {'type': 'string'}
    quoted = object_schema({'value': text, 'quote': text})
    schema['properties'].update(
        {
            'objective': {
                'type': 'array',
                'items': object_schema({'quoteStart': text, 'quoteEnd': text}),
            },
            'hometown': deepcopy(quoted),
            'references': {
                'type': 'array',
                'items': object_schema(
                    {key: text for key in ('name', 'title', 'company', 'relation', 'quote')}
                ),
            },
            'referencesOnRequest': object_schema({'quote': text}),
            'achievements': {
                'type': 'array',
                'items': object_schema(
                    {
                        'kind': {'type': 'string', 'enum': ['ACHIEVEMENT', 'TRAINING']},
                        **{key: text for key in ('name', 'organization', 'year', 'quote')},
                    }
                ),
            },
            'salary': object_schema({'current': deepcopy(quoted), 'expected': deepcopy(quoted)}),
        }
    )
    schema['required'].extend(
        ['objective', 'hometown', 'references', 'referencesOnRequest', 'achievements', 'salary']
    )
    return schema


NULL_LINE = {'type': ['integer', 'null']}
LINE_TEXT_SCHEMA = object_schema({'line': NULL_LINE, 'text': NULL_STRING})
LINE_VALUE_SCHEMA = object_schema({'line': NULL_LINE, 'value': NULL_STRING})
LINES_EXPERIENCE_SCHEMA = object_schema(
    {
        'experiences': {
            'type': 'array',
            'items': object_schema(
                {
                    'title': LINE_VALUE_SCHEMA,
                    'company': LINE_VALUE_SCHEMA,
                    'period': LINE_TEXT_SCHEMA,
                    'ongoing': {'type': 'boolean'},
                }
            ),
        }
    }
)
LINES_PERSONAL_SCHEMA = object_schema(
    {
        'personal': object_schema(
            {
                'fullName': LINE_VALUE_SCHEMA,
                'location': object_schema(
                    {'line': NULL_LINE, 'endLine': NULL_LINE, 'value': NULL_STRING}
                ),
                'gender': object_schema(
                    {
                        'line': NULL_LINE,
                        'value': {
                            'anyOf': [
                                {'type': 'string', 'enum': ['MALE', 'FEMALE', 'OTHER']},
                                {'type': 'null'},
                            ]
                        },
                    }
                ),
                'dateOfBirth': LINE_VALUE_SCHEMA,
                'summary': {
                    'type': 'array',
                    'maxItems': 8,
                    'items': object_schema(
                        {'startLine': {'type': 'integer'}, 'endLine': {'type': 'integer'}}
                    ),
                },
            }
        )
    }
)
