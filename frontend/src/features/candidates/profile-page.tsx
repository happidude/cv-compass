import { useEffect, useRef, useState } from "react";
import { useLocation, useParams } from "react-router-dom";
import { useQueryClient } from "@tanstack/react-query";
import { Check, Pencil, Plus, Trash2 } from "lucide-react";
import { RequestError } from "../../shared/http";
import { change } from "../../shared/session";
import { validRouteId } from "../../shared/schema";
import {
  Badge,
  Button,
  Empty,
  ErrorNotice,
  Loading,
  PageHeader,
  RouteLine,
} from "../../shared/ui";
import { ActionMenu } from "./action-menu";
import { editErrorMessage, makeExtendedEdit } from "./extended-edit";
import { ExperienceForm } from "./experience-form";
import { ExperienceSummaryNotice } from "./experience-summary";
import { ExperienceValues } from "./experience";
import { HistorySection } from "./history";
import { candidateTitle, firstFilename, stateLabel, stateTone } from "./labels";
import { mappingEngineLabel } from "./mapping-engine";
import { PersonalFields, PersonalForm } from "./personal-info";
import { BasicExtras } from "./basic-links";
import {
  AchievementsBlock,
  EducationBlock,
  ExperienceProducts,
  ReferencesBlock,
  SkillsBlock,
} from "./profile-blocks";
import { SalaryBlock } from "./salary-block";
import { ProposalsSection } from "./proposals";
import { useHistory, useProfile, useProposals } from "./queries";
import { profileRoute } from "./route";
import { profileSchema } from "./schema";
import { SourcePane } from "./source-pane";
import { SplitHandle, useSourceRatio } from "./split-handle";
import type { SearchV2Row } from "./search-v2-schema";

export function CandidatePage() {
  const { id = "" } = useParams();
  const location = useLocation();
  return validRouteId(id) ? (
    <CandidateContent
      key={location.state?.searchEvidence ? `${id}:${location.key}` : id}
      id={id}
    />
  ) : (
    <Empty>ID ứng viên không hợp lệ.</Empty>
  );
}

function AutoApproved() {
  return (
    <Badge tone="good" title="Mục nhập từ hệ thống được tự động duyệt">
      Tự động duyệt
    </Badge>
  );
}

/** Review state chip; the exact text "<state> · Nguồn <origin>" is stable. */
function ReviewState({ state, origin }: { state: string; origin: string }) {
  return (
    <Badge tone={stateTone(state)} mark>
      {stateLabel(state)} · Nguồn {origin}
    </Badge>
  );
}

const itemKeyOf = (data: Record<string, unknown>) =>
  (data.experienceId ?? data.itemId ?? "") as string | number;
/** Lock key: path, item id and operation; exported shape matches isBusy prefixes. */
const actionKey = (path: string, data: Record<string, unknown>) =>
  `${path}|${itemKeyOf(data)}|${String(data.operation ?? data.decision ?? "")}`;

/** Serial write queue plus synchronous in-flight keys (kept off render state). */
class WriteQueue {
  readonly inFlight = new Set<string>();
  /** Bumped on VERSION_CONFLICT; tasks queued under an older epoch are dropped. */
  epoch = 0;
  conflict: unknown;
  private tail: Promise<unknown> = Promise.resolve();
  enqueue(task: () => Promise<void>): Promise<void> {
    const result = this.tail.then(task, task);
    this.tail = result.catch(() => {});
    return result;
  }
}

function CandidateContent({ id }: { id: string }) {
  const location = useLocation();
  const searchEvidence: SearchV2Row["matches"][number]["evidence"] | undefined =
    location.state?.searchEvidence;
  const client = useQueryClient();
  const [document, setDocument] = useState<string>();
  const [page, setPage] = useState<number>();
  const [quote, setQuote] = useState<string>();
  const [basicEdit, setBasicEdit] = useState(false);
  const [editing, setEditing] = useState<string>();
  const [proposalEditing, setProposalEditing] = useState<string>();
  const [targets, setTargets] = useState<Record<string, string>>({});
  const [historyBefore, setHistoryBefore] = useState<string>();
  const [error, setError] = useState<unknown>();
  // Locks are per item and action, so one pending request never freezes other items.
  const [locked, setLocked] = useState<readonly string[]>([]);
  const hasLock = (
    keys: Iterable<string>,
    path: string,
    id?: string | number | null,
  ) => [...keys].some((key) => key.startsWith(`${path}|${id ?? ""}|`));
  const isBusy = (path: string, id?: string | number | null) =>
    hasLock(locked, path, id);
  const [sourcePct, setSourcePct, commitSourcePct] = useSourceRatio();
  const query = useProfile(id);
  const proposals = useProposals(id);
  const history = useHistory(id, historyBefore);
  const requestedExperience = query.data?.experiences.find(
    (exp) => exp.id === searchEvidence?.experienceId,
  );
  const requestedDocument =
    searchEvidence?.documentId ?? requestedExperience?.documentId;
  const requestedSpan =
    searchEvidence?.field === "TITLE"
      ? requestedExperience?.data.title.evidence?.[0]
      : searchEvidence?.field === "COMPANY"
        ? requestedExperience?.data.company.evidence?.[0]
        : requestedExperience?.data.evidence?.[0];
  const focusedEvidence = useRef(false);
  useEffect(() => {
    if (!requestedExperience || focusedEvidence.current) return;
    const target = window.document.getElementById(
      `experience-${requestedExperience.id}`,
    );
    if (!target) return;
    focusedEvidence.current = true;
    target.focus();
    target?.scrollIntoView?.({ block: "center" });
  }, [requestedExperience]);
  // Writes run one at a time; each reads the newest version from the cache so a
  // second request never carries the stale version of the first one.
  const [writes] = useState(() => new WriteQueue());
  const closeForm = (path: string, data: Record<string, unknown>) => {
    if (path === "/basic") setBasicEdit(false);
    else if (path === "/experiences") {
      const target = data.experienceId ?? "new";
      setEditing((open) => (open === target ? undefined : open));
    } else if (path.startsWith("/proposals/")) {
      const target = path.slice("/proposals/".length);
      setProposalEditing((open) => (open === target ? undefined : open));
    }
  };
  function act(
    path: string,
    method: string,
    data: Record<string, unknown>,
  ): Promise<void> {
    if (!query.data) return Promise.resolve();
    const epoch = writes.epoch;
    const key = actionKey(path, data);
    const prefix = `${path}|${itemKeyOf(data)}|`;
    if ([...writes.inFlight].some((k) => k.startsWith(prefix)))
      return Promise.resolve();
    writes.inFlight.add(key);
    setError(undefined);
    setLocked((keys) => [...keys, key]);
    const task = async () => {
      try {
        // An earlier write hit a version conflict: later queued writes would
        // only repeat it, so drop them and keep the first message.
        if (writes.epoch !== epoch) throw writes.conflict;
        const version =
          client.getQueryData<{ version: number }>(["candidate", id])
            ?.version ?? query.data.version;
        const result = await change(
          "/candidates/" + id + path,
          method,
          { ...data, version },
          profileSchema,
        );
        client.setQueryData(["candidate", id], result);
        await Promise.all([
          client.invalidateQueries({ queryKey: ["proposals", id] }),
          client.invalidateQueries({ queryKey: ["history", id] }),
          client.invalidateQueries({ queryKey: ["candidates"] }),
        ]);
        closeForm(path, data);
      } catch (error) {
        if (writes.epoch === epoch) {
          if (
            error instanceof RequestError &&
            error.code === "VERSION_CONFLICT"
          ) {
            writes.epoch += 1;
            writes.conflict = error;
          }
          setError(error);
        }
        throw error;
      } finally {
        writes.inFlight.delete(key);
        setLocked((keys) => keys.filter((k) => k !== key));
      }
    };
    return writes.enqueue(task);
  }
  const run = (path: string, method: string, data: Record<string, unknown>) => {
    void act(path, method, data).catch(() => {});
  };
  const selectEvidence = (
    doc: string,
    evidence: { page: number; text?: string },
  ) => {
    if (!query.data?.documents.some((source) => source.id === doc)) return;
    setDocument(doc);
    setPage(evidence.page);
    setQuote(evidence.text ?? "");
  };
  if (query.isPending) return <Loading rows={8} />;
  if (query.error)
    return (
      <ErrorNotice error={query.error} retry={() => void query.refetch()} />
    );
  const p = query.data;
  const engineLabel = mappingEngineLabel(p.extensions);
  const selected =
    p.documents.find((d) => d.id === (document ?? requestedDocument)) ??
    p.documents[0];
  const source = {
    documents: p.documents,
    onEvidence: selectEvidence,
    edit: makeExtendedEdit(act, run, isBusy),
  };
  const sourceSpan =
    selected?.id === requestedDocument ? requestedSpan : undefined;
  return (
    <div className="profile">
      <PageHeader
        title={candidateTitle(id, p.basic.fullName, firstFilename(p.documents))}
        description={engineLabel}
        meta={
          <>
            <span className="nums">Phiên bản {p.version}</span>
            <span>
              Xác minh theo từng phần; thông tin chưa xác minh vẫn xem được.
            </span>
          </>
        }
      />
      <section className="panel route-panel" aria-labelledby="review-route">
        <h2 id="review-route" className="sr-only">
          Tiến độ review
        </h2>
        <RouteLine
          labelledBy="review-route"
          stops={profileRoute(p, proposals.data)}
        />
      </section>
      {error !== undefined && (
        <div role="alert" className="notice notice--bad conflict">
          <p>
            {error instanceof RequestError && error.code === "VERSION_CONFLICT"
              ? "Xung đột phiên bản. Dữ liệu trên máy chủ đã thay đổi. Tải lại trước khi chỉnh tiếp."
              : editErrorMessage(error)}
          </p>
          <Button
            variant="secondary"
            size="sm"
            onClick={() => {
              setEditing(undefined);
              setBasicEdit(false);
              setProposalEditing(undefined);
              setError(undefined);
              void query.refetch();
              void proposals.refetch();
              void history.refetch();
            }}
          >
            Tải lại phiên bản mới
          </Button>
        </div>
      )}
      <div
        className="candidate-split"
        style={{ "--source-pct": `${sourcePct}%` } as React.CSSProperties}
      >
        <div className="profile__main">
          <nav className="section-nav" aria-label="Các phần của hồ sơ">
            <a href="#basic">Thông tin cơ bản</a>
            <a href="#skills">Skills</a>
            <a href="#experience">
              Kinh nghiệm <span className="nums">{p.experiences.length}</span>
            </a>
            <a href="#education">Giáo dục</a>
            <a href="#achievements">Achievements & Training</a>
            <a href="#references">References</a>
            <a href="#salary">Lương</a>
            <a href="#proposals">
              Đề xuất{" "}
              {proposals.data && (
                <span className="nums">{proposals.data.length}</span>
              )}
            </a>
            <a href="#history">Lịch sử</a>
          </nav>
          <section
            className="profile-section"
            id="basic"
            aria-labelledby="basic-title"
          >
            <header className="profile-section__header">
              <div>
                <h2 id="basic-title">Thông tin cơ bản</h2>
                <div className="state-line">
                  {p.basicAutoApproved === true ? (
                    <AutoApproved />
                  ) : (
                    <ReviewState state={p.basicState} origin={p.basicOrigin} />
                  )}
                </div>
              </div>
              <div className="item-actions">
                <Button variant="secondary" onClick={() => setBasicEdit(true)}>
                  <Pencil size={14} aria-hidden="true" />
                  Sửa thông tin cơ bản
                </Button>
                {p.basicAutoApproved !== true && (
                  <Button
                    disabled={isBusy("/basic")}
                    onClick={() => run("/basic", "PUT", { confirm: true })}
                  >
                    <Check size={14} aria-hidden="true" />
                    Xác nhận thông tin cơ bản
                  </Button>
                )}
              </div>
            </header>
            <div className="profile-section__body">
              {basicEdit && (
                <PersonalForm
                  key={p.version}
                  initial={p.basic}
                  referencesOnRequest={p.template.referencesOnRequest}
                  onSave={(data) =>
                    act("/basic", "PUT", { data, confirm: false })
                  }
                  onCancel={() => setBasicEdit(false)}
                />
              )}
              <PersonalFields
                basic={p.basic}
                metadata={p.extensions.personalInfo}
                documents={p.documents}
                onEvidence={selectEvidence}
              />
              <BasicExtras
                basic={p.basic}
                metadata={p.extensions.personalInfo}
                links={p.template.links}
                {...source}
              />
            </div>
          </section>
          <SkillsBlock items={p.extended.skills} {...source} />
          <section
            className="profile-section"
            id="experience"
            aria-labelledby="experience-title"
          >
            <header className="profile-section__header">
              <h2 id="experience-title">Kinh nghiệm</h2>
              <Button variant="secondary" onClick={() => setEditing("new")}>
                <Plus size={14} aria-hidden="true" />
                Thêm kinh nghiệm
              </Button>
            </header>
            <div className="profile-section__body">
              {p.experienceSummary && (
                <ExperienceSummaryNotice
                  summary={p.experienceSummary}
                  experiences={p.experiences}
                />
              )}
              {editing === "new" && (
                <ExperienceForm
                  supportsExperienceTotal={p.experienceSummary !== undefined}
                  onSave={(data) =>
                    act("/experiences", "POST", { data, operation: "SAVE" })
                  }
                  onCancel={() => setEditing(undefined)}
                />
              )}
              {p.experiences.length === 0 && (
                <Empty inline>Chưa có kinh nghiệm hiện hành.</Empty>
              )}
              {p.experiences.map((exp) => (
                <article
                  className="xp-card"
                  key={exp.id}
                  id={`experience-${exp.id}`}
                  tabIndex={-1}
                >
                  <div className="xp-card__state state-line">
                    {exp.autoApproved === true ? (
                      <AutoApproved />
                    ) : (
                      <ReviewState state={exp.state} origin={exp.origin} />
                    )}
                  </div>
                  <ExperienceValues
                    data={exp.data}
                    documentId={exp.documentId}
                    onEvidence={selectEvidence}
                  />
                  <ExperienceProducts
                    items={p.extended.products}
                    experienceId={exp.id}
                    {...source}
                  />
                  <div className="item-actions">
                    {exp.autoApproved !== true && (
                      <Button
                        size="sm"
                        disabled={isBusy("/experiences", exp.id)}
                        onClick={() =>
                          run("/experiences", "POST", {
                            experienceId: exp.id,
                            operation: "CONFIRM",
                          })
                        }
                      >
                        <Check size={14} aria-hidden="true" />
                        Xác nhận kinh nghiệm
                      </Button>
                    )}
                    <ActionMenu
                      label="Thao tác kinh nghiệm"
                      items={[
                        {
                          label: "Sửa kinh nghiệm",
                          icon: <Pencil size={14} aria-hidden="true" />,
                          onSelect: () => setEditing(exp.id),
                        },
                        {
                          label: "Xóa kinh nghiệm",
                          icon: <Trash2 size={14} aria-hidden="true" />,
                          danger: true,
                          disabled: isBusy("/experiences", exp.id),
                          onSelect: () => {
                            if (
                              window.confirm(
                                "Xóa kinh nghiệm? Lịch sử và dấu xóa vẫn được giữ.",
                              )
                            )
                              run("/experiences", "POST", {
                                experienceId: exp.id,
                                operation: "DELETE",
                              });
                          },
                        },
                      ]}
                    />
                  </div>
                  {editing === exp.id && (
                    <ExperienceForm
                      initial={exp.data}
                      supportsExperienceTotal={
                        p.experienceSummary !== undefined
                      }
                      onSave={(data) =>
                        act("/experiences", "POST", {
                          experienceId: exp.id,
                          data,
                          operation: "SAVE",
                        })
                      }
                      onCancel={() => setEditing(undefined)}
                    />
                  )}
                </article>
              ))}
            </div>
          </section>
          <EducationBlock extended={p.extended} {...source} />
          <AchievementsBlock items={p.template.achievements} {...source} />
          <ReferencesBlock
            items={p.template.references}
            onRequest={p.template.referencesOnRequest}
            {...source}
          />
          <SalaryBlock salaries={p.template.salaries} {...source} />
          <ProposalsSection
            profile={p}
            proposals={proposals}
            isBusy={isBusy}
            targets={targets}
            editing={proposalEditing}
            onTarget={(proposalId, target) =>
              setTargets({ ...targets, [proposalId]: target })
            }
            onEdit={setProposalEditing}
            onEvidence={selectEvidence}
            act={act}
            run={run}
          />
          <HistorySection
            history={history}
            before={historyBefore}
            onBefore={setHistoryBefore}
          />
        </div>
        <SplitHandle
          pct={sourcePct}
          onChange={setSourcePct}
          onCommit={commitSourcePct}
        />
        <SourcePane
          documents={p.documents}
          selectedId={selected?.id}
          page={page ?? sourceSpan?.page ?? 1}
          quote={quote ?? sourceSpan?.text ?? ""}
          saving={isBusy("/documents")}
          onSelect={(documentId) => {
            setDocument(documentId);
            setPage(1);
            setQuote("");
          }}
          onPage={(next) => {
            setPage(next);
            setQuote("");
          }}
          onLink={(documentId) => run("/documents", "POST", { documentId })}
        />
      </div>
    </div>
  );
}
