import { Empty } from "../../shared/ui";
import { AddItem } from "./extended-edit";
import { amount, Block, join, List, text, type Source } from "./profile-parts";
import type { ExtendedItem, Profile } from "./schema";

const salaryKinds = { current: "Hiện tại", expected: "Mong muốn" } as const;
const periods: Record<string, string> = {
  MONTH: "tháng",
  YEAR: "năm",
  HOUR: "giờ",
};
const taxes: Record<string, string> = { GROSS: "Gross", NET: "Net" };
const money = (value: number) => value.toLocaleString("vi-VN");

function SalaryValue({ item }: { item: ExtendedItem }) {
  const min = amount(item, "minAmount");
  const max = amount(item, "maxAmount");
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
              item.negotiable === true ? "Thương lượng" : undefined,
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
                  <List
                    items={[item]}
                    section="salaries"
                    fixed={{ kind: kind.toUpperCase() }}
                    {...source}
                  >
                    {(row) => <SalaryValue item={row} />}
                  </List>
                ) : (
                  <>
                    <Empty inline>Chưa có</Empty>
                    <AddItem
                      section="salaries"
                      edit={source.edit}
                      fixed={{ kind: kind.toUpperCase() }}
                    />
                  </>
                )}
              </div>
            </div>
          );
        })}
      </div>
    </Block>
  );
}
