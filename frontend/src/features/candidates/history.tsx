import { useState } from "react";
import { Button, Empty, ErrorNotice, Loading } from "../../shared/ui";
import type { UseQueryResult } from "@tanstack/react-query";
import type { z } from "zod";
import type { historySchema } from "./schema";
type History = z.infer<typeof historySchema>;
type Change = NonNullable<History[number]["changes"]>[number];

const LONG_VALUE = 120;
const time = (iso: string) => {
  const d = new Date(iso);
  return Number.isNaN(d.getTime())
    ? iso
    : d.toLocaleTimeString("vi-VN", { hour: "2-digit", minute: "2-digit" });
};
const dayKey = (iso: string) => {
  const d = new Date(iso);
  return Number.isNaN(d.getTime())
    ? iso
    : d.toLocaleDateString("vi-VN", {
        day: "2-digit",
        month: "2-digit",
        year: "numeric",
      });
};
const text = (value: unknown) =>
  value === null || value === undefined || value === ""
    ? "—"
    : typeof value === "string"
      ? value
      : JSON.stringify(value);

/** Long values are clipped until the reader asks for the rest. */
function Value({ value }: { value: unknown }) {
  const [open, setOpen] = useState(false);
  const full = text(value);
  if (full.length <= LONG_VALUE) return <>{full}</>;
  return (
    <>
      {open ? full : full.slice(0, LONG_VALUE) + "…"}{" "}
      <button
        type="button"
        className="link-button"
        aria-expanded={open}
        onClick={() => setOpen(!open)}
      >
        {open ? "Thu gọn" : "Xem thêm"}
      </button>
    </>
  );
}

function Changes({ changes }: { changes: Change[] }) {
  if (changes.length === 0)
    return <p className="muted">Không có chi tiết theo trường</p>;
  return (
    <div className="timeline__table-wrap">
      <table className="timeline__table">
        <thead>
          <tr>
            <th scope="col">Trường</th>
            <th scope="col">Trước</th>
            <th scope="col">Sau</th>
          </tr>
        </thead>
        <tbody>
          {changes.map((change, index) => (
            <tr key={index}>
              <th scope="row">{change.label ?? change.field ?? "—"}</th>
              <td>
                <Value value={change.before} />
              </td>
              <td>
                <Value value={change.after} />
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/** Version history grouped by day; each entry lists field-level changes. */
export function HistorySection({
  history,
  before,
  onBefore,
}: {
  history: UseQueryResult<History>;
  before?: string;
  onBefore: (before?: string) => void;
}) {
  const groups = new Map<string, History>();
  for (const item of history.data ?? []) {
    const key = dayKey(item.at);
    groups.set(key, [...(groups.get(key) ?? []), item]);
  }
  return (
    <section
      className="profile-section"
      id="history"
      aria-labelledby="history-title"
    >
      <header className="profile-section__header">
        <h2 id="history-title">Lịch sử thay đổi</h2>
      </header>
      <div className="profile-section__body">
        {history.isPending ? (
          <Loading label="Đang tải lịch sử…" rows={3} />
        ) : history.error ? (
          <ErrorNotice
            error={history.error}
            retry={() => void history.refetch()}
          />
        ) : (
          <>
            {history.data.length === 0 ? (
              <Empty inline>Chưa có lịch sử.</Empty>
            ) : (
              [...groups].map(([day, items]) => (
                <div key={day} className="timeline-day">
                  <h3 className="timeline-day__title">{day}</h3>
                  <ol className="timeline">
                    {items.map((item) => (
                      <li key={item.id} className="timeline__item">
                        <p className="timeline__line">
                          <span className="nums">{time(item.at)}</span>
                          <span>{item.actor}</span>
                          <strong>{item.actionLabel ?? item.action}</strong>
                          <span className="muted nums">v{item.version}</span>
                        </p>
                        <Changes changes={item.changes ?? []} />
                      </li>
                    ))}
                  </ol>
                </div>
              ))
            )}
            <div className="btn-row">
              <Button
                variant="secondary"
                size="sm"
                disabled={!before}
                onClick={() => onBefore(undefined)}
              >
                Lịch sử mới nhất
              </Button>
              <Button
                variant="secondary"
                size="sm"
                disabled={!history.data.length}
                onClick={() => onBefore(history.data.at(-1)?.id)}
              >
                Lịch sử cũ hơn
              </Button>
            </div>
          </>
        )}
      </div>
    </section>
  );
}
