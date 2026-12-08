// Wards, rooms and beds: the hospital's physical layout. Administrators add wards, rooms and beds and take beds in
// and out of service. Patient details never appear here.
import { useState } from "react";
import { api, type BedResponse, type RoomResponse, type WardResponse } from "../../api/generated";
import { fieldErrors } from "../../api/errors";
import { affected, useBeds, useRooms, useWards } from "../../api/queries";
import { useAction } from "../../api/useAction";
import { ActionError } from "../../ui/ActionError";
import { Badge, Button, EmptyState, Field, Input, PageHeader, Panel } from "../../ui/components";
import { Dialog } from "../../ui/Dialog";
import { IconBuilding, IconDoor, IconPlus, IconWrench } from "../../ui/icons";
import { QueryState } from "../../ui/QueryState";
import { useToast } from "../../ui/Toasts";
import { BedServiceDialog } from "../beds/BedServiceDialog";
import { CapacityBar } from "../shared";

type Open =
  | { kind: "ward" }
  | { kind: "room"; ward: WardResponse }
  | { kind: "bed"; ward: WardResponse; room: RoomResponse }
  | { kind: "service"; ward: WardResponse; bed: BedResponse }
  | null;

export function WardsAdminPage() {
  const wards = useWards();
  const [open, setOpen] = useState<Open>(null);
  const close = () => setOpen(null);
  return (
    <div className="page">
      <PageHeader
        title="Wards and beds"
        description="The physical layout used by the bed board and admissions. Occupied beds cannot be taken out of service."
        actions={
          <Button variant="primary" icon={<IconPlus size={16} />} onClick={() => setOpen({ kind: "ward" })}>
            New ward
          </Button>
        }
      />
      <QueryState query={wards} loadingLabel="Loading wards">
        {(all) =>
          all.length === 0 ? (
            <Panel>
              <EmptyState icon={<IconBuilding />} title="No wards yet" action={<Button onClick={() => setOpen({ kind: "ward" })}>Create the first ward</Button>}>
                Start with a ward, then add its rooms and beds.
              </EmptyState>
            </Panel>
          ) : (
            all.map((w) => <WardLayout key={w.id} ward={w} onOpen={setOpen} />)
          )
        }
      </QueryState>
      {open?.kind === "ward" && <NewWardDialog onClose={close} />}
      {open?.kind === "room" && <NewRoomDialog ward={open.ward} onClose={close} />}
      {open?.kind === "bed" && <NewBedDialog ward={open.ward} room={open.room} onClose={close} />}
      {open?.kind === "service" && <BedServiceDialog ward={open.ward} bed={open.bed} open onClose={close} />}
    </div>
  );
}

function WardLayout({ ward, onOpen }: { ward: WardResponse; onOpen: (o: Open) => void }) {
  const rooms = useRooms(ward.id);
  const beds = useBeds(ward.id);

  return (
    <Panel
      title={
        <>
          {ward.name} <span className="subtle mono">{ward.code}</span>
        </>
      }
      actions={
        <Button size="sm" icon={<IconPlus size={14} />} onClick={() => onOpen({ kind: "room", ward })}>
          Add room
        </Button>
      }
    >
      <div className="stack">
        <CapacityBar ward={ward} label={ward.name} />
        {rooms.isPending || beds.isPending ? (
          <p className="muted">Loading rooms…</p>
        ) : (rooms.data ?? []).length === 0 ? (
          <EmptyState compact icon={<IconDoor />} title="No rooms on this ward">
            Add a room, then its beds.
          </EmptyState>
        ) : (
          <div className="rooms">
            {(rooms.data ?? []).map((room) => {
              const roomBeds = (beds.data ?? []).filter((b) => b.room === room.name).sort((a, b) => a.label.localeCompare(b.label, undefined, { numeric: true }));
              return (
                <div key={room.id} className="room">
                  <div className="row between">
                    <h3>{room.name}</h3>
                    <Button size="sm" variant="ghost" icon={<IconPlus size={14} />} onClick={() => onOpen({ kind: "bed", ward, room })} aria-label={`Add a bed to ${room.name}`}>
                      Bed
                    </Button>
                  </div>
                  {roomBeds.length === 0 ? (
                    <p className="subtle" style={{ padding: "0 var(--space-1)" }}>
                      No beds yet.
                    </p>
                  ) : (
                    <ul className="beds">
                      {roomBeds.map((b) => (
                        <li key={b.id} className="bed" data-state={b.status === "OUT_OF_SERVICE" ? "oos" : b.occupied ? "occupied" : "free"}>
                          <span className="bed-label">{b.label}</span>
                          <div className="bed-main">
                            <span className="name">{b.status === "OUT_OF_SERVICE" ? "Out of service" : b.occupied ? "Occupied" : "Available"}</span>
                            {b.outOfServiceReason && <span className="meta">{b.outOfServiceReason}</span>}
                          </div>
                          <div className="bed-side">
                            {b.occupied ? (
                              <Badge tone="info">In use</Badge>
                            ) : (
                              <Button
                                size="sm"
                                variant="ghost"
                                icon={<IconWrench size={14} />}
                                onClick={() => onOpen({ kind: "service", ward, bed: b })}
                                aria-label={b.status === "OUT_OF_SERVICE" ? `Return bed ${b.label} to service` : `Take bed ${b.label} out of service`}
                              >
                                {b.status === "OUT_OF_SERVICE" ? "Return" : "Out of service"}
                              </Button>
                            )}
                          </div>
                        </li>
                      ))}
                    </ul>
                  )}
                </div>
              );
            })}
          </div>
        )}
      </div>
    </Panel>
  );
}



function NewWardDialog({ onClose }: { onClose: () => void }) {
  const toast = useToast();
  const [code, setCode] = useState("");
  const [name, setName] = useState("");
  const [errors, setErrors] = useState<Record<string, string>>({});
  const action = useAction({
    run: (body: { code: string; name: string }) => api.createWard(body),
    invalidates: affected.beds,
    onSuccess: (_r, body) => {
      toast(`Ward ${body.name} created. Add its rooms next.`);
      onClose();
    },
  });
  const server = fieldErrors(action.error);
  return (
    <Dialog
      open
      onClose={onClose}
      busy={action.busy}
      title="New ward"
      onSubmit={() => {
        const e: Record<string, string> = {};
        if (!/^[A-Z0-9-]{2,12}$/.test(code.trim().toUpperCase())) e.code = "2 to 12 letters, digits or hyphens";
        if (!name.trim()) e.name = "Enter the ward's name";
        setErrors(e);
        if (!Object.keys(e).length) action.submit({ code: code.trim().toUpperCase(), name: name.trim() });
      }}
      footer={
        <>
          <Button onClick={onClose} disabled={action.busy}>
            Cancel
          </Button>
          <Button type="submit" variant="primary" busy={action.busy}>
            Create ward
          </Button>
        </>
      }
    >
      <ActionError error={action.error && !Object.keys(server).length ? action.error : null} />
      <Field label="Code" hint="Short and unique, shown on bed labels and reports. For example CARD." error={errors.code ?? server.code}>
        {(p) => <Input {...p} maxLength={12} value={code} onChange={(e) => setCode(e.target.value.toUpperCase())} autoCapitalize="characters" />}
      </Field>
      <Field label="Name" error={errors.name ?? server.name}>
        {(p) => <Input {...p} maxLength={200} value={name} onChange={(e) => setName(e.target.value)} placeholder="Cardiology" />}
      </Field>
    </Dialog>
  );
}

function NewRoomDialog({ ward, onClose }: { ward: WardResponse; onClose: () => void }) {
  const toast = useToast();
  const [name, setName] = useState("");
  const [error, setError] = useState<string>();
  const action = useAction({
    run: (body: { name: string }) => api.addRoom(ward.id, body),
    invalidates: [["wards"]],
    onSuccess: (_r, body) => {
      toast(`${body.name} added to ${ward.name}.`);
      onClose();
    },
  });
  return (
    <Dialog
      open
      onClose={onClose}
      busy={action.busy}
      title={`Add a room to ${ward.name}`}
      onSubmit={() => (name.trim() ? action.submit({ name: name.trim() }) : setError("Enter the room's name"))}
      footer={
        <>
          <Button onClick={onClose} disabled={action.busy}>
            Cancel
          </Button>
          <Button type="submit" variant="primary" busy={action.busy}>
            Add room
          </Button>
        </>
      }
    >
      <ActionError error={action.error} />
      <Field label="Room name" error={error ?? fieldErrors(action.error).name}>
        {(p) => <Input {...p} maxLength={100} value={name} onChange={(e) => setName(e.target.value)} placeholder="Room 5" />}
      </Field>
    </Dialog>
  );
}

function NewBedDialog({ ward, room, onClose }: { ward: WardResponse; room: RoomResponse; onClose: () => void }) {
  const toast = useToast();
  const [label, setLabel] = useState("");
  const [error, setError] = useState<string>();
  const action = useAction({
    run: (body: { label: string }) => api.addBed(room.id, body),
    invalidates: affected.beds,
    onSuccess: (_r, body) => {
      toast(`Bed ${body.label} added to ${room.name}. It is available for admissions now.`);
      onClose();
    },
  });
  return (
    <Dialog
      open
      onClose={onClose}
      busy={action.busy}
      title={`Add a bed to ${room.name}`}
      description={ward.name}
      onSubmit={() => (label.trim() ? action.submit({ label: label.trim() }) : setError("Enter the bed's label"))}
      footer={
        <>
          <Button onClick={onClose} disabled={action.busy}>
            Cancel
          </Button>
          <Button type="submit" variant="primary" busy={action.busy}>
            Add bed
          </Button>
        </>
      }
    >
      <ActionError error={action.error} />
      <Field label="Bed label" hint={`Unique on the ward, for example ${ward.code.charAt(0)}-13`} error={error ?? fieldErrors(action.error).label}>
        {(p) => <Input {...p} maxLength={60} value={label} onChange={(e) => setLabel(e.target.value)} />}
      </Field>
    </Dialog>
  );
}
