import type { ReactNode } from "react";
import { Badge, Empty } from "../../shared/ui";
import { EvidenceButton } from "./evidence";
import { originLabel, stateLabel, stateTone } from "./labels";
import { ItemActions, type ExtendedEditApi } from "./extended-edit";
import type { SectionKey } from "./extended-specs";
import type { ExtendedItem } from "./schema";

/** What the source pane needs; annotation spans carry no offsets. */
export type SpanRef = {
  extractionId: string;
  page: number;
  start?: number;
  end?: number;
  text?: string;
};
export type Source = {
  documents: readonly { id: string }[];
  onEvidence: (doc: string, span: SpanRef) => void;
  /** Present when the profile is editable; blocks then show their actions. */
  edit?: ExtendedEditApi;
};

export const text = (item: ExtendedItem, key: string) => {
  const value = item[key];
  return typeof value === "string" && value.trim()
    ? value
    : typeof value === "number"
      ? String(value)
      : undefined;
};
export const amount = (item: ExtendedItem, key: string) => {
  const value = item[key];
  const n = typeof value === "string" ? Number(value) : value;
  return typeof n === "number" && Number.isFinite(n) ? n : undefined;
};
export const join = (parts: (string | undefined)[], separator = " · ") =>
  parts.filter(Boolean).join(separator);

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
  actions,
}: Pick<Source, "documents" | "onEvidence"> & {
  item: ExtendedItem;
  children: ReactNode;
  actions?: ReactNode;
}) {
  const doc = item.documentId;
  const canView = !!doc && documents.some((d) => d.id === doc);
  return (
    <li className="item-row">
      <div className="item-row__main">{children}</div>
      <div className="field-row__meta item-row__meta">
        {item.autoApproved === true ? (
          <Badge tone="good" title="Mục nhập từ hệ thống được tự động duyệt">
            Tự động duyệt
          </Badge>
        ) : (
          <Badge tone={stateTone(item.state)}>
            {stateLabel(item.state)} · Nguồn {originLabel(item.origin)}
          </Badge>
        )}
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
                  start: span.start,
                  end: span.end,
                  text: span.text ?? undefined,
                })
              }
            />
          ))}
      </div>
      {actions}
    </li>
  );
}

export function List({
  items,
  children,
  section,
  fixed,
  edit,
  ...source
}: Source & {
  items: readonly ExtendedItem[];
  children: (item: ExtendedItem) => ReactNode;
  /** With `edit`, every row gets confirm/edit/delete for this section. */
  section?: SectionKey;
  fixed?: Record<string, unknown>;
}) {
  if (items.length === 0) return <Empty inline>Chưa có</Empty>;
  return (
    <ul className="field-list item-list">
      {items.map((item) => (
        <Line
          key={item.id}
          item={item}
          {...source}
          actions={
            edit &&
            section && (
              <ItemActions
                section={section}
                item={item}
                edit={edit}
                fixed={fixed}
              />
            )
          }
        >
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
