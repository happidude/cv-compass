import { Badge, Button } from "../../shared/ui";
import type { Basic, Proposal } from "./schema";

const sectionTitles: Record<string, string> = {
  products: "sản phẩm",
  skills: "kỹ năng",
  education: "học vấn",
  languages: "ngoại ngữ",
  certificates: "chứng chỉ",
  references: "người tham chiếu",
  achievements: "thành tích và đào tạo",
  salaries: "lương",
  links: "liên kết",
};
/** Raw parser keys shown for each proposal section, in reading order. */
const itemKeys: Record<string, string[]> = {
  products: ["name", "client", "domainCode", "domainOtherLabel"],
  skills: ["name"],
  education: ["school", "degree", "major", "start", "end"],
  languages: ["language", "level"],
  certificates: ["name", "issuer", "year"],
  references: ["name", "title", "company", "relation", "email", "phone"],
  achievements: ["kind", "name", "organization", "year"],
  salaries: ["kind", "raw"],
  links: ["url"],
};

function show(value: unknown): string | undefined {
  if (typeof value === "string") return value.trim() || undefined;
  if (typeof value === "number") return String(value);
  if (value && typeof value === "object") {
    const { year, month } = value as { year?: unknown; month?: unknown };
    if (typeof year === "number")
      return typeof month === "number"
        ? `${String(month).padStart(2, "0")}/${year}`
        : String(year);
  }
  return undefined;
}

/** Objective, hometown and the references-on-request flag of a personal proposal. */
export function PersonalProposalExtras({
  patch,
  referencesOnRequest,
}: {
  patch: Basic;
  referencesOnRequest: boolean;
}) {
  const rows = [
    ["Mục tiêu đề xuất", patch.objective],
    ["Quê quán đề xuất", patch.hometown],
  ] as const;
  return (
    <div className="field-list">
      {rows.map(
        ([label, value]) =>
          value && (
            <p key={label}>
              <strong>{label}:</strong> {value}
            </p>
          ),
      )}
      {referencesOnRequest && (
        <p>
          <Badge tone="info">
            Đề xuất: cung cấp người tham chiếu khi được yêu cầu
          </Badge>
        </p>
      )}
    </div>
  );
}

/** Only ACCEPT and REJECT: the backend refuses EDIT for an EXTENDED proposal. */
export function ExtendedProposal({
  proposal,
  saving,
  onDecision,
}: {
  proposal: Extract<Proposal, { kind: "EXTENDED" }>;
  saving: boolean;
  onDecision: (decision: "ACCEPT" | "REJECT") => void;
}) {
  const { section, items } = proposal.data;
  const keys = itemKeys[section];
  const title = sectionTitles[section] ?? "dữ liệu mở rộng";
  return (
    <section className="proposal" aria-label={`Đề xuất ${title}`}>
      <h3>
        Đề xuất {title} từ tài liệu #{proposal.documentId}
      </h3>
      {items.length === 0 ? (
        <p className="muted">Đề xuất không có mục nào.</p>
      ) : (
        <ul className="field-list">
          {items.map((item, index) => (
            <li key={index}>
              {/* Unknown sections show every scalar value rather than guessing a layout. */}
              {(keys ?? Object.keys(item).filter((k) => k !== "evidence"))
                .map((key) => show(item[key]))
                .filter(Boolean)
                .join(" · ") || "Mục không có nội dung hiển thị"}
            </li>
          ))}
        </ul>
      )}
      <div className="btn-row">
        <Button disabled={saving} onClick={() => onDecision("ACCEPT")}>
          Chấp nhận đề xuất
        </Button>
        <Button
          variant="danger"
          disabled={saving}
          onClick={() => onDecision("REJECT")}
        >
          Từ chối đề xuất
        </Button>
      </div>
    </section>
  );
}
