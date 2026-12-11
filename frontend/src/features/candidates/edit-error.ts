import { RequestError, errorMessage } from "../../shared/http";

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
    if (error.code === "SECTION_NOT_FOUND")
      return "Phần dữ liệu này không tồn tại trên máy chủ. Tải lại trang.";
    if (
      error.code === "ITEM_NOT_FOUND" ||
      error.code === "EXPERIENCE_NOT_FOUND"
    )
      return "Mục không còn tồn tại. Tải lại hồ sơ.";
  }
  return errorMessage(error);
}
