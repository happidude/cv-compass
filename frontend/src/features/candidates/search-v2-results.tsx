import { Link } from "react-router-dom";
import { Badge, Button } from "../../shared/ui";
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
  DIRECT: "trực tiếp",
  GROUP: "qua tập đoàn mẹ",
  FUZZY: "gần đúng",
  INDUSTRY: "qua ngành công ty",
};
const missing = {
  PRODUCT: "sản phẩm",
  DOMAIN: "lĩnh vực",
  PROVINCE: "tỉnh",
  BIRTH_YEAR: "năm sinh",
  GENDER: "giới tính",
  LANGUAGES: "ngôn ngữ",
};
export function matchReason(match: SearchV2Row["matches"][number]) {
  return `${criteria[match.criterion]}: ${kinds[match.kind]}${match.kind === "FUZZY" ? ` ${match.score.toLocaleString("vi-VN", { maximumFractionDigits: 2 })}` : ""}`;
}
function date(value: string | null) {
  return value ? `${value.slice(5, 7)}/${value.slice(0, 4)}` : "Chưa rõ";
}
export function SearchV2Results({
  rows,
  describedBy,
}: {
  rows: SearchV2Row[];
  describedBy?: string;
}) {
  return (
    <div aria-describedby={describedBy}>
      {(
        [
          ["EXACT", "Khớp đúng"],
          ["EQUIVALENT", "Tương đương"],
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
                      Điểm: {row.score.toLocaleString("vi-VN")}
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
                  {row.province && (
                    <p>
                      {row.province.name}
                      {row.province.source === "CURRENT_ADDRESS"
                        ? " (địa chỉ hiện tại)"
                        : " (chưa rõ nguồn)"}
                    </p>
                  )}
                  <ul className="search-v2__reasons">
                    {row.matches.map((match, index) => (
                      <li key={index}>
                        {matchReason(match)}{" "}
                        {(match.evidence.experienceId ||
                          match.evidence.documentId) && (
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
