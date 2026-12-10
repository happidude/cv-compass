CREATE TABLE "CATALOG"."PROVINCE_NAMES" (
    "NAME_FOLDED" varchar(80) NOT NULL,
    "NAME" varchar(80) NOT NULL,
    "STATUS" varchar(8) NOT NULL,
    "CURRENT_CODE" varchar(8),
    CONSTRAINT "PK_PROVINCE_NAMES" PRIMARY KEY ("NAME_FOLDED"),
    CONSTRAINT "CK_PROVINCE_NAMES_STATUS" CHECK ("STATUS" IN ('CURRENT','FORMER')),
    CONSTRAINT "FK_PROVINCE_NAMES_CURRENT_CODE" FOREIGN KEY ("CURRENT_CODE") REFERENCES "CATALOG"."PROVINCES" ("CODE")
);
CREATE INDEX "IX_PROVINCE_NAMES_CURRENT_CODE" ON "CATALOG"."PROVINCE_NAMES" ("CURRENT_CODE");

-- "Thừa Thiên Huế" is the former name of Huế (renamed, not merged): both resolve to key 'hue'.
INSERT INTO "CATALOG"."PROVINCE_NAMES" ("NAME_FOLDED", "NAME", "STATUS", "CURRENT_CODE") VALUES
    ('ha noi', 'Hà Nội', 'CURRENT', '01'),
    ('cao bang', 'Cao Bằng', 'CURRENT', '04'),
    ('tuyen quang', 'Tuyên Quang', 'CURRENT', '08'),
    ('ha giang', 'Hà Giang', 'FORMER', '08'),
    ('dien bien', 'Điện Biên', 'CURRENT', '11'),
    ('lai chau', 'Lai Châu', 'CURRENT', '12'),
    ('son la', 'Sơn La', 'CURRENT', '14'),
    ('lao cai', 'Lào Cai', 'CURRENT', '15'),
    ('yen bai', 'Yên Bái', 'FORMER', '15'),
    ('thai nguyen', 'Thái Nguyên', 'CURRENT', '19'),
    ('bac kan', 'Bắc Kạn', 'FORMER', '19'),
    ('lang son', 'Lạng Sơn', 'CURRENT', '20'),
    ('quang ninh', 'Quảng Ninh', 'CURRENT', '22'),
    ('bac ninh', 'Bắc Ninh', 'CURRENT', '24'),
    ('bac giang', 'Bắc Giang', 'FORMER', '24'),
    ('phu tho', 'Phú Thọ', 'CURRENT', '25'),
    ('vinh phuc', 'Vĩnh Phúc', 'FORMER', '25'),
    ('hoa binh', 'Hòa Bình', 'FORMER', '25'),
    ('hai phong', 'Hải Phòng', 'CURRENT', '31'),
    ('hai duong', 'Hải Dương', 'FORMER', '31'),
    ('hung yen', 'Hưng Yên', 'CURRENT', '33'),
    ('thai binh', 'Thái Bình', 'FORMER', '33'),
    ('ninh binh', 'Ninh Bình', 'CURRENT', '37'),
    ('ha nam', 'Hà Nam', 'FORMER', '37'),
    ('nam dinh', 'Nam Định', 'FORMER', '37'),
    ('thanh hoa', 'Thanh Hóa', 'CURRENT', '38'),
    ('nghe an', 'Nghệ An', 'CURRENT', '40'),
    ('ha tinh', 'Hà Tĩnh', 'CURRENT', '42'),
    ('quang tri', 'Quảng Trị', 'CURRENT', '44'),
    ('quang binh', 'Quảng Bình', 'FORMER', '44'),
    ('hue', 'Huế', 'CURRENT', '46'),
    ('da nang', 'Đà Nẵng', 'CURRENT', '48'),
    ('quang nam', 'Quảng Nam', 'FORMER', '48'),
    ('quang ngai', 'Quảng Ngãi', 'CURRENT', '51'),
    ('kon tum', 'Kon Tum', 'FORMER', '51'),
    ('gia lai', 'Gia Lai', 'CURRENT', '52'),
    ('binh dinh', 'Bình Định', 'FORMER', '52'),
    ('khanh hoa', 'Khánh Hòa', 'CURRENT', '56'),
    ('ninh thuan', 'Ninh Thuận', 'FORMER', '56'),
    ('dak lak', 'Đắk Lắk', 'CURRENT', '66'),
    ('phu yen', 'Phú Yên', 'FORMER', '66'),
    ('lam dong', 'Lâm Đồng', 'CURRENT', '68'),
    ('dak nong', 'Đắk Nông', 'FORMER', '68'),
    ('binh thuan', 'Bình Thuận', 'FORMER', '68'),
    ('dong nai', 'Đồng Nai', 'CURRENT', '75'),
    ('binh phuoc', 'Bình Phước', 'FORMER', '75'),
    ('ho chi minh', 'Hồ Chí Minh', 'CURRENT', '79'),
    ('ba ria - vung tau', 'Bà Rịa - Vũng Tàu', 'FORMER', '79'),
    ('binh duong', 'Bình Dương', 'FORMER', '79'),
    ('tay ninh', 'Tây Ninh', 'CURRENT', '80'),
    ('long an', 'Long An', 'FORMER', '80'),
    ('dong thap', 'Đồng Tháp', 'CURRENT', '82'),
    ('tien giang', 'Tiền Giang', 'FORMER', '82'),
    ('vinh long', 'Vĩnh Long', 'CURRENT', '86'),
    ('ben tre', 'Bến Tre', 'FORMER', '86'),
    ('tra vinh', 'Trà Vinh', 'FORMER', '86'),
    ('an giang', 'An Giang', 'CURRENT', '91'),
    ('kien giang', 'Kiên Giang', 'FORMER', '91'),
    ('can tho', 'Cần Thơ', 'CURRENT', '92'),
    ('soc trang', 'Sóc Trăng', 'FORMER', '92'),
    ('hau giang', 'Hậu Giang', 'FORMER', '92'),
    ('ca mau', 'Cà Mau', 'CURRENT', '96'),
    ('bac lieu', 'Bạc Liêu', 'FORMER', '96');

ALTER TABLE "SEARCH"."CANDIDATE_INDEX"
    ADD "LOCATION_PROVINCE_KEY" varchar(80),
    ADD "HOMETOWN_PROVINCE_KEY" varchar(80),
    ADD CONSTRAINT "FK_CANDIDATE_INDEX_LOCATION_PROVINCE_KEY" FOREIGN KEY ("LOCATION_PROVINCE_KEY") REFERENCES "CATALOG"."PROVINCE_NAMES" ("NAME_FOLDED"),
    ADD CONSTRAINT "FK_CANDIDATE_INDEX_HOMETOWN_PROVINCE_KEY" FOREIGN KEY ("HOMETOWN_PROVINCE_KEY") REFERENCES "CATALOG"."PROVINCE_NAMES" ("NAME_FOLDED");
CREATE INDEX "IX_CANDIDATE_INDEX_LOCATION_PROVINCE_KEY" ON "SEARCH"."CANDIDATE_INDEX" ("LOCATION_PROVINCE_KEY");
CREATE INDEX "IX_CANDIDATE_INDEX_HOMETOWN_PROVINCE_KEY" ON "SEARCH"."CANDIDATE_INDEX" ("HOMETOWN_PROVINCE_KEY");

COMMENT ON TABLE "CATALOG"."PROVINCE_NAMES" IS 'Tên tỉnh thành đúng như CV ghi (hiện hành và trước sáp nhập) dùng cho bộ lọc tìm kiếm.';
COMMENT ON COLUMN "CATALOG"."PROVINCE_NAMES"."NAME_FOLDED" IS 'Tên đã bỏ dấu, chữ thường; khóa lọc.';
COMMENT ON COLUMN "CATALOG"."PROVINCE_NAMES"."NAME" IS 'Tên hiển thị.';
COMMENT ON COLUMN "CATALOG"."PROVINCE_NAMES"."STATUS" IS 'CURRENT là tên trùng tỉnh hiện hành; FORMER là tỉnh cũ đã sáp nhập.';
COMMENT ON COLUMN "CATALOG"."PROVINCE_NAMES"."CURRENT_CODE" IS 'Tỉnh hiện hành tương ứng; để trống khi không xác định.';
COMMENT ON COLUMN "SEARCH"."CANDIDATE_INDEX"."LOCATION_PROVINCE_KEY" IS 'Khóa tên tỉnh của địa chỉ hiện tại; để trống khi chưa xác định.';
COMMENT ON COLUMN "SEARCH"."CANDIDATE_INDEX"."HOMETOWN_PROVINCE_KEY" IS 'Khóa tên tỉnh của quê quán; để trống khi chưa xác định.';
