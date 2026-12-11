import { Badge } from "../../shared/ui";
import { AddItem } from "./extended-edit";
import { Block, join, List, text, type Source } from "./profile-parts";
import type { ExtendedItem, Profile } from "./schema";

const achievementKinds: Record<string, string> = {
  ACHIEVEMENT: "Thành tích",
  TRAINING: "Đào tạo",
};

export function SkillsBlock({
  items,
  ...source
}: Source & { items: readonly ExtendedItem[] }) {
  return (
    <Block id="skills" title="Skills">
      <List items={items} section="skills" {...source}>
        {(item) => <strong>{text(item, "nameRaw")}</strong>}
      </List>
      <AddItem section="skills" edit={source.edit} />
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
      <List items={own} section="products" fixed={{ experienceId }} {...source}>
        {(item) => {
          const domain =
            text(item, "domainCode") === "OTHER" &&
            text(item, "domainOtherLabel")
              ? `Khác: ${text(item, "domainOtherLabel")}`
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
      <AddItem section="products" edit={source.edit} fixed={{ experienceId }} />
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
      <List items={extended.educations} section="educations" {...source}>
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
      <AddItem section="educations" edit={source.edit} />
      <h3>Chứng chỉ</h3>
      <List items={extended.certificates} section="certificates" {...source}>
        {(item) =>
          join([
            text(item, "nameRaw"),
            text(item, "issuerRaw"),
            text(item, "year"),
          ])
        }
      </List>
      <AddItem section="certificates" edit={source.edit} />
      <h3>Ngoại ngữ</h3>
      <List items={extended.languages} section="languages" {...source}>
        {(item) =>
          join([text(item, "languageRaw"), text(item, "levelRaw")], " — ")
        }
      </List>
      <AddItem section="languages" edit={source.edit} />
    </Block>
  );
}

export function AchievementsBlock({
  items,
  ...source
}: Source & { items: readonly ExtendedItem[] }) {
  return (
    <Block id="achievements" title="Achievements & Training">
      <List items={items} section="achievements" {...source}>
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
      <AddItem section="achievements" edit={source.edit} />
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
      <List items={items} section="references" {...source}>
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
      <AddItem section="references" edit={source.edit} />
    </Block>
  );
}
