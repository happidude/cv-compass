ALTER TABLE "SEARCH"."CANDIDATE_INDEX" ADD "ABOUT_FOLDED" text;
CREATE INDEX "IX_CANDIDATE_INDEX_ABOUT_TRGM" ON "SEARCH"."CANDIDATE_INDEX" USING gin ("ABOUT_FOLDED" public.gin_trgm_ops);
COMMENT ON COLUMN "SEARCH"."CANDIDATE_INDEX"."ABOUT_FOLDED" IS 'Giới thiệu và mục tiêu nghề nghiệp đã bỏ dấu để tìm theo chữ tự do; để trống khi cả hai đều rỗng.';
