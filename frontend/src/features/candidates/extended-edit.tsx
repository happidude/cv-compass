import { useState } from "react";
import { Check, Pencil, Plus, Trash2 } from "lucide-react";
import { Badge, Button } from "../../shared/ui";
export { editErrorMessage } from "./edit-error";
import { ExtendedForm } from "./extended-form";
import { sectionMeta, type SectionKey } from "./extended-specs";
import type { ExtendedItem } from "./schema";

type Act = (
  path: string,
  method: string,
  data: Record<string, unknown>,
) => Promise<void>;
type Run = (
  path: string,
  method: string,
  data: Record<string, unknown>,
) => void;

/** Write access of the profile blocks; every call is one versioned POST. */
export type ExtendedEditApi = {
  busy: (section: SectionKey, itemId: string) => boolean;
  save: (
    section: SectionKey,
    itemId: string | null,
    data: Record<string, unknown>,
  ) => Promise<void>;
  confirm: (section: SectionKey, itemId: string) => void;
  remove: (section: SectionKey, itemId: string) => void;
};

export function makeExtendedEdit(
  act: Act,
  run: Run,
  isBusy: (path: string, id?: string | number | null) => boolean,
): ExtendedEditApi {
  const path = (section: SectionKey) => `/extended/${section}`;
  return {
    busy: (section, itemId) => isBusy(path(section), itemId),
    save: (section, itemId, data) =>
      act(path(section), "POST", {
        operation: "SAVE",
        ...(itemId === null ? {} : { itemId: Number(itemId) }),
        data,
      }),
    confirm: (section, itemId) =>
      run(path(section), "POST", {
        operation: "CONFIRM",
        itemId: Number(itemId),
      }),
    remove: (section, itemId) =>
      run(path(section), "POST", {
        operation: "DELETE",
        itemId: Number(itemId),
      }),
  };
}

/** Confirm / edit / delete of one item plus its inline edit form. */
export function ItemActions({
  section,
  item,
  edit,
  fixed,
}: {
  section: SectionKey;
  item: ExtendedItem;
  edit: ExtendedEditApi;
  fixed?: Record<string, unknown>;
}) {
  const [open, setOpen] = useState(false);
  const { noun, fields, validate } = sectionMeta[section];
  return (
    <>
      <div className="item-actions">
        {item.autoApproved === true && (
          <Badge tone="good" title="Mục nhập từ hệ thống được tự động duyệt">
            Tự động duyệt
          </Badge>
        )}
        {item.state === "UNVERIFIED" && item.autoApproved !== true && (
          <Button
            size="sm"
            disabled={edit.busy(section, item.id)}
            aria-label={`Xác nhận ${noun}`}
            onClick={() => edit.confirm(section, item.id)}
          >
            <Check size={14} aria-hidden="true" />
            Xác nhận
          </Button>
        )}
        <Button
          size="sm"
          variant="secondary"
          disabled={edit.busy(section, item.id)}
          aria-label={`Sửa ${noun}`}
          onClick={() => setOpen(true)}
        >
          <Pencil size={14} aria-hidden="true" />
          Sửa
        </Button>
        <Button
          size="sm"
          variant="danger"
          disabled={edit.busy(section, item.id)}
          aria-label={`Xóa ${noun}`}
          onClick={() => {
            if (window.confirm(`Xóa ${noun}? Lịch sử và dấu xóa vẫn được giữ.`))
              edit.remove(section, item.id);
          }}
        >
          <Trash2 size={14} aria-hidden="true" />
          Xóa
        </Button>
      </div>
      {open && (
        <ExtendedForm
          title={`Sửa ${noun}`}
          fields={fields}
          initial={item}
          fixed={fixed}
          validate={validate}
          allNormalized={
            section === "salaries" &&
            (item.origin === "USER" || item.state === "EDITED")
          }
          onSave={async (data) => {
            await edit.save(section, item.id, data);
            setOpen(false);
          }}
          onCancel={() => setOpen(false)}
        />
      )}
    </>
  );
}

/** "Add" button that opens an empty form for a section. */
export function AddItem({
  section,
  edit,
  fixed,
}: {
  section: SectionKey;
  edit?: ExtendedEditApi;
  fixed?: Record<string, unknown>;
}) {
  const [open, setOpen] = useState(false);
  if (!edit) return null;
  const { noun, fields, validate } = sectionMeta[section];
  return (
    <div>
      <Button size="sm" variant="secondary" onClick={() => setOpen(true)}>
        <Plus size={14} aria-hidden="true" />
        Thêm {noun}
      </Button>
      {open && (
        <ExtendedForm
          title={`Thêm ${noun}`}
          fields={fields}
          fixed={fixed}
          validate={validate}
          onSave={async (data) => {
            await edit.save(section, null, data);
            setOpen(false);
          }}
          onCancel={() => setOpen(false)}
        />
      )}
    </div>
  );
}
