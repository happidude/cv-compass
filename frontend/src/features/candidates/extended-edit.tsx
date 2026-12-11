import { useState } from "react";
import { Check, Pencil, Plus, Trash2 } from "lucide-react";
import { RequestError, errorMessage } from "../../shared/http";
import { Button } from "../../shared/ui";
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
  saving: boolean;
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
  saving: boolean,
): ExtendedEditApi {
  const path = (section: SectionKey) => `/extended/${section}`;
  return {
    saving,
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

/** Message for a failed write; the server body is never shown, only its code and field names. */
export function editErrorMessage(error: unknown) {
  if (error instanceof RequestError && error.kind === "http") {
    if (error.code === "DUPLICATE_VALUE")
      return "Giá trị này đã có trong hồ sơ (trùng). Không thêm hai lần.";
    if (error.code === "LINK_INVALID")
      return "Liên kết không hợp lệ. Chỉ nhận địa chỉ http hoặc https.";
    if (error.code === "VALIDATION_ERROR" || error.status === 400)
      return (
        "Dữ liệu chưa hợp lệ. Kiểm tra lại các ô đã nhập." +
        (error.fields.length ? ` Trường lỗi: ${error.fields.join(", ")}.` : "")
      );
    if (
      error.code === "ITEM_NOT_FOUND" ||
      error.code === "EXPERIENCE_NOT_FOUND"
    )
      return "Mục không còn tồn tại. Tải lại hồ sơ.";
  }
  return errorMessage(error);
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
  const { noun, fields } = sectionMeta[section];
  return (
    <>
      <div className="btn-row">
        {item.state === "UNVERIFIED" && (
          <Button
            size="sm"
            disabled={edit.saving}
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
          aria-label={`Sửa ${noun}`}
          onClick={() => setOpen(true)}
        >
          <Pencil size={14} aria-hidden="true" />
          Sửa
        </Button>
        <Button
          size="sm"
          variant="danger"
          disabled={edit.saving}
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
  const { noun, fields } = sectionMeta[section];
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
