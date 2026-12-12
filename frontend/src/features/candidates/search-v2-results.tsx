import { Link } from "react-router-dom";
import { Badge, Button } from "../../shared/ui";
import { Snippet } from "./search-v2-snippet";
import type { SearchV2Row } from "./search-v2-schema";

const criteria = {
  TITLE: "Chức danh",
  COMPANY: "Công ty",
  PRODUCT: "Sản phẩm",
  DOMAIN: "Lĩnh vực",
  FREE_TEXT: "Chữ tự do",
};
const kinds = {
  EXACT: "khớp đúng",
  ALIAS: "qua bí danh",
  EQUIVALENT: "tương đương",
  COMPANY_NAME_FAMILY: "Cùng họ công ty (theo tên)",
  DIRECT: "trực tiếp",
  GROUP: "qua tập đoàn mẹ",
  FUZZY: "gần đúng",
  INDUSTRY: "qua ngành công ty",
  REFERENCE: "qua người tham chiếu",
  SUMMARY: "trong phần tóm tắt",
  OBJECTIVE: "trong mục tiêu nghề nghiệp",
};
const provinceSource = { LOCATION: "Hiện tại", HOMETOWN: "Quê quán" };
type Match = SearchV2Row["matches"][number];
const isAbout = (match: Match) =>
  match.kind === "SUMMARY" || match.kind === "OBJECTIVE";
/** Score can exceed 1 (hometown bonus); never show a value above 1. */
export function displayScore(score: number) {
  return Math.min(1, Math.max(0, score));
}
const missing = {
  PRODUCT: "sản phẩm",
  DOMAIN: "lĩnh vực",
  PROVINCE: "tỉnh",
  BIRTH_YEAR: "năm sinh",
  GENDER: "giới tính",
  LANGUAGES: "ngôn ngữ",
};
export function matchReason(match: Match) {
  if (match.kind === "COMPANY_NAME_FAMILY") return kinds[match.kind];
  return `${criteria[match.criterion]}: ${kinds[match.kind]}${match.kind === "FUZZY" ? ` ${match.score.toLocaleString("vi-VN", { maximumFractionDigits: 2 })}` : ""}`;
}
function date(value: string | null) {
  return value ? `${value.slice(5, 7)}/${value.slice(0, 4)}` : "Chưa rõ";
}
export function SearchV2Results({
  rows,
  describedBy,
  keywords = [],
}: {
  rows: SearchV2Row[];
  describedBy?: string;
  keywords?: string[];
}) {
  return (
    <div aria-describedby={describedBy}>
      {(
        [
          ["EXACT", "Khớp đúng"],
          ["EQUIVALENT", "Tương đương"],
          ["PARTIAL", "Khớp một phần"],
          ["UNKNOWN", "Chưa rõ"],
        ] as const
      ).map(([group, title]) => {
        const content = rows.filter((row) => row.group === group);
        return (
          <section className="search-v2__group" key={group} aria-label={title}>
            <h3>
              {title}{" "}
              <span className="muted nums">({content.length} đã tải)</span>
            </h3>
            <ul className="search-v2__results" aria-describedby={describedBy}>
              {content.map((row) => (
                <li key={row.id}>
                  <div className="btn-row">
                    <Link to={`/candidates/${row.id}`}>
                      {row.fullName ?? `Ứng viên #${row.id}`}
                    </Link>
                    {row.aiSuggested && <Badge>AI đề xuất</Badge>}
                    <span className="muted nums">
                      Điểm: {displayScore(row.score).toLocaleString("vi-VN")}
                    </span>
                  </div>
                  <p>
                    Vị trí tốt nhất:{" "}
                    {row.bestExperience ? (
                      <>
                        {row.bestExperience.titleName ??
                          row.bestExperience.titleRaw ??
                          "Chưa rõ chức danh"}
                        {" @ "}
                        {row.bestExperience.companyName ??
                          row.bestExperience.companyRaw ??
                          "Chưa rõ công ty"}
                        {row.bestExperience.parentCompanyName &&
                          ` (${row.bestExperience.parentCompanyName})`}
                        {" · "}
                        {date(row.bestExperience.startDate)} –{" "}
                        {date(row.bestExperience.endDate)}
                      </>
                    ) : (
                      "Chưa có thông tin"
                    )}
                  </p>
                  {row.province && (row.province.name ?? row.province.code) && (
                    <p>
                      <span className="muted">Tỉnh/TP: </span>
                      {row.province.name ?? row.province.code}
                      {" · "}
                      <span className="muted">
                        {provinceSource[row.province.source]}
                      </span>
                    </p>
                  )}
                  {(row.viaReference ||
                    row.matches.some((m) => m.kind === "REFERENCE")) && (
                    <p>
                      <Badge>Khớp qua người tham chiếu</Badge>
                      {row.matches
                        .filter((m) => m.kind === "REFERENCE")
                        .map((m) => ` ${String(m.value)}`)
                        .join(",")}
                    </p>
                  )}
                  {row.matches.filter(isAbout).map((match, index) => (
                    <p key={index} className="search-v2__snippet">
                      <span className="muted">
                        {match.kind === "SUMMARY" ? "Tóm tắt" : "Mục tiêu"}
                        :{" "}
                      </span>
                      <Snippet text={String(match.value)} keywords={keywords} />
                    </p>
                  ))}
                  {(!!row.matchedKinds.length || !!row.missingKinds.length) && (
                    <p className="search-v2__partial">
                      Khớp:{" "}
                      {row.matchedKinds
                        .map((kind) => criteria[kind])
                        .join(", ") || "—"}
                      {" · "}
                      Thiếu:{" "}
                      {row.missingKinds
                        .map((kind) => criteria[kind])
                        .join(", ") || "—"}
                    </p>
                  )}
                  <ul className="search-v2__reasons">
                    {row.matches
                      .filter((m) => !isAbout(m))
                      .map((match, index) => (
                        <li key={index}>
                          <Badge>{matchReason(match)}</Badge>{" "}
                          {(match.evidence.experienceId ||
                            match.evidence.documentId) &&
                            match.kind !== "REFERENCE" && (
                              <Button size="sm" variant="ghost" asChild>
                                <Link
                                  to={`/candidates/${row.id}`}
                                  state={{ searchEvidence: match.evidence }}
                                >
                                  Xem trích đoạn
                                  <span className="sr-only">
                                    {" "}
                                    · {criteria[match.criterion]}
                                  </span>
                                </Link>
                              </Button>
                            )}
                        </li>
                      ))}
                  </ul>
                  {!!row.unknown.length && (
                    <p className="muted">
                      Thiếu: {row.unknown.map((key) => missing[key]).join(", ")}
                    </p>
                  )}
                </li>
              ))}
            </ul>
          </section>
        );
      })}
    </div>
  );
}
