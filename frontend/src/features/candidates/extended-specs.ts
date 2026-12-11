import type { ExtendedItem } from "./schema";

/** URL section names accepted by POST /candidates/{id}/extended/{section}. */
export type SectionKey =
  | "products"
  | "skills"
  | "educations"
  | "languages"
  | "certificates"
  | "references"
  | "achievements"
  | "salaries"
  | "links";

export type Field = {
  key: string;
  label: string;
  type: "text" | "textarea" | "year" | "number" | "period" | "select" | "bool";
  required?: boolean;
  options?: readonly (readonly [string, string])[];
  /** Normalized salary values are sent only when HR touched them. */
  normalized?: boolean;
  maxLength?: number;
  upper?: boolean;
  hint?: string;
  read: (item: ExtendedItem) => string | boolean;
};

const str = (item: ExtendedItem, key: string) => {
  const value = item[key];
  return typeof value === "string"
    ? value
    : typeof value === "number"
      ? String(value)
      : "";
};
const plain = (
  key: string,
  label: string,
  read: string = key,
  extra: Partial<Field> = {},
): Field => ({
  key,
  label,
  type: "text",
  maxLength: 500,
  read: (item) => str(item, read),
  ...extra,
});
const year = (): Field => ({
  key: "year",
  label: "Năm",
  type: "year",
  read: (item) => str(item, "year"),
});
/** Stored as a date plus precision; the API takes YYYY or YYYY-MM. */
const period = (key: "start" | "end", label: string): Field => ({
  key,
  label,
  type: "period",
  hint: "YYYY hoặc YYYY-MM",
  read: (item) => {
    const date = str(item, key + "Date");
    const m = /^(\d{4})-(\d{2})/.exec(date);
    if (!m) return "";
    return str(item, key + "Precision") === "YEAR" ? m[1] : `${m[1]}-${m[2]}`;
  },
});
const normalizedNumber = (key: string, label: string): Field => ({
  key,
  label,
  type: "number",
  normalized: true,
  read: (item) => str(item, key),
});

export const sectionMeta: Record<
  SectionKey,
  {
    noun: string;
    fields: Field[];
    /** Client-side check that mirrors a backend rule; returns a message when it fails. */
    validate?: (data: Record<string, unknown>) => string | undefined;
  }
> = {
  products: {
    noun: "sản phẩm",
    fields: [
      plain("name", "Tên sản phẩm", "nameRaw", { required: true }),
      plain("client", "Khách hàng", "clientRaw"),
      plain("domainCode", "Mã domain", "domainCode", { maxLength: 100 }),
      plain("domainOtherLabel", "Nhãn domain khác", "domainOtherLabel", {
        maxLength: 100,
      }),
    ],
  },
  skills: {
    noun: "kỹ năng",
    fields: [plain("name", "Tên kỹ năng", "nameRaw", { required: true })],
  },
  educations: {
    noun: "học vấn",
    validate: (data) =>
      data.school || data.degree
        ? undefined
        : "Nhập ít nhất trường hoặc bằng cấp.",
    fields: [
      plain("school", "Trường", "schoolRaw"),
      plain("degree", "Bằng cấp", "degreeRaw"),
      plain("major", "Chuyên ngành", "majorRaw"),
      period("start", "Bắt đầu"),
      period("end", "Kết thúc"),
    ],
  },
  languages: {
    noun: "ngoại ngữ",
    fields: [
      plain("language", "Ngôn ngữ", "languageRaw", { required: true }),
      plain("level", "Trình độ", "levelRaw"),
    ],
  },
  certificates: {
    noun: "chứng chỉ",
    fields: [
      plain("name", "Tên chứng chỉ", "nameRaw", { required: true }),
      plain("issuer", "Đơn vị cấp", "issuerRaw"),
      year(),
    ],
  },
  references: {
    noun: "người tham chiếu",
    fields: [
      plain("name", "Họ tên", "nameRaw"),
      plain("title", "Chức danh", "titleRaw"),
      plain("company", "Công ty", "companyRaw"),
      plain("relation", "Quan hệ", "relationRaw"),
      plain("email", "Email", "email", { maxLength: 255 }),
      plain("phone", "Điện thoại", "phone", { maxLength: 50 }),
    ],
  },
  achievements: {
    noun: "thành tích",
    fields: [
      {
        key: "kind",
        label: "Loại",
        type: "select",
        required: true,
        options: [
          ["ACHIEVEMENT", "Thành tích"],
          ["TRAINING", "Đào tạo"],
        ],
        read: (item) => str(item, "kind"),
      },
      plain("name", "Tên", "nameRaw", { required: true }),
      plain("organization", "Tổ chức", "organizationRaw"),
      year(),
    ],
  },
  salaries: {
    noun: "lương",
    fields: [
      plain("raw", "Nguyên văn", "raw", { required: true }),
      normalizedNumber("minAmount", "Tối thiểu"),
      normalizedNumber("maxAmount", "Tối đa"),
      {
        key: "currency",
        label: "Tiền tệ",
        type: "text",
        normalized: true,
        maxLength: 3,
        upper: true,
        hint: "Mã 3 chữ in hoa, ví dụ VND",
        read: (item) => str(item, "currency"),
      },
      {
        key: "period",
        label: "Chu kỳ",
        type: "select",
        normalized: true,
        options: [
          ["MONTH", "Tháng"],
          ["YEAR", "Năm"],
          ["HOUR", "Giờ"],
        ],
        read: (item) => str(item, "period"),
      },
      {
        key: "taxBasis",
        label: "Gross/Net",
        type: "select",
        normalized: true,
        options: [
          ["GROSS", "Gross"],
          ["NET", "Net"],
        ],
        read: (item) => str(item, "taxBasis"),
      },
      {
        key: "negotiable",
        label: "Thương lượng",
        type: "bool",
        normalized: true,
        read: (item) => item.negotiable === true,
      },
    ],
  },
  links: {
    noun: "liên kết",
    fields: [
      plain("url", "Địa chỉ liên kết", "urlRaw", {
        required: true,
        maxLength: 2100,
      }),
    ],
  },
};
