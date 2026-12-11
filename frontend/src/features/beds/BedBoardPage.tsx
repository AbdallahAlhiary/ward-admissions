// The bed board: every ward, room and bed, as the server sees them now. Names appear only where the server sends
// them, which is for staff who may open that patient's record; everyone else sees that a bed is occupied and when
// it is expected to free up. Refreshes every minute, and at once after any change made in this app.
import { useQueries } from "@tanstack/react-query";
import { useMemo, useState } from "react";
import { Link, useSearchParams } from "react-router";
import { api, type BedResponse, type WardResponse } from "../../api/generated";
import { keys, useWards } from "../../api/queries";
import { can, isDoctor } from "../../auth/permissions";
import { useMe } from "../../auth/session";
import { formatTime, hospitalToday } from "../../lib/format";
import { Button, EmptyState, Field, PageHeader, SearchInput, Segmented, Select } from "../../ui/components";
import { IconBed, IconRefresh, IconWrench } from "../../ui/icons";
import { ErrorState, QueryState } from "../../ui/QueryState";
import { CapacityBar, bedState, dischargeOutlook, occupancyPercent, type BedState } from "../shared";
import { BedServiceDialog } from "./BedServiceDialog";

type Filter = "all" | BedState;

const FILTERS: { value: Filter; label: string }[] = [
  { value: "all", label: "All beds" },
  { value: "free", label: "Available" },
  { value: "occupied", label: "Occupied" },
  { value: "leaving", label: "Going home soon" },
  { value: "oos", label: "Out of service" },
];

export function BedBoardPage() {
  const me = useMe();
  const wards = useWards();
  const [params, setParams] = useSearchParams();
  const wardFilter = params.get("ward") ?? (me.role === "NURSE" && me.wards[0] ? me.wards[0].id : "all");
  const filter = (params.get("show") as Filter | null) ?? "all";
  const [text, setText] = useState("");
  const [service, setService] = useState<{ bed: BedResponse; ward: WardResponse } | null>(null);

  const setParam = (key: string, value: string, fallback: string) =>
    setParams(
      (p) => {
        const next = new URLSearchParams(p);
        if (value === fallback) next.delete(key);
        else next.set(key, value);
        return next;
      },
      { replace: true },
    );

  const shown = (wards.data ?? []).filter((w) => wardFilter === "all" || w.id === wardFilter);
  const boards = useQueries({
    queries: shown.map((w) => ({
      queryKey: keys.beds(w.id),
      queryFn: ({ signal }: { signal: AbortSignal }) => api.bedBoard(w.id, { signal }),
      refetchInterval: 60_000,
    })),
  });
  const updatedAt = Math.max(0, ...boards.map((b) => b.dataUpdatedAt));
  const today = hospitalToday();
  const refreshing = boards.some((b) => b.isFetching) || wards.isFetching;

  return (
    <div className="page">
      <PageHeader
        title="Bed board"
        description={
          me.role === "ADMIN"
            ? "Every bed in the hospital. Patient details are not shown to administrators."
            : "Every bed, live. Names show only for patients whose records you can open."
        }
        actions={
          <>
            {updatedAt > 0 && (
              <span className="subtle" aria-live="off">
                Updated {formatTime(new Date(updatedAt).toISOString())}
              </span>
            )}
            <Button
              icon={<IconRefresh size={16} />}
              busy={refreshing}
              onClick={() => {
                void wards.refetch();
                boards.forEach((b) => void b.refetch());
              }}
            >
              Refresh
            </Button>
          </>
        }
      />

      <div className="toolbar">
        <Field label="Ward">
          {(p) => (
            <Select {...p} value={wardFilter} onChange={(e) => setParam("ward", e.target.value, "all")}>
              <option value="all">All wards</option>
              {(wards.data ?? []).map((w) => (
                <option key={w.id} value={w.id}>
                  {w.name}
                </option>
              ))}
            </Select>
          )}
        </Field>
        <div className="field">
          <span className="label" id="show-label">
            Show
          </span>
          <Segmented label="Show" value={filter} options={FILTERS} onChange={(v) => setParam("show", v, "all")} />
        </div>
        {me.role !== "ADMIN" && (
          <div className="field grow">
            <span className="label">Find</span>
            <SearchInput
              label="Find a bed or patient"
              placeholder="Bed, name or hospital number"
              value={text}
              onChange={(e) => setText(e.target.value)}
            />
          </div>
        )}
      </div>

      <QueryState query={wards} loadingLabel="Loading wards" rows={6}>
        {(all) =>
          all.length === 0 ? (
            <EmptyState icon={<IconBed />} title="No wards yet">
              An administrator creates wards, rooms and beds under Wards and beds.
            </EmptyState>
          ) : (
            <div className="wards">
              {shown.map((ward, i) => {
                const board = boards[i]!;
                return (
                  <section key={ward.id} className="ward-block" aria-labelledby={`ward-${ward.id}`}>
                    <header className="ward-head">
                      <div className="ward-title">
                        <h2 id={`ward-${ward.id}`}>
                          {ward.name} <span className="ward-code">{ward.code}</span>
                        </h2>
                        <p>
                          {ward.beds} beds
                          {occupancyPercent(ward) !== null && <>, {occupancyPercent(ward)}% of usable beds occupied</>}
                        </p>
                      </div>
                      <CapacityBar
                        ward={ward}
                        label={ward.name}
                        beds={board.data ? sortBeds(board.data).map((b) => bedState(b, today)) : undefined}
                      />
                    </header>
                    {board.isPending ? (
                      <div className="rooms" role="status">
                        <span className="visually-hidden">Loading beds</span>
                        {[0, 1, 2].map((k) => (
                          <div key={k} className="room">
                            <div className="skeleton" style={{ height: 180 }} />
                          </div>
                        ))}
                      </div>
                    ) : board.isError && !board.data ? (
                      <ErrorState error={board.error} onRetry={() => void board.refetch()} compact />
                    ) : (
                      <Rooms
                        beds={board.data ?? []}
                        ward={ward}
                        filter={filter}
                        text={text}
                        onService={(bed) => setService({ bed, ward })}
                        canAdmit={isDoctor(me)}
                        canService={can.changeBedService(me, ward.id)}
                      />
                    )}
                  </section>
                );
              })}
            </div>
          )
        }
      </QueryState>

      {service && (
        <BedServiceDialog bed={service.bed} ward={service.ward} open onClose={() => setService(null)} />
      )}
    </div>
  );
}

function Rooms({
  beds,
  ward,
  filter,
  text,
  onService,
  canAdmit,
  canService,
}: {
  beds: BedResponse[];
  ward: WardResponse;
  filter: Filter;
  text: string;
  onService: (bed: BedResponse) => void;
  canAdmit: boolean;
  canService: boolean;
}) {
  const today = hospitalToday();
  const needle = text.trim().toLowerCase();
  const rooms = useMemo(() => {
    const byRoom = new Map<string, BedResponse[]>();
    for (const bed of beds) {
      const state = bedState(bed, today);
      if (filter !== "all" && !(filter === state || (filter === "occupied" && state === "leaving"))) continue;
      if (
        needle &&
        ![bed.label, bed.patientName ?? "", bed.hospitalNumber ?? "", bed.room].some((v) =>
          v.toLowerCase().includes(needle),
        )
      )
        continue;
      byRoom.set(bed.room, [...(byRoom.get(bed.room) ?? []), bed]);
    }
    return [...byRoom.entries()].sort(([a], [b]) => a.localeCompare(b, undefined, { numeric: true }));
  }, [beds, filter, needle, today]);

  if (beds.length === 0) {
    return (
      <EmptyState compact icon={<IconBed />} title="No beds on this ward yet">
        Rooms and beds are added under Wards and beds.
      </EmptyState>
    );
  }
  if (rooms.length === 0) {
    return <p className="muted">No beds on {ward.name} match these filters.</p>;
  }
  return (
    <div className="rooms">
      {rooms.map(([room, roomBeds]) => {
        const free = roomBeds.filter((b) => bedState(b, today) === "free").length;
        return (
          <section key={room} className="room" aria-label={room}>
            <h3 className="room-label">
              {room}
              <span>
                {roomBeds.length} {roomBeds.length === 1 ? "bed" : "beds"}
                {free > 0 && <>, {free} available</>}
              </span>
            </h3>
            <ul className="beds">
              {sortBeds(roomBeds).map((bed) => (
                <BedRow
                  key={bed.id}
                  bed={bed}
                  ward={ward}
                  today={today}
                  onService={onService}
                  canAdmit={canAdmit}
                  canService={canService}
                />
              ))}
            </ul>
          </section>
        );
      })}
    </div>
  );
}

function sortBeds(beds: BedResponse[]): BedResponse[] {
  return [...beds].sort(
    (a, b) =>
      a.room.localeCompare(b.room, undefined, { numeric: true }) ||
      a.label.localeCompare(b.label, undefined, { numeric: true }),
  );
}

function BedRow({
  bed,
  ward,
  today,
  onService,
  canAdmit,
  canService,
}: {
  bed: BedResponse;
  ward: WardResponse;
  today: string;
  onService: (bed: BedResponse) => void;
  canAdmit: boolean;
  canService: boolean;
}) {
  const state = bedState(bed, today);
  const outlook = dischargeOutlook(bed.expectedDischargeDate, today);
  const named = (state === "occupied" || state === "leaving") && bed.patientName && bed.admissionId;
  return (
    <li className="bed" data-state={state} data-testid={`bed-${bed.label}`}>
      <div className="bed-top">
        <span className="bed-label">{bed.label}</span>
        <span className="bed-status">{STATUS_WORD[state]}</span>
      </div>
      <div className="bed-main">
        {state === "free" && <span className="meta">Ready for a patient</span>}
        {state === "oos" && <span className="meta">{bed.outOfServiceReason ?? "No reason recorded"}</span>}
        {named && (
          <Link to={`/admissions/${bed.admissionId}`}>
            <span className="name">{bed.patientName}</span>
            <span className="mono hn">{bed.hospitalNumber}</span>
          </Link>
        )}
        {(state === "occupied" || state === "leaving") && !named && (
          <span className="meta">{bed.patientName ? bed.patientName : "Patient details restricted"}</span>
        )}
        {outlook && (state === "occupied" || state === "leaving") && (
          <span className="discharge" data-tone={outlook.tone}>
            {outlook.text}
          </span>
        )}
      </div>
      {((state === "free" && canAdmit) || ((state === "free" || state === "oos") && canService)) && (
        <div className="bed-side">
          {state === "free" && canAdmit && (
            <Link
              className="btn btn-secondary btn-sm"
              to={`/admit?ward=${ward.id}&bed=${bed.id}`}
              aria-label={`Admit a patient to bed ${bed.label}`}
            >
              Admit
            </Link>
          )}
          {(state === "free" || state === "oos") && canService && (
            <Button
              size="sm"
              variant="ghost"
              icon={<IconWrench size={14} />}
              onClick={() => onService(bed)}
              aria-label={state === "free" ? `Take bed ${bed.label} out of service` : `Return bed ${bed.label} to service`}
            >
              {state === "free" ? "Out of service" : "Return to service"}
            </Button>
          )}
        </div>
      )}
    </li>
  );
}

const STATUS_WORD: Record<BedState, string> = {
  free: "Available",
  occupied: "Occupied",
  leaving: "Going home",
  oos: "Out of service",
};
