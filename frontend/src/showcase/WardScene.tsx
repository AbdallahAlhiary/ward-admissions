// A small ward that runs entirely in the browser: patients arrive through the corridor, take a bed and go home. It
// is what a visitor sees beside the sign-in form and while the sleeping demo server starts. Nothing here is real
// or comes from the server, and the caption says so. Beds can be clicked to admit or discharge somebody.
import { useCallback, useEffect, useRef, useState } from "react";
import { prefersReducedMotion } from "../ui/motion";

type State = "free" | "arriving" | "occupied" | "leaving" | "departing" | "oos";
interface Bed {
  id: string;
  x: number;
  y: number;
  /** Beds in the lower rooms have their pillow at the bottom wall. */
  flip: boolean;
  door: number;
  state: State;
}

const ROOM_W = 146;
const CORRIDOR = 206;
const START: State[] = ["occupied", "free", "occupied", "leaving", "free", "occupied", "occupied", "free", "occupied", "occupied", "free", "occupied", "oos", "free", "occupied", "free"];

const BEDS: Bed[] = START.map((state, i) => {
  const lower = i >= 8;
  const room = Math.floor((i % 8) / 2);
  const left = 20 + room * (ROOM_W + 8);
  return {
    id: `${lower ? "S" : "M"}-${(i % 8) + 1}`,
    x: left + 20 + (i % 2) * 62,
    y: lower ? 296 : 32,
    flip: lower,
    door: left + ROOM_W / 2,
    state,
  };
});

export function WardScene() {
  const [beds, setBeds] = useState(BEDS);
  const [news, setNews] = useState("Click a bed to admit or discharge somebody.");
  const timers = useRef(new Set<ReturnType<typeof setTimeout>>());
  const latest = useRef(beds);
  latest.current = beds;

  const set = useCallback((id: string, state: State) => setBeds((all) => all.map((b) => (b.id === id ? { ...b, state } : b))), []);
  const later = useCallback((run: () => void, ms: number) => {
    const t = setTimeout(() => {
      timers.current.delete(t);
      run();
    }, ms);
    timers.current.add(t);
  }, []);

  const act = useCallback(
    (bed: Bed) => {
      const walk = prefersReducedMotion() ? 0 : 1900;
      if (bed.state === "free") {
        set(bed.id, "arriving");
        setNews(`A patient is on the way to bed ${bed.id}.`);
        later(() => {
          set(bed.id, "occupied");
          setNews(`Bed ${bed.id} is taken.`);
        }, walk);
      } else if (bed.state === "occupied" || bed.state === "leaving") {
        set(bed.id, "departing");
        setNews(`The patient in ${bed.id} is going home.`);
        later(() => {
          set(bed.id, "free");
          setNews(`Bed ${bed.id} is free.`);
        }, walk);
      }
    },
    [set, later],
  );

  useEffect(() => {
    const pending = timers.current;
    if (prefersReducedMotion()) return () => pending.forEach(clearTimeout);
    const t = setInterval(() => {
      if (document.hidden) return;
      const all = latest.current;
      const free = all.filter((b) => b.state === "free");
      const leaving = all.filter((b) => b.state === "leaving");
      const staying = all.filter((b) => b.state === "occupied");
      const pick = <T,>(list: T[]) => list[Math.floor(Math.random() * list.length)];
      const choice = free.length > 5 ? pick(free) : (pick(leaving) ?? (free.length > 2 ? pick(free) : undefined));
      if (choice) act(choice);
      const next = pick(staying);
      if (next && leaving.length < 2) set(next.id, "leaving");
    }, 2600);
    return () => {
      clearInterval(t);
      pending.forEach(clearTimeout);
    };
  }, [act, set]);

  const free = beds.filter((b) => b.state === "free").length;
  return (
    <figure className="scene">
      <svg viewBox="0 0 652 412" role="group" aria-label="Sample ward plan">
        {[0, 1].map((row) =>
          [0, 1, 2, 3].map((n) => {
            const x = 20 + n * (ROOM_W + 8);
            const door = x + ROOM_W / 2;
            // A room is its walls with a gap for the door on the corridor side.
            return row === 0 ? (
              <path key={`a${n}`} className="scene-wall" d={`M${door - 18},176H${x}V16H${x + ROOM_W}V176H${door + 18}`} />
            ) : (
              <path key={`b${n}`} className="scene-wall" d={`M${door - 18},236H${x}V396H${x + ROOM_W}V236H${door + 18}`} />
            );
          }),
        )}
        <line className="scene-corridor" x1={8} x2={644} y1={CORRIDOR} y2={CORRIDOR} />
        {beds.map((b) => (
          <SceneBed key={b.id} bed={b} onAct={() => act(b)} />
        ))}
        {beds.map((b) => (b.state === "arriving" || b.state === "departing" ? <Walker key={`${b.id}${b.state}`} bed={b} /> : null))}
      </svg>
      <figcaption>
        <span>
          <b>{free}</b> of {beds.length} free
        </span>
        <span>{news}</span>
        <small>Sample ward running in your browser</small>
      </figcaption>
    </figure>
  );
}

const WORDS: Record<State, string> = {
  free: "free, admit a patient",
  arriving: "patient arriving",
  occupied: "occupied, discharge the patient",
  leaving: "going home soon, discharge the patient",
  departing: "patient leaving",
  oos: "out of service",
};

function SceneBed({ bed, onAct }: { bed: Bed; onAct: () => void }) {
  const lying = bed.state === "occupied" || bed.state === "leaving";
  const usable = lying || bed.state === "free";
  return (
    <g
      className="scene-bed"
      data-state={bed.state}
      transform={`translate(${bed.x} ${bed.y})${bed.flip ? " rotate(180 22 42)" : ""}`}
      role="button"
      tabIndex={usable ? 0 : -1}
      aria-disabled={!usable || undefined}
      aria-label={`Bed ${bed.id}: ${WORDS[bed.state]}`}
      onClick={usable ? onAct : undefined}
      onKeyDown={(e) => {
        if (usable && (e.key === "Enter" || e.key === " ")) {
          e.preventDefault();
          onAct();
        }
      }}
    >
      <rect className="frame" x={0} y={0} width={44} height={84} rx={7} />
      <rect className="pillow" x={8} y={7} width={28} height={17} rx={5} />
      <rect className="blanket" x={4} y={lying ? 32 : 58} width={36} height={lying ? 48 : 22} rx={5} />
      {lying && <circle className="head" cx={22} cy={19} r={8.5} />}
    </g>
  );
}

/** Somebody walking between the entrance and a bed, along the corridor and through the door. */
function Walker({ bed }: { bed: Bed }) {
  const ref = useRef<SVGCircleElement>(null);
  useEffect(() => {
    const el = ref.current;
    if (!el?.animate || prefersReducedMotion()) return;
    const inside = bed.flip ? 262 : 150;
    const path = [
      [-12, CORRIDOR],
      [bed.door, CORRIDOR],
      [bed.door, inside],
      [bed.x + 22, bed.flip ? bed.y + 65 : bed.y + 19],
    ];
    if (bed.state === "departing") path.reverse();
    const lengths = path.map((p, i) => (i ? Math.hypot(p[0]! - path[i - 1]![0]!, p[1]! - path[i - 1]![1]!) : 0));
    const total = lengths.reduce((a, b) => a + b, 0);
    let run = 0;
    const animation = el.animate(
      path.map((p, i) => ({ transform: `translate(${p[0]}px, ${p[1]}px)`, offset: (run += lengths[i]!) / total })),
      { duration: 1900, easing: "cubic-bezier(0.45, 0, 0.4, 1)", fill: "both" },
    );
    return () => animation.cancel();
  }, [bed.door, bed.flip, bed.state, bed.x, bed.y]);
  return <circle ref={ref} className="walker" r={8.5} />;
}
