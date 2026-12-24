// Pending procedures on the user's wards, as the server orders them: overdue first, then by priority and due time.
// Grouped so the eye lands on what needs doing now, with the due time in large type and how far off it is.
import { useMemo, useState } from "react";
import { Link } from "react-router";
import type { WorklistResponse } from "../../api/generated";
import { useWorklist } from "../../api/queries";
import { useMe } from "../../auth/session";
import { formatWhen, relativeTime } from "../../lib/format";
import { Button, EmptyState, PageHeader, Panel, Segmented } from "../../ui/components";
import { IconCheck, IconRefresh } from "../../ui/icons";
import { CountUp } from "../../ui/motion";
import { QueryState } from "../../ui/QueryState";
import { PriorityBadge } from "../shared";
import { CompleteDialog } from "./CompleteDialog";
import { ShiftTimeline } from "./ShiftTimeline";

type Group = { key: string; title: string; items: WorklistResponse[] };

export function groupWorklist(items: WorklistResponse[], now = new Date()): Group[] {
  const soon = now.getTime() + 2 * 60 * 60 * 1000;
  const groups: Group[] = [
    { key: "overdue", title: "Overdue", items: [] },
    { key: "soon", title: "Due in the next 2 hours", items: [] },
    { key: "later", title: "Later", items: [] },
  ];
  for (const item of items) {
    const due = new Date(item.dueAt).getTime();
    if (item.overdue) groups[0]!.items.push(item);
    else if (due <= soon) groups[1]!.items.push(item);
    else groups[2]!.items.push(item);
  }
  return groups.filter((g) => g.items.length > 0);
}

export function WorklistPage() {
  const me = useMe();
  const worklist = useWorklist();
  const [ward, setWard] = useState("all");
  const [completing, setCompleting] = useState<WorklistResponse | null>(null);

  const wardCodes = me.wards.map((w) => ({ value: w.code, label: w.name }));
  return (
    <div className="page">
      <PageHeader
        title="Worklist"
        description={
          me.wards.length
            ? `Pending procedures on ${me.wards.map((w) => w.name).join(" and ")}${me.role === "DOCTOR" ? " and for patients you attend" : ""}, most urgent first.`
            : "Pending procedures for patients you attend, most urgent first."
        }
        actions={
          <Button icon={<IconRefresh size={16} />} busy={worklist.isFetching} onClick={() => void worklist.refetch()}>
            Refresh
          </Button>
        }
      />
      {wardCodes.length > 1 && (
        <Segmented label="Ward" value={ward} options={[{ value: "all", label: "All my wards" }, ...wardCodes]} onChange={setWard} />
      )}
      <QueryState query={worklist} loadingLabel="Loading the worklist">
        {(items) => {
          const visible = items.filter((i) => ward === "all" || i.ward === ward);
          return (
            <>
              <ShiftSummary items={visible} />
              {visible.length > 0 && <ShiftTimeline items={visible} onComplete={setCompleting} />}
              <WorklistPanel items={visible} onComplete={setCompleting} />
            </>
          );
        }}
      </QueryState>
      {completing && <CompleteDialog item={completing} open onClose={() => setCompleting(null)} />}
    </div>
  );
}

/** Counts for the shift at a glance, from the same grouping the list uses. */
function ShiftSummary({ items }: { items: WorklistResponse[] }) {
  const groups = groupWorklist(items);
  const count = (key: string) => groups.find((g) => g.key === key)?.items.length ?? 0;
  const overdue = count("overdue");
  const stat = items.filter((i) => i.priority === "STAT").length;
  return (
    <ul className="shift-summary" aria-label="Summary">
      <li data-tone={overdue ? "danger" : undefined} data-zero={overdue === 0 || undefined}>
        <b><CountUp value={overdue} /></b>
        <span>Overdue</span>
      </li>
      <li data-zero={count("soon") === 0 || undefined}>
        <b><CountUp value={count("soon")} /></b>
        <span>Due in the next 2 hours</span>
      </li>
      <li data-zero={count("later") === 0 || undefined}>
        <b><CountUp value={count("later")} /></b>
        <span>Later</span>
      </li>
      <li data-tone={stat ? "danger" : undefined} data-zero={stat === 0 || undefined}>
        <b><CountUp value={stat} /></b>
        <span>STAT orders</span>
      </li>
    </ul>
  );
}

export function WorklistPanel({
  items,
  onComplete,
  limit,
  title = "Due procedures",
}: {
  items: WorklistResponse[];
  onComplete: (item: WorklistResponse) => void;
  limit?: number | undefined;
  title?: string | undefined;
}) {
  const groups = useMemo(() => groupWorklist(items), [items]);
  const overdue = items.filter((i) => i.overdue).length;
  let remaining = limit ?? Infinity;
  return (
    <Panel
      title={title}
      description={
        items.length === 0
          ? undefined
          : `${items.length} pending${overdue ? `, ${overdue} overdue` : ""}`
      }
      flush
      footer={limit !== undefined && items.length > limit ? <Link to="/worklist">See all {items.length} on the worklist</Link> : undefined}
    >
      {items.length === 0 ? (
        <EmptyState compact icon={<IconCheck />} title="Nothing pending">
          New orders appear here as soon as a doctor places them.
        </EmptyState>
      ) : (
        groups.map((group) => {
          const shown = group.items.slice(0, Math.max(0, remaining));
          remaining -= shown.length;
          if (shown.length === 0) return null;
          return (
            <section key={group.key} aria-labelledby={`group-${group.key}`}>
              <h3 className="work-group-title" id={`group-${group.key}`}>
                {group.title} <span className="subtle">({group.items.length})</span>
              </h3>
              <ul className="worklist">
                {shown.map((item) => (
                  <WorkItem key={item.orderId} item={item} onComplete={onComplete} />
                ))}
              </ul>
            </section>
          );
        })
      )}
    </Panel>
  );
}

function WorkItem({ item, onComplete }: { item: WorklistResponse; onComplete: (item: WorklistResponse) => void }) {
  return (
    <li className="work-item" data-overdue={item.overdue} data-priority={item.priority} data-testid={`work-${item.orderId}`}>
      <div className="due">
        <strong>
          <time dateTime={item.dueAt}>{formatWhen(item.dueAt)}</time>
        </strong>
        <span className="rel">{item.overdue ? `overdue, ${relativeTime(item.dueAt)}` : relativeTime(item.dueAt)}</span>
      </div>
      <div className="what">
        <div className="title">
          <span>{item.procedure}</span>
          <PriorityBadge priority={item.priority} />
        </div>
        <div className="who">
          <span className="bed-chip">
            Bed {item.bed} <small>{item.ward}</small>
          </span>
          <strong>{item.patientName}</strong>
          <span className="mono">{item.hospitalNumber}</span>
        </div>
        {item.instructions && <div className="instructions">{item.instructions}</div>}
      </div>
      <div>
        <Button size="sm" variant="primary" icon={<IconCheck size={14} />} onClick={() => onComplete(item)} aria-label={`Record ${item.procedure} for ${item.patientName} as done`}>
          Done
        </Button>
      </div>
    </li>
  );
}
