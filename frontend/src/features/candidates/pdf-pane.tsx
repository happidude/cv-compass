import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { apiUrl, probePdf } from "../../shared/session";
import { Download, ExternalLink, Minus, Plus } from "lucide-react";
import { errorMessage } from "../../shared/http";
import { Button } from "../../shared/ui";
import { PdfCanvas } from "./pdf-canvas";
export function PdfPane({
  documentId,
  page,
  onPage,
  quote,
}: {
  documentId: string;
  page: number;
  quote?: string;
  onPage: (page: number) => void;
}) {
  const [zoom, setZoom] = useState(1);
  const status = useQuery({
    queryKey: ["pdf", documentId],
    queryFn: ({ signal }) => probePdf(documentId, signal).then(() => true),
    retry: false,
  });
  return (
    <section className="pdf-pane" aria-label="PDF nguồn">
      <div className="pdf-pane__head">
        <h2>PDF nguồn — trang {page}</h2>
        {!status.isPending && !status.error && (
          <div className="btn-row">
            <a
              className="btn btn--ghost btn--sm"
              href={
                apiUrl(`/documents/${documentId}/content`) + `#page=${page}`
              }
              target="_blank"
              rel="noreferrer"
            >
              <ExternalLink size={14} aria-hidden="true" />
              Mở PDF ở tab riêng
            </a>
            <a
              className="btn btn--ghost btn--sm"
              href={apiUrl(`/documents/${documentId}/content?download=true`)}
            >
              <Download size={14} aria-hidden="true" />
              Tải PDF gốc
            </a>
          </div>
        )}
      </div>
      {!status.isPending && !status.error && (
        <div
          className="btn-row pdf-zoom"
          role="group"
          aria-label="Thu phóng PDF"
        >
          <Button
            variant="secondary"
            size="sm"
            aria-label="Thu nhỏ PDF"
            disabled={zoom <= 0.5}
            onClick={() => setZoom((z) => Math.max(0.5, z - 0.25))}
          >
            <Minus size={14} aria-hidden="true" />
          </Button>
          <Button
            variant="secondary"
            size="sm"
            aria-pressed={zoom === 1}
            onClick={() => setZoom(1)}
          >
            Vừa chiều rộng
          </Button>
          <Button
            variant="secondary"
            size="sm"
            aria-label="Phóng to PDF"
            disabled={zoom >= 3}
            onClick={() => setZoom((z) => Math.min(3, z + 0.25))}
          >
            <Plus size={14} aria-hidden="true" />
          </Button>
          <span className="nums muted">{Math.round(zoom * 100)}%</span>
        </div>
      )}
      {quote && (
        <blockquote className="quote" aria-label="Quote evidence">
          {quote}
        </blockquote>
      )}
      {status.isPending ? (
        <p role="status" className="muted">
          Đang tải PDF…
        </p>
      ) : status.error ? (
        <div role="alert" className="notice notice--bad">
          <p>{errorMessage(status.error)}</p>
          <Button
            variant="secondary"
            size="sm"
            onClick={() => void status.refetch()}
          >
            Thử tải PDF lại
          </Button>
        </div>
      ) : (
        <>
          <PdfCanvas
            key={documentId + "-" + page}
            documentId={documentId}
            page={page}
            zoom={zoom}
            onPage={onPage}
          />
          <p className="form-note">
            Evidence hiển thị quote; chưa có tọa độ để highlight.
          </p>
        </>
      )}
    </section>
  );
}
