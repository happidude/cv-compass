import type { ReactNode } from "react";
import { Badge, Empty } from "../../shared/ui";
import { EvidenceButton } from "./evidence";
import type { Evidence } from "./experience";
import { stateLabel, stateTone } from "./labels";
import type { Basic, ExtendedItem, PersonalInfo, Profile } from "./schema";

type OnEvidence = (doc: string, evidence: Evidence) => void;
type Documents = readonly { id: string }[];
type Source = { documents: Documents; onEvidence: OnEvidence };

const text = (item: ExtendedItem, key: string) => {
  const value = item[key];
  return typeof value === "string" && value.trim()
    ? value
    : typeof value === "number"
      ? String(value)
      : undefined;
};
const amount = (item: ExtendedItem, key: string) => {
  const value = item[key];
  const n = typeof value === "string" ? Number(value) : value;
  return typeof n === "number" && Number.isFinite(n) ? n : undefined;
};
const join = (parts: (string | undefined)[], separator = " · ") =>
  parts.filter(Boolean).join(separator);

/** Only http(s) URLs become links; anything else stays plain text. */
export function safeHref(value: string | undefined) {
  if (!value) return undefined;
  try {
    const url = new URL(value);
    return url.protocol === "http:" || url.protocol === "https:"
      ? url.href
      : undefined;
  } catch {
    return undefined;
  }
}

const linkKinds: Record<string, string> = {
  LINKEDIN: "LinkedIn",
  GITHUB: "GitHub",
  FACEBOOK: "Facebook",
  PORTFOLIO: "Portfolio",
  WEBSITE: "Website",
  OTHER: "Khác",
};
const achievementKinds: Record<string, string> = {
  ACHIEVEMENT: "Thành tích",
  AWARD: "Giải thưởng",
  TRAINING: "Đào tạo",
  COURSE: "Khóa học",
};
const salaryKinds = { current: "Hiện tại", expected: "Mong muốn" } as const;
const periods: Record<string, string> = {
  MONTH: "tháng",
  YEAR: "năm",
  WEEK: "tuần",
  DAY: "ngày",
  HOUR: "giờ",
};
const taxes: Record<string, string> = {
  GROSS: "Gross",
  NET: "Net",
};

function spans(item: ExtendedItem) {
  return Object.values(item.evidence ?? {}).filter(
    (span): span is NonNullable<typeof span> => !!span,
  );
}

/** One extended value: content, review badge and evidence chips. */
function Line({
  item,
  documents,
  onEvidence,
  children,
}: Source & { item: ExtendedItem; children: ReactNode }) {
  const doc = item.documentId;
  const canView = !!doc && documents.some((d) => d.id === doc);
  return (
    <li className="field-row__body">
      <div>{children}</div>
      <div className="field-row__meta">
        <Badge tone={stateTone(item.state)}>
          {stateLabel(item.state)} · Nguồn {item.origin}
        </Badge>
        {canView &&
          spans(item).map((span, index) => (
            <EvidenceButton
              key={index}
              page={span.page}
              index={index + 1}
              label={
                span.source === "ANNOTATION"
                  ? `Đối chiếu liên kết trang ${span.page}`
                  : `Đối chiếu trang ${span.page}, đoạn ${index + 1}`
              }
              onClick={() =>
                onEvidence(doc, {
                  extractionId: span.extractionId,
                  page: span.page,
                  start: 0,
                  end: Math.max(1, span.text?.length ?? 1),
                  text: span.text ?? "",
                })
              }
            />
          ))}
      </div>
    </li>
  );
}

function List({
  items,
  children,
  ...source
}: Source & {
  items: readonly ExtendedItem[];
  children: (item: ExtendedItem) => ReactNode;
}) {
  if (items.length === 0) return <Empty inline>Chưa có</Empty>;
  return (
    <ul className="field-list">
      {items.map((item) => (
        <Line key={item.id} item={item} {...source}>
          {children(item)}
        </Line>
      ))}
    </ul>
  );
}

/** Block shell: one section per group with a stable heading and anchor. */
export function Block({
  id,
  title,
  children,
}: {
  id: string;
  title: string;
  children: ReactNode;
}) {
  return (
    <section
      className="profile-section"
      id={id}
      aria-labelledby={`${id}-title`}
    >
      <header className="profile-section__header">
        <h2 id={`${id}-title`}>{title}</h2>
      </header>
      <div className="profile-section__body">{children}</div>
    </section>
  );
}

function Row({
  label,
  value,
  children,
}: {
  label: string;
  value?: string | null;
  children?: ReactNode;
}) {
  return (
    <div className="field-row">
      <p className="field-row__label">
        <strong>{label}:</strong>
      </p>
      <div className="field-row__body">
        <p className={"field-row__value" + (value ? "" : " is-empty")}>
          <span>{value || "Chưa có"}</span>
        </p>
        {children}
      </div>
    </div>
  );
}

/** Basic rows the shared personal fields do not cover, plus labelled links. */
export function BasicExtras({
  basic,
  metadata,
  links,
  ...source
}: Source & {
  basic: Basic;
  metadata?: PersonalInfo;
  links: readonly ExtendedItem[];
}) {
  const chips = (key: "objective" | "hometown") => {
    const field = metadata?.fields[key];
    const doc = field?.documentId;
    if (!doc || !source.documents.some((d) => d.id === doc)) return null;
    return (
      <div className="field-row__meta">
        {field.evidence?.map((span, index) => (
          <EvidenceButton
            key={index}
            page={span.page}
            index={index + 1}
            label={`Đối chiếu trang ${span.page}, đoạn ${index + 1}`}
            onClick={() => source.onEvidence(doc, span)}
          />
        ))}
      </div>
    );
  };
  return (
    <div className="field-list">
      <Row label="Tỉnh hiện tại" value={basic.locationProvince} />
      <Row label="Quê quán" value={basic.hometown}>
        {chips("hometown")}
      </Row>
      <Row label="Tỉnh quê quán" value={basic.hometownProvince} />
      <Row label="Mục tiêu" value={basic.objective}>
        {chips("objective")}
      </Row>
      <div className="field-row">
        <p className="field-row__label">
          <strong>Liên kết:</strong>
        </p>
        <div className="field-row__body">
          <List items={links} {...source}>
            {(item) => {
              const raw = text(item, "urlRaw");
              const href =
                safeHref(text(item, "urlNormalized")) ?? safeHref(raw);
              const kind = text(item, "kind");
              return (
                <>
                  {kind && <Badge>{linkKinds[kind] ?? kind}</Badge>}{" "}
                  {href ? (
                    <a href={href} target="_blank" rel="noopener noreferrer">
                      {raw ?? href}
                    </a>
                  ) : (
                    <span>{raw ?? text(item, "urlNormalized")}</span>
                  )}
                </>
              );
            }}
          </List>
        </div>
      </div>
    </div>
  );
}

export function SkillsBlock({
  items,
  ...source
}: Source & { items: readonly ExtendedItem[] }) {
  return (
    <Block id="skills" title="Skills">
      <List items={items} {...source}>
        {(item) => <strong>{text(item, "nameRaw")}</strong>}
      </List>
    </Block>
  );
}

/** Products and domain of one position, shown inside its experience card. */
export function ExperienceProducts({
  items,
  experienceId,
  ...source
}: Source & { items: readonly ExtendedItem[]; experienceId: string }) {
  const own = items.filter((item) => item.experienceId === experienceId);
  return (
    <div>
      <h4>Sản phẩm / domain</h4>
      <List items={own} {...source}>
        {(item) => {
          const domain =
            text(item, "domainCode") === "OTHER"
              ? `Khác: ${text(item, "domainOtherLabel") ?? ""}`
              : (text(item, "domainLabel") ?? text(item, "domainCode"));
          return (
            <>
              <strong>{text(item, "nameRaw")}</strong>
              {" — "}
              {join([
                domain,
                text(item, "clientRaw") &&
                  `Khách hàng: ${text(item, "clientRaw")}`,
              ]) || "Chưa có domain"}
            </>
          );
        }}
      </List>
    </div>
  );
}

function dateText(value: string | undefined, precision: string | undefined) {
  const m = value && /^(\d{4})-(\d{2})/.exec(value);
  if (!m) return value;
  return precision === "YEAR" ? m[1] : `${m[2]}/${m[1]}`;
}

export function EducationBlock({
  extended,
  ...source
}: Source & { extended: Profile["extended"] }) {
  return (
    <Block id="education" title="Giáo dục">
      <h3>Trường / chuyên ngành</h3>
      <List items={extended.educations} {...source}>
        {(item) => (
          <>
            <strong>{text(item, "schoolRaw")}</strong>
            {" — "}
            {join([
              text(item, "degreeRaw") ?? text(item, "degreeLevel"),
              text(item, "majorRaw"),
              join(
                [
                  dateText(
                    text(item, "startDate"),
                    text(item, "startPrecision"),
                  ),
                  dateText(text(item, "endDate"), text(item, "endPrecision")),
                ],
                " – ",
              ),
            ])}
          </>
        )}
      </List>
      <h3>Chứng chỉ</h3>
      <List items={extended.certificates} {...source}>
        {(item) =>
          join([
            text(item, "nameRaw"),
            text(item, "issuerRaw"),
            text(item, "year"),
          ])
        }
      </List>
      <h3>Ngoại ngữ</h3>
      <List items={extended.languages} {...source}>
        {(item) =>
          join([text(item, "languageRaw"), text(item, "levelRaw")], " — ")
        }
      </List>
    </Block>
  );
}

export function AchievementsBlock({
  items,
  ...source
}: Source & { items: readonly ExtendedItem[] }) {
  return (
    <Block id="achievements" title="Achievements & Training">
      <List items={items} {...source}>
        {(item) => {
          const kind = text(item, "kind");
          return (
            <>
              {kind && <Badge>{achievementKinds[kind] ?? kind}</Badge>}{" "}
              <strong>{text(item, "nameRaw")}</strong>{" "}
              {join([text(item, "organizationRaw"), text(item, "year")])}
            </>
          );
        }}
      </List>
    </Block>
  );
}

export function ReferencesBlock({
  items,
  onRequest,
  ...source
}: Source & { items: readonly ExtendedItem[]; onRequest: boolean }) {
  return (
    <Block id="references" title="References">
      {onRequest && <Badge tone="info">Cung cấp khi được yêu cầu</Badge>}
      <List items={items} {...source}>
        {(item) => (
          <>
            <strong>{text(item, "nameRaw")}</strong>
            {" — "}
            {join([
              text(item, "titleRaw"),
              text(item, "companyRaw"),
              text(item, "relationRaw"),
              text(item, "email"),
              text(item, "phone"),
            ])}
          </>
        )}
      </List>
    </Block>
  );
}

const money = (value: number) => value.toLocaleString("vi-VN");

function SalaryValue({ item }: { item: ExtendedItem }) {
  const min = amount(item, "minAmount");
  const max = amount(item, "maxAmount");
  const negotiable = item.negotiable === true;
  const normalized = item.normalized !== false;
  const range =
    min !== undefined && max !== undefined && min !== max
      ? `${money(min)} – ${money(max)}`
      : min !== undefined || max !== undefined
        ? money((min ?? max) as number)
        : undefined;
  const period = text(item, "period");
  const tax = text(item, "taxBasis");
  return (
    <>
      <p>
        Nguyên văn: <strong>{text(item, "raw") ?? "Chưa có"}</strong>
      </p>
      {normalized ? (
        <p>
          Chuẩn hóa:{" "}
          {join(
            [
              range &&
                join([range, text(item, "currency")], " ") +
                  (period ? ` / ${periods[period] ?? period}` : ""),
              tax && (taxes[tax] ?? tax),
              negotiable ? "Thương lượng" : undefined,
            ],
            ", ",
          ) || "Chưa có"}
        </p>
      ) : (
        <p role="alert" className="field-row__issue">
          Chưa chuẩn hóa được mức lương; chỉ có nguyên văn.
        </p>
      )}
    </>
  );
}

export function SalaryBlock({
  salaries,
  ...source
}: Source & { salaries: Profile["template"]["salaries"] }) {
  return (
    <Block id="salary" title="Lương">
      <div className="field-list">
        {(["current", "expected"] as const).map((kind) => {
          const item = salaries[kind];
          return (
            <div className="field-row" key={kind}>
              <p className="field-row__label">
                <strong>{salaryKinds[kind]}:</strong>
              </p>
              <div className="field-row__body">
                {item ? (
                  <List items={[item]} {...source}>
                    {(row) => <SalaryValue item={row} />}
                  </List>
                ) : (
                  <Empty inline>Chưa có</Empty>
                )}
              </div>
            </div>
          );
        })}
      </div>
    </Block>
  );
}
