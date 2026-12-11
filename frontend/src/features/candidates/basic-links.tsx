import { Badge } from "../../shared/ui";
import { EvidenceButton } from "./evidence";
import { AddItem } from "./extended-edit";
import { List, text, type Source } from "./profile-parts";
import type { Basic, ExtendedItem, PersonalInfo } from "./schema";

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
  OTHER: "Khác",
};

function Row({
  label,
  value,
  children,
}: {
  label: string;
  value?: string | null;
  children?: React.ReactNode;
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
          <List items={links} section="links" {...source}>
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
          <AddItem section="links" edit={source.edit} />
        </div>
      </div>
    </div>
  );
}
